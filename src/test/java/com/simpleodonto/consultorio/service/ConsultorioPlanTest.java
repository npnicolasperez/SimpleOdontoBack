package com.simpleodonto.consultorio.service;

import com.simpleodonto.consulta.repository.ConsultaRepository;
import com.simpleodonto.consultorio.domain.Consultorio;
import com.simpleodonto.consultorio.dto.ConsultorioRequest;
import com.simpleodonto.consultorio.repository.ConsultorioRepository;
import com.simpleodonto.finanzas.repository.CobroObraSocialRepository;
import com.simpleodonto.finanzas.repository.EgresoRepository;
import com.simpleodonto.finanzas.repository.IngresoRepository;
import com.simpleodonto.profesional.domain.PlanContratado;
import com.simpleodonto.profesional.domain.Profesional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Límite de consultorios por plan: el Inicial incluye uno solo. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsultorioPlanTest {

    @Mock ConsultorioRepository     consultorioRepository;
    @Mock ConsultaRepository        consultaRepository;
    @Mock IngresoRepository         ingresoRepository;
    @Mock EgresoRepository          egresoRepository;
    @Mock CobroObraSocialRepository cobroObraSocialRepository;
    @InjectMocks ConsultorioService service;

    @BeforeEach
    void setUp() {
        when(consultorioRepository.save(any(Consultorio.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Profesional profesional(PlanContratado plan, long consultoriosCargados) {
        Profesional p = Profesional.builder().nombre("Ana").apellido("Gómez").email("ana@test.com")
                .planContratado(plan).build();
        ReflectionTestUtils.setField(p, "id", 7L);
        when(consultorioRepository.countByProfesionalId(7L)).thenReturn(consultoriosCargados);
        return p;
    }

    @Test
    void inicialPuedeCargarSuPrimerConsultorio() {
        var resp = service.crear(new ConsultorioRequest("Centro"), profesional(PlanContratado.INICIAL, 0));
        assertThat(resp.nombre()).isEqualTo("Centro");
        verify(consultorioRepository).save(any(Consultorio.class));
    }

    @Test
    void inicialNoPuedeCargarUnSegundoConsultorio() {
        Profesional p = profesional(PlanContratado.INICIAL, 1);
        assertThatThrownBy(() -> service.crear(new ConsultorioRequest("Sucursal"), p))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Tu plan Inicial incluye un solo consultorio. Para sumar otro, pasate al plan Profesional.");
        verify(consultorioRepository, never()).save(any(Consultorio.class));
    }

    @Test
    void inicialQueBajoDePlanConVariosTampocoSumaMas() {
        Profesional p = profesional(PlanContratado.INICIAL, 3);
        assertThatThrownBy(() -> service.crear(new ConsultorioRequest("Otro"), p))
                .isInstanceOf(IllegalStateException.class);
        verify(consultorioRepository, never()).save(any(Consultorio.class));
    }

    @Test
    void profesionalNoTieneLimite() {
        service.crear(new ConsultorioRequest("Sexto"), profesional(PlanContratado.PROFESIONAL, 5));
        verify(consultorioRepository).save(any(Consultorio.class));
    }

    @Test
    void cuentaSinPlanCargadoEsProfesional() {
        service.crear(new ConsultorioRequest("Sexto"), profesional(null, 5));
        verify(consultorioRepository).save(any(Consultorio.class));
    }
}
