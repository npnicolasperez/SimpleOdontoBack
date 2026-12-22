package com.simpleodonto.profesional.service;

import com.simpleodonto.notification.service.AdminNotificationService;
import com.simpleodonto.profesional.domain.EstadoProfesional;
import com.simpleodonto.profesional.domain.PlanContratado;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import com.simpleodonto.shared.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Aprobar desde el mail del admin fija el plan elegido, solo la primera vez. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AprobarConPlanTest {

    @Mock ProfesionalRepository    profesionalRepository;
    @Mock JwtUtil                  jwtUtil;
    @Mock AdminNotificationService adminNotification;
    @InjectMocks AuthService authService;

    private Profesional enLaBase(EstadoProfesional estado, PlanContratado plan) {
        Profesional p = Profesional.builder().nombre("Ana").apellido("Gómez").email("ana@test.com")
                .estado(estado).planContratado(plan).build();
        when(jwtUtil.parseActionToken("tok", "invitacion-aprobar")).thenReturn("ana@test.com");
        when(profesionalRepository.findByEmail("ana@test.com")).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void aprobarComoInicialActivaLaCuentaConEsePlan() {
        Profesional p = enLaBase(EstadoProfesional.PENDIENTE, null);
        authService.aprobarInvitacion("tok", PlanContratado.INICIAL);
        assertThat(p.getEstado()).isEqualTo(EstadoProfesional.ACTIVO);
        assertThat(p.getPlanContratado()).isEqualTo(PlanContratado.INICIAL);
        verify(profesionalRepository).save(p);
        verify(adminNotification).notifyProfesionalAprobado(p);
    }

    @Test
    void linkViejoSinPlanDejaLaCuentaComoProfesional() {
        Profesional p = enLaBase(EstadoProfesional.PENDIENTE, null);
        authService.aprobarInvitacion("tok", null);
        assertThat(p.getEstado()).isEqualTo(EstadoProfesional.ACTIVO);
        assertThat(p.getPlanContratado()).isNull();
        assertThat(p.planEfectivo()).isEqualTo(PlanContratado.PROFESIONAL);
    }

    @Test
    void unSegundoClickNoCambiaElPlan() {
        Profesional p = enLaBase(EstadoProfesional.ACTIVO, PlanContratado.PROFESIONAL);
        authService.aprobarInvitacion("tok", PlanContratado.INICIAL);
        assertThat(p.getPlanContratado()).isEqualTo(PlanContratado.PROFESIONAL);
        verify(profesionalRepository, never()).save(any());
        verify(adminNotification, never()).notifyProfesionalAprobado(any());
    }
}
