package com.simpleodonto.consulta.repository;

import com.simpleodonto.consulta.domain.ConsultaNota;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ConsultaNotaRepository extends JpaRepository<ConsultaNota, Long> {

    @Query("""
        SELECT n FROM ConsultaNota n
        LEFT JOIN FETCH n.autor
        WHERE n.consulta.id = :consultaId
        ORDER BY n.creadaEn ASC, n.id ASC
        """)
    List<ConsultaNota> findByConsultaIdOrdenadas(@Param("consultaId") Long consultaId);
}
