package com.simpleodonto.calendario.domain;

import com.simpleodonto.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * Evento de Google Calendar que falta borrar: el turno se eliminó en HolaDoc mientras el calendario
 * estaba desconectado. Se guarda aparte porque la fila del turno ya no existe. Sin FK al
 * profesional a propósito: es dato transitorio y no debe trabar el borrado de una cuenta.
 */
@Entity
@Table(name = "evento_borrado_pendiente", indexes = @Index(name = "idx_evento_borrado_prof", columnList = "profesional_id"))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EventoBorradoPendiente extends BaseEntity {

    @Column(name = "profesional_id", nullable = false)
    private Long profesionalId;

    @Column(name = "google_event_id", nullable = false)
    private String googleEventId;
}
