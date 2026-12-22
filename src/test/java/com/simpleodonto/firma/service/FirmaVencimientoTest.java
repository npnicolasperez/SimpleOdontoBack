package com.simpleodonto.firma.service;

import com.simpleodonto.consulta.domain.Consulta;
import com.simpleodonto.consulta.repository.ConsultaRepository;
import com.simpleodonto.paciente.domain.Paciente;
import com.simpleodonto.profesional.domain.Profesional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** La solicitud de firma vence a los 15 minutos. */
@ExtendWith(MockitoExtension.class)
class FirmaVencimientoTest {

    @Mock ConsultaRepository consultaRepository;
    @InjectMocks FirmaService service;

    private final Profesional prof = conId(Profesional.builder().build(), 1L);

    private Consulta consultaSolicitadaHace(Duration hace) {
        return conId(Consulta.builder()
                
                .profesional(prof)
                .paciente(conId(Paciente.builder().nombre("Juan").apellido("López").build(), 5L))
                .fecha(LocalDate.of(2026, 12, 22))
                .motivo("Control")
                .firmaSolicitadaEn(LocalDateTime.now().minus(hace))
                .build(), 100L);
    }

    @Test
    void estado_solicitudReciente_sigueActiva() {
        when(consultaRepository.findByIdAndProfesionalId(100L, 1L))
                .thenReturn(Optional.of(consultaSolicitadaHace(Duration.ofMinutes(5))));
        assertThat(service.estado(100L, prof).solicitada()).isTrue();
    }

    @Test
    void estado_solicitudDeHace20Minutos_venció() {
        when(consultaRepository.findByIdAndProfesionalId(100L, 1L))
                .thenReturn(Optional.of(consultaSolicitadaHace(Duration.ofMinutes(20))));
        assertThat(service.estado(100L, prof).solicitada()).isFalse();
    }

    @Test
    void pendiente_buscaSoloSolicitudesDeLosUltimos15Minutos_eIncluyeElMotivo() {
        when(consultaRepository.findFirmasPendientesVigentes(eq(1L), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(consultaSolicitadaHace(Duration.ofMinutes(1))));

        var pendiente = service.obtenerPendiente(prof);

        ArgumentCaptor<LocalDateTime> desde = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(consultaRepository).findFirmasPendientesVigentes(eq(1L), desde.capture(), any(Pageable.class));
        Duration antiguedad = Duration.between(desde.getValue(), LocalDateTime.now());
        assertThat(antiguedad).isBetween(Duration.ofMinutes(15), Duration.ofMinutes(15).plusSeconds(5));
        assertThat(pendiente).isPresent();
        assertThat(pendiente.get().motivo()).isEqualTo("Control");
    }

    private static <T> T conId(T entidad, long id) {
        org.springframework.test.util.ReflectionTestUtils.setField(entidad, "id", id);
        return entidad;
    }
}
