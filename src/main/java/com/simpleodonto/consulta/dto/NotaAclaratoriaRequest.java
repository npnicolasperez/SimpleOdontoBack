package com.simpleodonto.consulta.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NotaAclaratoriaRequest(
        @NotBlank(message = "Escribí la nota aclaratoria")
        @Size(max = 2000, message = "La nota no puede superar los 2000 caracteres")
        String texto
) {}
