package com.simpleodonto.consulta.domain;

import com.simpleodonto.profesional.domain.Profesional;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;

/**
 * Nota aclaratoria sobre una consulta firmada por el paciente.
 *
 * Una vez que el paciente firma, lo firmado (fecha, motivo, descripción y monto) ya no se edita:
 * si hay que corregir o ampliar algo, se agrega una nota con fecha y autor, y lo original queda
 * intacto (historia clínica inalterable, Ley 26.529 art. 13).
 *
 * Inmutable: Hibernate nunca la actualiza, y un trigger en la DB impide UPDATE/DELETE
 * (db/manual/2026-12-firma-bloqueo.sql).
 */
@Entity
@Immutable
@Table(name = "consulta_nota", indexes = @Index(name = "idx_consulta_nota_consulta", columnList = "consulta_id"))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConsultaNota {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "consulta_id", nullable = false)
    private Consulta consulta;

    @Column(name = "texto", columnDefinition = "TEXT", nullable = false)
    private String texto;

    @Column(name = "creada_en", nullable = false)
    private LocalDateTime creadaEn;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "autor_id", nullable = false)
    private Profesional autor;
}
