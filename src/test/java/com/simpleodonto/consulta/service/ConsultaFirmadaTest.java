package com.simpleodonto.consulta.service;

import com.simpleodonto.consulta.domain.Consulta;
import com.simpleodonto.consulta.domain.ConsultaArchivo;
import com.simpleodonto.consulta.domain.ConsultaNota;
import com.simpleodonto.consulta.domain.TipoPago;
import com.simpleodonto.consulta.dto.ConsultaUpdateRequest;
import com.simpleodonto.consulta.dto.NotaAclaratoriaInfo;
import com.simpleodonto.consulta.repository.ConsultaArchivoRepository;
import com.simpleodonto.consulta.repository.ConsultaCambioRepository;
import com.simpleodonto.consulta.repository.ConsultaNotaRepository;
import com.simpleodonto.consulta.repository.ConsultaRepository;
import com.simpleodonto.consultorio.domain.Consultorio;
import com.simpleodonto.consultorio.repository.ConsultorioRepository;
import com.simpleodonto.finanzas.repository.IngresoRepository;
import com.simpleodonto.finanzas.service.IngresoService;
import com.simpleodonto.historiaclinica.acceso.AccesoHistoriaClinicaService;
import com.simpleodonto.obrasocial.repository.ObraSocialRepository;
import com.simpleodonto.paciente.domain.Paciente;
import com.simpleodonto.paciente.repository.PacienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.shared.ImagenProcesador;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Consulta firmada por el paciente: lo firmado no se edita y las correcciones van como notas. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsultaFirmadaTest {

    @Mock ConsultaRepository consultaRepository;
    @Mock ConsultaArchivoRepository consultaArchivoRepository;
    @Mock ConsultaCambioRepository consultaCambioRepository;
    @Mock ConsultaNotaRepository consultaNotaRepository;
    @Mock PacienteRepository pacienteRepository;
    @Mock ConsultorioRepository consultorioRepository;
    @Mock ObraSocialRepository obraSocialRepository;
    @Mock IngresoService ingresoService;
    @Mock IngresoRepository ingresoRepository;
    @Mock ImagenProcesador imagenProcesador;
    @Mock AccesoHistoriaClinicaService accesoService;

    @InjectMocks ConsultaService service;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G'};
    private final Profesional prof = conId(Profesional.builder().nombre("Ana").apellido("Gómez").email("ana@test").build(), 1L);
    private final Consultorio consultorio = conId(Consultorio.builder().nombre("Centro").build(), 10L);
    private Consulta consulta;

    @BeforeEach
    void setUp() {
        consulta = conId(Consulta.builder()
                
                .profesional(prof)
                .paciente(conId(Paciente.builder().nombre("Juan").apellido("López").build(), 5L))
                .consultorio(consultorio)
                .fecha(LocalDate.of(2026, 12, 20))
                .motivo(null)
                .descripcion("Endodoncia 2.6")
                .monto(new BigDecimal("25000"))
                .tipoPago(TipoPago.PARTICULAR)
                .build(), 100L);
        when(consultaRepository.findByIdAndProfesionalId(100L, 1L)).thenReturn(Optional.of(consulta));
        when(consultaRepository.save(any(Consulta.class))).thenAnswer(i -> i.getArgument(0));
        when(consultorioRepository.findByIdAndProfesionalId(anyLong(), anyLong())).thenReturn(Optional.of(consultorio));
        when(consultaNotaRepository.save(any(ConsultaNota.class))).thenAnswer(i -> i.getArgument(0));
    }

    private void firmar() {
        consulta.setFirmaPng(PNG);
        consulta.setFirmaFecha(LocalDateTime.of(2026, 12, 20, 11, 0));
    }

    private ConsultaUpdateRequest req(LocalDate fecha, String motivo, String descripcion, String monto, TipoPago tipo) {
        return new ConsultaUpdateRequest(10L, fecha, motivo, descripcion, monto != null ? new BigDecimal(monto) : null,
                tipo, null, null, null);
    }

    @Test
    void firmada_noPermiteCambiarDescripcionNiMonto() {
        firmar();
        assertThatThrownBy(() -> service.actualizar(100L,
                req(LocalDate.of(2026, 12, 20), null, "Otra cosa", "30000", TipoPago.PARTICULAR), prof))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("la descripción")
                .hasMessageContaining("el monto")
                .hasMessageContaining("nota aclaratoria");
        assertThat(consulta.getDescripcion()).isEqualTo("Endodoncia 2.6");
        verify(consultaRepository, never()).save(any());
    }

    @Test
    void firmada_noPermiteCambiarLaFecha() {
        firmar();
        assertThatThrownBy(() -> service.actualizar(100L,
                req(LocalDate.of(2026, 12, 21), null, "Endodoncia 2.6", "25000", TipoPago.PARTICULAR), prof))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("la fecha");
    }

    @Test
    void firmada_permiteLoAdministrativo_yNoReescribeLoFirmado() {
        firmar();
        // Motivo "" (vacío) contra null en la base, y monto con otra escala: no son cambios.
        service.actualizar(100L, req(LocalDate.of(2026, 12, 20), "", "Endodoncia 2.6", "25000.00", TipoPago.OTRO), prof);
        assertThat(consulta.getMotivo()).isNull();               // no se pisó con ""
        assertThat(consulta.getMonto()).isEqualByComparingTo("25000");
        assertThat(consulta.getTipoPago()).isEqualTo(TipoPago.OTRO);
    }

    @Test
    void firmadaSinMonto_permiteCargarElMontoDespues() {
        consulta.setMonto(null);
        firmar();
        service.actualizar(100L, req(LocalDate.of(2026, 12, 20), null, "Endodoncia 2.6", "18000", TipoPago.PARTICULAR), prof);
        assertThat(consulta.getMonto()).isEqualByComparingTo("18000");
    }

    @Test
    void sinFirmar_seEditaNormalmente() {
        service.actualizar(100L, req(LocalDate.of(2026, 12, 21), "Control", "Otra cosa", "30000", TipoPago.PARTICULAR), prof);
        assertThat(consulta.getDescripcion()).isEqualTo("Otra cosa");
        assertThat(consulta.getMonto()).isEqualByComparingTo("30000");
        assertThat(consulta.getFecha()).isEqualTo(LocalDate.of(2026, 12, 21));
    }

    @Test
    void nota_soloEnConsultasFirmadas() {
        assertThatThrownBy(() -> service.agregarNota(100L, "Aclaro algo", prof))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("consultas firmadas");
        verify(consultaNotaRepository, never()).save(any());
    }

    @Test
    void nota_enFirmada_seGuardaConAutorYTextoLimpio() {
        firmar();
        NotaAclaratoriaInfo info = service.agregarNota(100L, "  El monto real fue $20.000  ", prof);
        ArgumentCaptor<ConsultaNota> cap = ArgumentCaptor.forClass(ConsultaNota.class);
        verify(consultaNotaRepository).save(cap.capture());
        assertThat(cap.getValue().getTexto()).isEqualTo("El monto real fue $20.000");
        assertThat(cap.getValue().getAutor()).isSameAs(prof);
        assertThat(cap.getValue().getCreadaEn()).isNotNull();
        assertThat(info.autor()).isEqualTo("Ana Gómez");
    }

    @Test
    void nota_enAnulada_noSePermite() {
        firmar();
        consulta.setAnuladaEn(LocalDateTime.now());
        assertThatThrownBy(() -> service.agregarNota(100L, "Algo", prof))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("anulada");
    }

    @Test
    void firmada_noPermiteQuitarAdjuntos() {
        firmar();
        when(consultaArchivoRepository.findByIdAndConsultaId(7L, 100L))
                .thenReturn(Optional.of(conId(ConsultaArchivo.builder().consulta(consulta).build(), 7L)));
        assertThatThrownBy(() -> service.quitarArchivo(100L, 7L, prof))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("firmada");
        verify(consultaArchivoRepository, never()).save(any());
    }

    private static <T> T conId(T entidad, long id) {
        org.springframework.test.util.ReflectionTestUtils.setField(entidad, "id", id);
        return entidad;
    }
}
