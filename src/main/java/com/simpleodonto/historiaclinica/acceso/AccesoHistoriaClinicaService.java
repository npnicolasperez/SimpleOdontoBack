package com.simpleodonto.historiaclinica.acceso;

import com.simpleodonto.profesional.domain.Profesional;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;

/**
 * Registra los accesos a la historia clínica. Se graba en segundo plano (@Async) para no demorar la
 * respuesta, y un error al registrar nunca rompe la operación del usuario.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AccesoHistoriaClinicaService {

    private static final ZoneId ZONA_AR = ZoneId.of("America/Argentina/Buenos_Aires");
    /** Las vistas repetidas del mismo paciente dentro de esta ventana se registran una sola vez. */
    private static final int MINUTOS_AGRUPAR_VISTAS = 30;

    private final AccesoHistoriaClinicaRepository repository;

    /**
     * Última vista registrada por profesional+paciente+acción. La pantalla suele pedir la ficha dos
     * veces casi juntas: sin este control atómico en memoria, los dos hilos async consultan la base
     * antes de que el otro grabe y quedan dos filas. La consulta a la base cubre los reinicios.
     */
    private final java.util.concurrent.ConcurrentHashMap<String, LocalDateTime> ultimaVista = new java.util.concurrent.ConcurrentHashMap<>();

    /** Datos del request que hay que capturar ANTES de pasar al hilo async. */
    public record Origen(Long profesionalId, String autor, String ip) {
        public static Origen de(Profesional p, HttpServletRequest request) {
            return new Origen(p.getId(), nombreDe(p), ipDe(request));
        }
    }

    @Async
    public void registrar(Origen origen, Long pacienteId, AccionAcceso accion, String detalle) {
        try {
            LocalDateTime ahora = LocalDateTime.now(ZONA_AR);
            if (accion.esVista()) {
                LocalDateTime limite = ahora.minusMinutes(MINUTOS_AGRUPAR_VISTAS);
                String clave = origen.profesionalId() + ":" + pacienteId + ":" + accion;
                boolean[] registrar = {false};
                ultimaVista.compute(clave, (k, previa) -> {
                    if (previa != null && previa.isAfter(limite)) return previa;
                    registrar[0] = true;
                    return ahora;
                });
                if (!registrar[0] || repository.existsByProfesionalIdAndPacienteIdAndAccionAndFechaAfter(
                        origen.profesionalId(), pacienteId, accion, limite)) {
                    return;
                }
                ultimaVista.values().removeIf(f -> f.isBefore(limite)); // que el mapa no crezca sin límite
            }
            repository.save(fila(origen, pacienteId, accion, detalle, ahora));
        } catch (Exception e) {
            log.error("[AccesoHC] no se pudo registrar {} del paciente {} (profesional {})",
                    accion, pacienteId, origen.profesionalId(), e);
        }
    }

    /** Una fila por paciente (exportación de todas las historias clínicas). */
    @Async
    public void registrarVarios(Origen origen, Collection<Long> pacienteIds, AccionAcceso accion) {
        try {
            LocalDateTime ahora = LocalDateTime.now(ZONA_AR);
            repository.saveAll(pacienteIds.stream().map(id -> fila(origen, id, accion, null, ahora)).toList());
        } catch (Exception e) {
            log.error("[AccesoHC] no se pudo registrar {} de {} pacientes (profesional {})",
                    accion, pacienteIds.size(), origen.profesionalId(), e);
        }
    }

    public List<AccesoHistoriaClinica> listar(Long pacienteId) {
        return repository.findByPacienteIdOrderByFechaDescIdDesc(pacienteId, PageRequest.of(0, 300));
    }

    private static AccesoHistoriaClinica fila(Origen o, Long pacienteId, AccionAcceso accion, String detalle, LocalDateTime fecha) {
        return AccesoHistoriaClinica.builder()
                .fecha(fecha)
                .profesionalId(o.profesionalId())
                .autor(o.autor())
                .pacienteId(pacienteId)
                .accion(accion)
                .detalle(detalle != null && detalle.length() > 255 ? detalle.substring(0, 255) : detalle)
                .ip(o.ip())
                .build();
    }

    private static String nombreDe(Profesional p) {
        String n = ((p.getNombre() != null ? p.getNombre() : "") + " " + (p.getApellido() != null ? p.getApellido() : "")).trim();
        return n.isEmpty() ? p.getEmail() : n;
    }

    /** IP real del usuario: el sitio pasa por Cloudflare, que la manda en CF-Connecting-IP. */
    private static String ipDe(HttpServletRequest request) {
        String ip = request.getHeader("CF-Connecting-IP");
        if (ip == null || ip.isBlank()) {
            String xff = request.getHeader("X-Forwarded-For");
            ip = xff != null && !xff.isBlank() ? xff.split(",")[0].trim() : request.getRemoteAddr();
        }
        return ip != null && ip.length() > 64 ? ip.substring(0, 64) : ip;
    }
}
