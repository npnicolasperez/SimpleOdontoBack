package com.simpleodonto.plan.domain;

import com.simpleodonto.profesional.domain.PlanContratado;
import com.simpleodonto.shared.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Precio por mes de cada plan. Lo cargan los admins desde la pantalla "Precios". */
@Entity
@Table(name = "precio_plan")
@Getter
@Setter
@NoArgsConstructor
public class PrecioPlan extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true, columnDefinition = "varchar(20)")
    private PlanContratado plan;

    /** Pesos por mes, IVA incluido. */
    @Column(name = "precio_mensual", nullable = false)
    private Integer precioMensual;

    public PrecioPlan(PlanContratado plan, Integer precioMensual) {
        this.plan = plan;
        this.precioMensual = precioMensual;
    }
}
