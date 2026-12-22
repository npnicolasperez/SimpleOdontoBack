package com.simpleodonto.shared.security;

import com.simpleodonto.consultorio.controller.ConsultorioController;
import com.simpleodonto.consultorio.service.ConsultorioService;
import com.simpleodonto.finanzas.controller.CobroObraSocialController;
import com.simpleodonto.finanzas.controller.FinanzasController;
import com.simpleodonto.finanzas.controller.MedioPagoController;
import com.simpleodonto.finanzas.service.CobroObraSocialService;
import com.simpleodonto.finanzas.service.IngresoService;
import com.simpleodonto.finanzas.service.MedioPagoService;
import com.simpleodonto.profesional.domain.EstadoProfesional;
import com.simpleodonto.profesional.domain.PlanContratado;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasa por la configuración de seguridad real: el plan Inicial no entra a Finanzas (aunque llame a
 * la API a mano), pero sigue usando lo que necesita la consulta para registrar el cobro.
 */
@WebMvcTest(controllers = {
        FinanzasController.class, CobroObraSocialController.class,
        ConsultorioController.class, MedioPagoController.class})
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class PlanFinanzasSecurityTest {

    @Autowired MockMvc mvc;

    @MockitoBean JwtUtil                jwtUtil;
    @MockitoBean ProfesionalRepository  profesionalRepository;
    @MockitoBean AdminEmails            adminEmails;
    @MockitoBean TokenService           tokenService;
    @MockitoBean IngresoService         ingresoService;
    @MockitoBean CobroObraSocialService cobroObraSocialService;
    @MockitoBean ConsultorioService     consultorioService;
    @MockitoBean MedioPagoService       medioPagoService;

    private void sesionCon(PlanContratado plan) {
        Profesional p = Profesional.builder().nombre("Ana").apellido("Gómez").email("ana@test.com")
                .estado(EstadoProfesional.ACTIVO).planContratado(plan).build();
        when(jwtUtil.extractEmail("tok")).thenReturn("ana@test.com");
        when(profesionalRepository.findByEmail("ana@test.com")).thenReturn(Optional.of(p));
        when(tokenService.resolve(any())).thenReturn(p);
    }

    private ResultActions pedir(String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer tok"));
    }

    @Test
    void inicialNoEntraANingunaRutaDeFinanzas() throws Exception {
        sesionCon(PlanContratado.INICIAL);
        for (String url : List.of("/api/finanzas/resumen", "/api/finanzas/movimientos", "/api/finanzas/egresos",
                "/api/finanzas/estadisticas-anuales", "/api/finanzas/ingresos/pendientes-os",
                "/api/cobros-os", "/api/cobros-os/5", "/api/dashboard/ingresos-anuales")) {
            pedir(url).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("Finanzas no está incluido en tu plan."));
        }
    }

    @Test
    void inicialSigueUsandoLoQueNecesitaLaConsulta() throws Exception {
        sesionCon(PlanContratado.INICIAL);
        pedir("/api/consultorios").andExpect(status().isOk());
        pedir("/api/medios-pago").andExpect(status().isOk());
    }

    @Test
    void profesionalEntraAFinanzas() throws Exception {
        sesionCon(PlanContratado.PROFESIONAL);
        pedir("/api/finanzas/resumen").andExpect(status().isOk());
    }

    @Test
    void cuentaSinPlanCargadoEntraAFinanzas() throws Exception {
        sesionCon(null);
        pedir("/api/finanzas/resumen").andExpect(status().isOk());
    }

    @Test
    void inicialNoEntraAlEditorDeRadiografias() throws Exception {
        sesionCon(PlanContratado.INICIAL);
        for (String url : List.of("/api/estudios", "/api/estudios/5", "/api/estudios/paciente/3")) {
            pedir(url).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("El editor de radiografías no está incluido en tu plan."));
        }
    }

    @Test
    void profesionalNoEsBloqueadoEnEstudios() throws Exception {
        sesionCon(PlanContratado.PROFESIONAL);
        // El controller de estudios no está en este test: solo importa que la seguridad no lo frene.
        pedir("/api/estudios/paciente/3").andExpect(r -> org.assertj.core.api.Assertions
                .assertThat(r.getResponse().getStatus()).isNotEqualTo(403));
    }

    @Test
    void sinSesionSigueSiendo401() throws Exception {
        mvc.perform(get("/api/finanzas/resumen")).andExpect(status().isUnauthorized());
    }
}
