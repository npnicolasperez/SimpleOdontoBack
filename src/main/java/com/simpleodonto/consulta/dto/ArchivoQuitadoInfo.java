package com.simpleodonto.consulta.dto;

import java.time.LocalDateTime;

public record ArchivoQuitadoInfo(Long id, String nombre, String tipo, LocalDateTime quitadoEn) {}
