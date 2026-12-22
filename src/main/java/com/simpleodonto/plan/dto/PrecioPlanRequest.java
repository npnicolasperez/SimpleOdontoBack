package com.simpleodonto.plan.dto;

import com.simpleodonto.profesional.domain.PlanContratado;

public record PrecioPlanRequest(PlanContratado plan, Integer precioMensual) {}
