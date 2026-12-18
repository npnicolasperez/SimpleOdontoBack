package com.simpleodonto.profesional.domain;

import com.simpleodonto.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "profesional")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class Profesional extends BaseEntity {

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false)
    private String apellido;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(unique = true)
    private String googleId;

    /**
     * ID de la suscripción (preapproval) creada en MercadoPago al pre-registrarse. Se setea cuando
     * AuthService.invitar() crea la preapproval con external_reference=email y se usa para correlacionar
     * cuando el webhook llega — aunque la fuente de verdad para vincular es el external_reference (email).
     */
    @Column(name = "mp_preapproval_id", unique = true)
    private String mpPreapprovalId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "especialidad_id")
    private Especialidad especialidad;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean perfilCompleto;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(20)")
    @Builder.Default
    private EstadoProfesional estado = EstadoProfesional.PENDIENTE;

    @Column(nullable = false)
    @Builder.Default
    private boolean test = false;

    @Column(name = "google_calendar_refresh_token", length = 512)
    private String googleCalendarRefreshToken;

    @Column(name = "google_calendar_channel_id")
    private String googleCalendarChannelId;

    @Column(name = "google_calendar_resource_id")
    private String googleCalendarResourceId;

    @Column(name = "google_calendar_webhook_expiry")
    private Long googleCalendarWebhookExpiry;

    @Column(name = "google_calendar_sync_token")
    private String googleCalendarSyncToken;

    /**
     * Plan que eligió en la landing al solicitar acceso (MENSUAL o ANUAL). Es la "intención"
     * del profesional al registrarse — no la suscripción activa. Sirve al admin para saber qué
     * cobrarle en la activación manual, y en el futuro para preseleccionar el plan al armar el
     * link de MP. Nullable porque los registros previos a esta feature no lo tienen.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "plan_solicitado", columnDefinition = "varchar(20)")
    private PlanSolicitado planSolicitado;

    /**
     * Si != null, el profesional pidió la baja de la cuenta en ese momento (hora AR). La baja NO es
     * automática: la procesa el admin a mano (cancelar la suscripción en MercadoPago y, después del
     * plazo, eliminar los datos). Mientras tanto la cuenta sigue funcionando.
     */
    @Column(name = "baja_solicitada_en")
    private java.time.LocalDateTime bajaSolicitadaEn;

    @Column(name = "motivo_baja", columnDefinition = "TEXT")
    private String motivoBaja;

    /** Última vez que descargó el ZIP con todas las historias clínicas (requisito para pedir la baja). */
    @Column(name = "ultima_exportacion_hc_en")
    private java.time.LocalDateTime ultimaExportacionHcEn;
}
