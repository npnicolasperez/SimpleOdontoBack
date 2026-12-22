package com.simpleodonto.plan.repository;

import com.simpleodonto.plan.domain.PrecioPlan;
import com.simpleodonto.profesional.domain.PlanContratado;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PrecioPlanRepository extends JpaRepository<PrecioPlan, Long> {
    Optional<PrecioPlan> findByPlan(PlanContratado plan);
}
