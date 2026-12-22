package com.simpleodonto.consulta.dto;

import java.time.LocalDateTime;

public record NotaAclaratoriaInfo(Long id, String texto, LocalDateTime creadaEn, String autor) {}
