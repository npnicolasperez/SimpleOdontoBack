package com.simpleodonto.consulta.repository;

import com.simpleodonto.consulta.domain.ConsultaArchivo;
import com.simpleodonto.consulta.dto.ArchivoInfo;
import com.simpleodonto.consulta.dto.ArchivoQuitadoInfo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ConsultaArchivoRepository extends JpaRepository<ConsultaArchivo, Long> {
    Optional<ConsultaArchivo> findByIdAndConsultaId(Long id, Long consultaId);

    /** Adjuntos vigentes CON sus bytes (para el PDF de historia clínica). */
    List<ConsultaArchivo> findByConsultaIdAndQuitadoEnIsNullOrderByIdAsc(Long consultaId);

    // Las dos queries de listado proyectan a DTO para NO traer la columna `data` (bytes del
    // archivo): listar las consultas de un paciente no necesita los archivos en sí.

    /** Adjuntos vigentes (no quitados) de la consulta. */
    @Query("""
        SELECT new com.simpleodonto.consulta.dto.ArchivoInfo(a.id, a.nombre, a.tipo)
        FROM ConsultaArchivo a
        WHERE a.consulta.id = :consultaId AND a.quitadoEn IS NULL
        ORDER BY a.id
        """)
    List<ArchivoInfo> findVigentesInfo(@Param("consultaId") Long consultaId);

    /** Adjuntos quitados de la consulta (para el historial de cambios). */
    @Query("""
        SELECT new com.simpleodonto.consulta.dto.ArchivoQuitadoInfo(a.id, a.nombre, a.tipo, a.quitadoEn)
        FROM ConsultaArchivo a
        WHERE a.consulta.id = :consultaId AND a.quitadoEn IS NOT NULL
        ORDER BY a.quitadoEn DESC
        """)
    List<ArchivoQuitadoInfo> findQuitadosInfo(@Param("consultaId") Long consultaId);

    /** Por consulta: [consultaId, cantidad de adjuntos quitados, fecha del último]. Para el badge "Editada". */
    @Query("""
        SELECT a.consulta.id, COUNT(a), MAX(a.quitadoEn)
        FROM ConsultaArchivo a
        WHERE a.consulta.id IN :consultaIds AND a.quitadoEn IS NOT NULL
        GROUP BY a.consulta.id
        """)
    List<Object[]> resumenQuitadosPorConsulta(@Param("consultaIds") Collection<Long> consultaIds);
}
