package com.simpleodonto.historiaclinica;

import java.util.List;
import java.time.LocalDateTime;
import jakarta.persistence.EntityNotFoundException;
import com.simpleodonto.paciente.repository.PacienteRepository;
import com.simpleodonto.historiaclinica.acceso.AccionAcceso;
import com.simpleodonto.historiaclinica.acceso.AccesoHistoriaClinicaService;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.shared.security.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequiredArgsConstructor
public class HistoriaClinicaController {

    private final HistoriaClinicaPdfService historiaClinicaPdfService;
    private final TokenService              tokenService;
    private final AccesoHistoriaClinicaService accesoService;
    private final PacienteRepository        pacienteRepository;

    public record AccesoResponse(LocalDateTime fecha, AccionAcceso accion, String autor, String detalle, String ip) {}

    /** Registro de accesos a la historia clínica del paciente (más reciente primero). */
    @GetMapping("/api/pacientes/{id}/accesos")
    public List<AccesoResponse> accesos(@PathVariable Long id, HttpServletRequest request) {
        Profesional profesional = tokenService.resolve(request);
        pacienteRepository.findByIdAndProfesionalId(id, profesional.getId())
                .orElseThrow(() -> new EntityNotFoundException("Paciente no encontrado"));
        return accesoService.listar(id).stream()
                .map(a -> new AccesoResponse(a.getFecha(), a.getAccion(), a.getAutor(), a.getDetalle(), a.getIp()))
                .toList();
    }

    /** Historia clínica completa del paciente en PDF (copia para el paciente, Ley 26.529). */
    @GetMapping("/api/pacientes/{id}/historia-clinica/pdf")
    public ResponseEntity<byte[]> descargarPdf(@PathVariable Long id, HttpServletRequest request) {
        Profesional profesional = tokenService.resolve(request);
        HistoriaClinicaPdfService.PdfGenerado pdf = historiaClinicaPdfService.generar(id, profesional);
        accesoService.registrar(AccesoHistoriaClinicaService.Origen.de(profesional, request), id, AccionAcceso.DESCARGAR_PDF, null);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(pdf.nombreArchivo()).build().toString())
                .body(pdf.contenido());
    }
}
