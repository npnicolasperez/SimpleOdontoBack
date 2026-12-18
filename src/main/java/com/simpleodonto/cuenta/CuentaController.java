package com.simpleodonto.cuenta;

import com.simpleodonto.historiaclinica.acceso.AccesoHistoriaClinicaService;
import com.simpleodonto.historiaclinica.HistoriaClinicaExportService;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.shared.security.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/cuenta")
@RequiredArgsConstructor
public class CuentaController {

    private final CuentaService                cuentaService;
    private final HistoriaClinicaExportService exportService;
    private final TokenService                 tokenService;

    @GetMapping
    public CuentaService.CuentaResponse obtener(HttpServletRequest request) {
        return cuentaService.obtener(tokenService.resolve(request));
    }

    /** ZIP con todas las historias clínicas del profesional (un PDF por paciente). Se genera mientras se descarga. */
    @GetMapping("/historias-clinicas.zip")
    public ResponseEntity<StreamingResponseBody> exportarHistoriasClinicas(HttpServletRequest request) {
        Profesional profesional = tokenService.resolve(request);
        // El request no se puede usar dentro del streaming (otro hilo): se captura antes.
        AccesoHistoriaClinicaService.Origen origen = AccesoHistoriaClinicaService.Origen.de(profesional, request);
        StreamingResponseBody cuerpo = out -> exportService.exportarTodas(profesional, origen, out);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(exportService.nombreArchivo()).build().toString())
                .body(cuerpo);
    }

    @PostMapping("/solicitar-baja")
    public CuentaService.CuentaResponse solicitarBaja(@RequestBody CuentaService.SolicitarBajaRequest req,
                                                     HttpServletRequest request) {
        return cuentaService.solicitarBaja(tokenService.resolve(request), req);
    }
}
