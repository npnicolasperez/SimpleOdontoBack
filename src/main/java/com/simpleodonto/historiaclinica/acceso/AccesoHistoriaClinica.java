package com.simpleodonto.historiaclinica.acceso;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;

/**
 * Registro de accesos a la historia clínica: quién vio o descargó la historia clínica de qué paciente
 * y cuándo (medida de seguridad recomendada por la AAIP para datos de salud).
 *
 * paciente_id y profesional_id son columnas simples (sin FK) a propósito: el registro tiene que
 * sobrevivir aunque después se borre un paciente sin historia clínica o una cuenta. `autor` guarda el
 * nombre al momento del acceso por el mismo motivo. Inmutable: un trigger en la DB impide UPDATE/DELETE.
 */
@Entity
@Immutable
@Table(name = "acceso_historia_clinica",
        indexes = @Index(name = "idx_acceso_hc_paciente", columnList = "paciente_id, fecha"))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AccesoHistoriaClinica {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Hora de Argentina. */
    @Column(nullable = false)
    private LocalDateTime fecha;

    /** Null en accesos de administración (directo a la base, por mantenimiento). */
    @Column(name = "profesional_id")
    private Long profesionalId;

    @Column(nullable = false, length = 120)
    private String autor;

    @Column(name = "paciente_id", nullable = false)
    private Long pacienteId;

    // varchar explícito: con @Enumerated a secas Hibernate crea un CHECK con los valores actuales y
    // ddl-auto=update no lo actualiza al agregar acciones nuevas.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "varchar(30)")
    private AccionAcceso accion;

    /** Dato extra opcional (ej. nombre del adjunto o del estudio). */
    @Column(length = 255)
    private String detalle;

    @Column(length = 64)
    private String ip;
}
