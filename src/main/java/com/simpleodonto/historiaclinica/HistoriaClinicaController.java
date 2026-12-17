package com.simpleodonto.historiaclinica;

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

    /** Historia clínica completa del paciente en PDF (copia para el paciente, Ley 26.529). */
    @GetMapping("/api/pacientes/{id}/historia-clinica/pdf")
    public ResponseEntity<byte[]> descargarPdf(@PathVariable Long id, HttpServletRequest request) {
        Profesional profesional = tokenService.resolve(request);
        HistoriaClinicaPdfService.PdfGenerado pdf = historiaClinicaPdfService.generar(id, profesional);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(pdf.nombreArchivo()).build().toString())
                .body(pdf.contenido());
    }
}
