package com.simpleodonto.consulta.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AnularConsultaRequest(
        @NotBlank(message = "Indicá el motivo de la anulación")
        @Size(max = 500, message = "El motivo no puede superar los 500 caracteres")
        String motivo
) {}
