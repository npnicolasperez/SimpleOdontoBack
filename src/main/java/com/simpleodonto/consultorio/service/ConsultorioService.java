package com.simpleodonto.consultorio.service;

import com.simpleodonto.consulta.repository.ConsultaRepository;
import com.simpleodonto.consultorio.domain.Consultorio;
import com.simpleodonto.consultorio.dto.ConsultorioRequest;
import com.simpleodonto.consultorio.dto.ConsultorioResponse;
import com.simpleodonto.consultorio.repository.ConsultorioRepository;
import com.simpleodonto.finanzas.repository.CobroObraSocialRepository;
import com.simpleodonto.finanzas.repository.EgresoRepository;
import com.simpleodonto.finanzas.repository.IngresoRepository;
import com.simpleodonto.profesional.domain.Profesional;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ConsultorioService {

    private final ConsultorioRepository      consultorioRepository;
    private final ConsultaRepository         consultaRepository;
    private final IngresoRepository          ingresoRepository;
    private final EgresoRepository           egresoRepository;
    private final CobroObraSocialRepository  cobroObraSocialRepository;

    public List<ConsultorioResponse> listar(Profesional profesional) {
        return consultorioRepository.findByProfesionalId(profesional.getId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public ConsultorioResponse crear(ConsultorioRequest req, Profesional profesional) {
        // Límite del plan (el Inicial incluye uno solo). Si bajó de plan con más cargados, los conserva
        // y sigue usándolos: solo no puede sumar nuevos.
        Integer max = profesional.planEfectivo().maxConsultorios();
        if (max != null && consultorioRepository.countByProfesionalId(profesional.getId()) >= max) {
            throw new IllegalStateException("Tu plan " + profesional.planEfectivo().etiqueta() + " incluye "
                    + (max == 1 ? "un solo consultorio" : max + " consultorios")
                    + ". Para sumar otro, pasate al plan Profesional.");
        }
        Consultorio consultorio = Consultorio.builder()
                .profesional(profesional)
                .nombre(req.nombre())
                .build();
        return toResponse(consultorioRepository.save(consultorio));
    }

    @Transactional
    public ConsultorioResponse actualizar(Long id, ConsultorioRequest req, Profesional profesional) {
        Consultorio consultorio = consultorioRepository.findByIdAndProfesionalId(id, profesional.getId())
                .orElseThrow(() -> new EntityNotFoundException("Consultorio no encontrado"));
        consultorio.setNombre(req.nombre());
        return toResponse(consultorioRepository.save(consultorio));
    }

    @Transactional
    public void eliminar(Long id, Profesional profesional) {
        Consultorio consultorio = consultorioRepository.findByIdAndProfesionalId(id, profesional.getId())
                .orElseThrow(() -> new EntityNotFoundException("Consultorio no encontrado"));
        if (consultaRepository.existsByConsultorioId(id))
            throw new IllegalStateException("No se puede eliminar el consultorio porque tiene consultas asociadas.");
        if (ingresoRepository.existsByConsultorioId(id))
            throw new IllegalStateException("No se puede eliminar el consultorio porque tiene ingresos asociados.");
        if (egresoRepository.existsByConsultorioId(id))
            throw new IllegalStateException("No se puede eliminar el consultorio porque tiene egresos asociados.");
        if (cobroObraSocialRepository.existsByConsultorioId(id))
            throw new IllegalStateException("No se puede eliminar el consultorio porque tiene cobros de obra social asociados.");
        consultorioRepository.delete(consultorio);
    }

    private ConsultorioResponse toResponse(Consultorio c) {
        return new ConsultorioResponse(
                c.getId(), c.getNombre(),
                c.getDateCreated(), c.getLastUpdated()
        );
    }
}
