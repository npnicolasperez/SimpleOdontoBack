package com.simpleodonto.consulta.domain;

import com.simpleodonto.profesional.domain.Profesional;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Registro de una edición de consulta (historia clínica inalterable, Ley 26.529 art. 13).
 *
 * La consulta siempre guarda el estado ACTUAL; acá se guarda solo lo que había ANTES de cada
 * edición, y solo de los campos que cambiaron — una fila por edición, ninguna si la consulta nunca
 * se edita. El valor "después" de cada cambio es el "antes" del cambio siguiente sobre ese campo,
 * o el valor actual de la consulta si fue el último.
 *
 * Inmutable: Hibernate nunca la actualiza, y un trigger en la DB impide UPDATE/DELETE.
 */
@Entity
@Immutable
@Table(name = "consulta_cambio", indexes = @Index(name = "idx_consulta_cambio_consulta", columnList = "consulta_id"))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConsultaCambio {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "consulta_id", nullable = false)
    private Consulta consulta;

    @Column(name = "fecha_cambio", nullable = false)
    private LocalDateTime fechaCambio;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "autor_id", nullable = false)
    private Profesional autor;

    /**
     * Campo → valor anterior, como texto legible (consultorio/obra social/medio de pago por nombre,
     * así el historial se entiende aunque después se renombren). Ver ConsultaService.snapshot().
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "valores_anteriores", columnDefinition = "jsonb", nullable = false)
    private Map<String, String> valoresAnteriores;
}
