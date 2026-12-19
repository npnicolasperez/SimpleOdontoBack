package com.simpleodonto.calendario.repository;

import com.simpleodonto.calendario.domain.EventoBorradoPendiente;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EventoBorradoPendienteRepository extends JpaRepository<EventoBorradoPendiente, Long> {
    List<EventoBorradoPendiente> findByProfesionalId(Long profesionalId);
}
