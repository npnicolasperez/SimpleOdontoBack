package com.simpleodonto.consulta.domain;

import com.simpleodonto.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "consulta_archivo")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class ConsultaArchivo extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "consulta_id", nullable = false)
    private Consulta consulta;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false)
    private String tipo;

    @Column(columnDefinition = "bytea", nullable = false)
    private byte[] data;

    /**
     * Si != null, el adjunto fue quitado de la consulta en ese momento. No se borra (es parte de la
     * historia clínica): deja de listarse en la consulta pero sigue en el historial de cambios y se
     * puede descargar.
     */
    @Column(name = "quitado_en")
    private LocalDateTime quitadoEn;
}
