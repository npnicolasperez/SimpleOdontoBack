package com.simpleodonto.consulta.dto;

import java.time.LocalDateTime;
import java.util.List;

/** Historial de cambios de una consulta: ediciones (más reciente primero) y adjuntos quitados. */
public record ConsultaHistorialResponse(
        List<Edicion>            ediciones,
        List<ArchivoQuitadoInfo> archivosQuitados
) {
    public record Edicion(Long id, LocalDateTime fecha, String autor, List<Campo> campos) {}

    /** campo: clave técnica (fecha, motivo, descripcion, monto, tipoPago, consultorio, obraSocial). */
    public record Campo(String campo, String antes, String despues) {}
}
