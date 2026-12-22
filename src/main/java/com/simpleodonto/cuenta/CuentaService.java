package com.simpleodonto.cuenta;

import com.simpleodonto.notification.service.AdminNotificationService;
import com.simpleodonto.paciente.repository.PacienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
@RequiredArgsConstructor
@Slf4j
public class CuentaService {

    private static final ZoneId ZONA_AR = ZoneId.of("America/Argentina/Buenos_Aires");

    private final ProfesionalRepository    profesionalRepository;
    private final PacienteRepository       pacienteRepository;
    private final AdminNotificationService adminNotificationService;

    public record CuentaResponse(
            String nombre, String apellido, String email, String especialidad, String plan,
            String planContratado, long cantidadPacientes, LocalDateTime ultimaExportacionHcEn,
            LocalDateTime bajaSolicitadaEn, String motivoBaja) {}

    public record SolicitarBajaRequest(String motivo, boolean confirmoDescarga) {}

    @Transactional(readOnly = true)
    public CuentaResponse obtener(Profesional sesion) {
        Profesional p = recargar(sesion);
        return new CuentaResponse(
                p.getNombre(), p.getApellido(), p.getEmail(),
                p.getEspecialidad() != null ? p.getEspecialidad().getNombre() : null,
                p.getPlanSolicitado() != null ? p.getPlanSolicitado().name() : null,
                p.planEfectivo().name(),
                pacienteRepository.countByProfesionalId(p.getId()),
                p.getUltimaExportacionHcEn(), p.getBajaSolicitadaEn(), p.getMotivoBaja());
    }

    /**
     * Registra el pedido de baja y avisa al admin. NO da de baja nada: la cuenta sigue activa y la
     * suscripción de MercadoPago se cancela a mano. Exige haber descargado antes todas las historias
     * clínicas (la ley obliga al profesional a conservarlas 10 años).
     */
    @Transactional
    public CuentaResponse solicitarBaja(Profesional sesion, SolicitarBajaRequest req) {
        Profesional p = recargar(sesion);
        if (p.getBajaSolicitadaEn() != null) {
            throw new IllegalStateException("Ya solicitaste la baja de tu cuenta. Te vamos a contactar.");
        }
        if (p.getUltimaExportacionHcEn() == null || req == null || !req.confirmoDescarga()) {
            throw new IllegalArgumentException(
                    "Antes de pedir la baja tenés que descargar todas las historias clínicas y confirmar que las guardaste.");
        }
        String motivo = req.motivo() != null && !req.motivo().isBlank() ? req.motivo().trim() : null;
        if (motivo != null && motivo.length() > 1000) motivo = motivo.substring(0, 1000);
        p.setBajaSolicitadaEn(LocalDateTime.now(ZONA_AR));
        p.setMotivoBaja(motivo);
        profesionalRepository.save(p);

        long pacientes = pacienteRepository.countByProfesionalId(p.getId());
        adminNotificationService.notifyBajaSolicitada(p, pacientes);
        adminNotificationService.notifyProfesionalBajaRecibida(p);
        log.info("[Baja] profesional={} ({}) solicitó la baja", p.getId(), p.getEmail());
        return obtener(p);
    }

    private Profesional recargar(Profesional sesion) {
        return profesionalRepository.findById(sesion.getId())
                .orElseThrow(() -> new EntityNotFoundException("Profesional no encontrado"));
    }
}
