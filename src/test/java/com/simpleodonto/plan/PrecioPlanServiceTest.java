package com.simpleodonto.plan;

import com.simpleodonto.plan.domain.PrecioPlan;
import com.simpleodonto.plan.dto.PrecioPlanDto;
import com.simpleodonto.plan.dto.PrecioPlanRequest;
import com.simpleodonto.plan.repository.PrecioPlanRepository;
import com.simpleodonto.plan.service.PrecioPlanService;
import com.simpleodonto.profesional.domain.PlanContratado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PrecioPlanServiceTest {

    @Mock PrecioPlanRepository repository;
    @InjectMocks PrecioPlanService service;

    /** "Base" en memoria. */
    final Map<PlanContratado, PrecioPlan> base = new EnumMap<>(PlanContratado.class);

    @BeforeEach
    void setUp() {
        when(repository.findByPlan(any())).thenAnswer(inv -> Optional.ofNullable(base.get(inv.<PlanContratado>getArgument(0))));
        when(repository.save(any(PrecioPlan.class))).thenAnswer(inv -> {
            PrecioPlan p = inv.getArgument(0); base.put(p.getPlan(), p); return p;
        });
    }

    @Test
    void alArrancarCargaLosPreciosDelDocumentoEnLosPlanesSinPrecio() {
        base.put(PlanContratado.INICIAL, new PrecioPlan(PlanContratado.INICIAL, 30_000)); // ya cargado por un admin
        service.cargarPreciosIniciales();
        assertThat(base.get(PlanContratado.INICIAL).getPrecioMensual()).isEqualTo(30_000); // no lo pisa
        assertThat(base.get(PlanContratado.PROFESIONAL).getPrecioMensual()).isEqualTo(44_900);
        assertThat(base.get(PlanContratado.CONSULTORIO).getPrecioMensual()).isEqualTo(69_900);
    }

    @Test
    void listaLosTresPlanesEnOrden() {
        service.cargarPreciosIniciales();
        List<PrecioPlanDto> lista = service.listar();
        assertThat(lista).extracting(PrecioPlanDto::plan).containsExactly("INICIAL", "PROFESIONAL", "CONSULTORIO");
        assertThat(lista).extracting(PrecioPlanDto::nombre).containsExactly("Inicial", "Profesional", "Consultorio");
        assertThat(lista).extracting(PrecioPlanDto::precioMensual).containsExactly(32_900, 44_900, 69_900);
    }

    @Test
    void guardaElPrecioNuevo() {
        service.cargarPreciosIniciales();
        service.actualizar(List.of(new PrecioPlanRequest(PlanContratado.PROFESIONAL, 47_500)));
        assertThat(service.precio(PlanContratado.PROFESIONAL)).isEqualTo(47_500);
        assertThat(service.precio(PlanContratado.INICIAL)).isEqualTo(32_900);
    }

    @Test
    void rechazaPreciosInvalidosSinGuardarNada() {
        service.cargarPreciosIniciales();
        var cambios = List.of(new PrecioPlanRequest(PlanContratado.INICIAL, 35_000),
                              new PrecioPlanRequest(PlanContratado.PROFESIONAL, 0));
        assertThatThrownBy(() -> service.actualizar(cambios))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El precio del plan Profesional tiene que ser mayor a $0.");
        assertThat(service.precio(PlanContratado.INICIAL)).isEqualTo(32_900); // tampoco guardó el válido
    }

    @Test
    void sinPrecioEnLaBaseUsaElDelDocumento() {
        assertThat(service.precio(PlanContratado.CONSULTORIO)).isEqualTo(69_900);
        verify(repository, never()).save(any());
    }
}
