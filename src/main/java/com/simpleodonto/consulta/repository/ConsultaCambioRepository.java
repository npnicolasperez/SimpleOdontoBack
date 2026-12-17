package com.simpleodonto.consulta.repository;

import com.simpleodonto.consulta.domain.ConsultaCambio;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ConsultaCambioRepository extends JpaRepository<ConsultaCambio, Long> {

    @Query("""
        SELECT c FROM ConsultaCambio c
        LEFT JOIN FETCH c.autor
        WHERE c.consulta.id = :consultaId
        ORDER BY c.fechaCambio DESC, c.id DESC
        """)
    List<ConsultaCambio> findByConsultaIdNewestFirst(@Param("consultaId") Long consultaId);

    /** Por consulta: [consultaId, cantidad de ediciones, fecha de la última]. Para el badge "Editada". */
    @Query("""
        SELECT c.consulta.id, COUNT(c), MAX(c.fechaCambio)
        FROM ConsultaCambio c
        WHERE c.consulta.id IN :consultaIds
        GROUP BY c.consulta.id
        """)
    List<Object[]> resumenPorConsulta(@Param("consultaIds") Collection<Long> consultaIds);
}
