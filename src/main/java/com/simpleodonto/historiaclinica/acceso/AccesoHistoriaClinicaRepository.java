package com.simpleodonto.historiaclinica.acceso;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface AccesoHistoriaClinicaRepository extends JpaRepository<AccesoHistoriaClinica, Long> {

    boolean existsByProfesionalIdAndPacienteIdAndAccionAndFechaAfter(
            Long profesionalId, Long pacienteId, AccionAcceso accion, LocalDateTime desde);

    List<AccesoHistoriaClinica> findByPacienteIdOrderByFechaDescIdDesc(Long pacienteId, Pageable pageable);
}
