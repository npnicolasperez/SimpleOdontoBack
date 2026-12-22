package com.simpleodonto.plan.service;

import com.simpleodonto.plan.domain.PrecioPlan;
import com.simpleodonto.plan.dto.PrecioPlanDto;
import com.simpleodonto.plan.dto.PrecioPlanRequest;
import com.simpleodonto.plan.repository.PrecioPlanRepository;
import com.simpleodonto.profesional.domain.PlanContratado;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class PrecioPlanService {

    /** Precios de la propuesta comercial (diciembre 2026). Solo se usan si el plan todavía no tiene precio en la base. */
    static final Map<PlanContratado, Integer> PRECIOS_INICIALES = Map.of(
            PlanContratado.INICIAL,     32_900,
            PlanContratado.PROFESIONAL, 44_900,
            PlanContratado.CONSULTORIO, 69_900);

    static final int PRECIO_MAXIMO = 10_000_000;

    private final PrecioPlanRepository repository;

    /** Al arrancar, carga los precios iniciales de los planes que no tienen (no pisa los que ya cargó un admin). */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void cargarPreciosIniciales() {
        for (PlanContratado plan : PlanContratado.values()) {
            if (repository.findByPlan(plan).isEmpty()) {
                repository.save(new PrecioPlan(plan, PRECIOS_INICIALES.get(plan)));
                log.info("[PrecioPlan] Precio inicial del plan {}: ${}", plan, PRECIOS_INICIALES.get(plan));
            }
        }
    }

    @Transactional(readOnly = true)
    public List<PrecioPlanDto> listar() {
        return Arrays.stream(PlanContratado.values()).map(this::dto).toList();
    }

    @Transactional(readOnly = true)
    public int precio(PlanContratado plan) {
        return repository.findByPlan(plan).map(PrecioPlan::getPrecioMensual).orElse(PRECIOS_INICIALES.get(plan));
    }

    @Transactional
    public List<PrecioPlanDto> actualizar(List<PrecioPlanRequest> cambios) {
        if (cambios == null || cambios.isEmpty()) throw new IllegalArgumentException("No hay precios para guardar.");
        for (PrecioPlanRequest c : cambios) {
            if (c == null || c.plan() == null) throw new IllegalArgumentException("Falta indicar el plan.");
            if (c.precioMensual() == null || c.precioMensual() <= 0 || c.precioMensual() > PRECIO_MAXIMO) {
                throw new IllegalArgumentException("El precio del plan " + c.plan().etiqueta() + " tiene que ser mayor a $0.");
            }
        }
        for (PrecioPlanRequest c : cambios) {
            PrecioPlan p = repository.findByPlan(c.plan()).orElseGet(() -> new PrecioPlan(c.plan(), c.precioMensual()));
            p.setPrecioMensual(c.precioMensual());
            repository.save(p);
        }
        return listar();
    }

    private PrecioPlanDto dto(PlanContratado plan) {
        return repository.findByPlan(plan)
                .map(p -> new PrecioPlanDto(plan.name(), plan.etiqueta(), p.getPrecioMensual(), p.getLastUpdated()))
                .orElse(new PrecioPlanDto(plan.name(), plan.etiqueta(), PRECIOS_INICIALES.get(plan), null));
    }
}
