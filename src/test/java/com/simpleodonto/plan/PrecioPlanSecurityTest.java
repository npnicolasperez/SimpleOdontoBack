package com.simpleodonto.plan;

import com.simpleodonto.plan.controller.PrecioPlanController;
import com.simpleodonto.plan.service.PrecioPlanService;
import com.simpleodonto.profesional.domain.EstadoProfesional;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import com.simpleodonto.shared.security.AdminEmails;
import com.simpleodonto.shared.security.JwtAuthenticationFilter;
import com.simpleodonto.shared.security.JwtUtil;
import com.simpleodonto.shared.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** La landing lee los precios sin sesión; solo un admin los puede cambiar. */
@WebMvcTest(controllers = PrecioPlanController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class PrecioPlanSecurityTest {

    @Autowired MockMvc mvc;
    @MockitoBean JwtUtil               jwtUtil;
    @MockitoBean ProfesionalRepository profesionalRepository;
    @MockitoBean AdminEmails           adminEmails;
    @MockitoBean PrecioPlanService     precioPlanService;

    static final String BODY = "[{\"plan\":\"INICIAL\",\"precioMensual\":35000}]";

    private void sesion(boolean admin) {
        Profesional p = Profesional.builder().nombre("Ana").apellido("Gómez").email("ana@test.com")
                .estado(EstadoProfesional.ACTIVO).build();
        when(jwtUtil.extractEmail("tok")).thenReturn("ana@test.com");
        when(profesionalRepository.findByEmail("ana@test.com")).thenReturn(Optional.of(p));
        when(adminEmails.isAdmin("ana@test.com")).thenReturn(admin);
    }

    @Test
    void laLandingLeeLosPreciosSinSesion() throws Exception {
        mvc.perform(get("/api/planes/precios")).andExpect(status().isOk());
    }

    @Test
    void sinSesionNoSePuedenCambiar() throws Exception {
        mvc.perform(put("/api/planes/precios").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verify(precioPlanService, never()).actualizar(any());
    }

    @Test
    void unProfesionalQueNoEsAdminNoLosPuedeCambiar() throws Exception {
        sesion(false);
        mvc.perform(put("/api/planes/precios").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        verify(precioPlanService, never()).actualizar(any());
    }

    @Test
    void unAdminLosCambia() throws Exception {
        sesion(true);
        mvc.perform(put("/api/planes/precios").header("Authorization", "Bearer tok")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
        verify(precioPlanService).actualizar(any());
    }
}
