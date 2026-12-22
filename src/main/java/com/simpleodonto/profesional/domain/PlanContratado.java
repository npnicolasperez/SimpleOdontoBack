package com.simpleodonto.profesional.domain;

/**
 * Plan comercial de la cuenta: define qué funciones ve el profesional (ver la propuesta comercial,
 * "Los tres planes y el reparto de funciones"). No confundir con {@link PlanSolicitado}, que es cada
 * cuánto paga (mensual o anual).
 */
public enum PlanContratado {
    INICIAL("Inicial"),
    PROFESIONAL("Profesional"),
    CONSULTORIO("Consultorio");

    private final String etiqueta;

    PlanContratado(String etiqueta) { this.etiqueta = etiqueta; }

    public String etiqueta() { return etiqueta; }

    /** Finanzas completa: resumen, movimientos, pendientes, egresos, estadística y cobro de OS en lote. */
    public boolean incluyeFinanzas() { return this != INICIAL; }

    /** Estudios: editor de radiografías (anotaciones, mediciones, calibración). */
    public boolean incluyeEditorEstudios() { return this != INICIAL; }

    /** Cuántos consultorios puede cargar; null = sin límite. */
    public Integer maxConsultorios() { return this == INICIAL ? 1 : null; }
}
