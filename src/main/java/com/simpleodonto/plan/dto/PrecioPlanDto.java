package com.simpleodonto.plan.dto;

import java.time.LocalDateTime;

/** plan: INICIAL | PROFESIONAL | CONSULTORIO. actualizado: null si nunca se guardó. */
public record PrecioPlanDto(String plan, String nombre, int precioMensual, LocalDateTime actualizado) {}
