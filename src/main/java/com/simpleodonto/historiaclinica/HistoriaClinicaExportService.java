package com.simpleodonto.historiaclinica;

import com.simpleodonto.historiaclinica.acceso.AccionAcceso;
import com.simpleodonto.historiaclinica.acceso.AccesoHistoriaClinicaService;
import com.simpleodonto.paciente.repository.PacienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exporta TODAS las historias clínicas del profesional en un ZIP (un PDF por paciente + un índice).
 * Se usa para que el profesional tenga su propia copia y, en particular, antes de pedir la baja de la
 * cuenta: la ley le exige conservar las historias clínicas 10 años.
 *
 * El ZIP se escribe directo en la respuesta HTTP a medida que se genera cada PDF, así no se arma
 * entero en memoria y la descarga empieza enseguida (con muchos pacientes puede tardar un minuto).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HistoriaClinicaExportService {

    private static final ZoneId ZONA_AR = ZoneId.of("America/Argentina/Buenos_Aires");

    private final HistoriaClinicaPdfService pdfService;
    private final PacienteRepository        pacienteRepository;
    private final ProfesionalRepository     profesionalRepository;
    private final AccesoHistoriaClinicaService accesoService;

    public String nombreArchivo() {
        return "historias-clinicas-" + LocalDateTime.now(ZONA_AR).toLocalDate() + ".zip";
    }

    public void exportarTodas(Profesional profesional, AccesoHistoriaClinicaService.Origen origen,
                              OutputStream destino) throws IOException {
        List<Long> pacienteIds = pacienteRepository.findIdsByProfesionalId(profesional.getId());
        StringBuilder indice = new StringBuilder()
                .append("Historias clínicas exportadas desde HolaDoc\n")
                .append("Fecha de exportación: ")
                .append(LocalDateTime.now(ZONA_AR).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))
                .append("\nCantidad de pacientes: ").append(pacienteIds.size()).append("\n\n")
                .append("La ley 26.529 obliga a conservar las historias clínicas por un mínimo de 10 años.\n")
                .append("Guardá este archivo en un lugar seguro.\n\n");

        int errores = 0;
        try (ZipOutputStream zip = new ZipOutputStream(destino)) {
            for (Long pacienteId : pacienteIds) {
                try {
                    HistoriaClinicaPdfService.PdfGenerado pdf = pdfService.generar(pacienteId, profesional);
                    // El id evita choques entre pacientes con el mismo nombre.
                    String nombre = pdf.nombreArchivo().replace(".pdf", "-" + pacienteId + ".pdf");
                    zip.putNextEntry(new ZipEntry(nombre));
                    zip.write(pdf.contenido());
                    zip.closeEntry();
                    indice.append("- ").append(nombre).append('\n');
                } catch (IOException e) {
                    throw e; // el cliente cortó la descarga: no tiene sentido seguir
                } catch (Exception e) {
                    errores++;
                    log.error("[ExportHC] no se pudo generar el PDF del paciente {} (profesional {})", pacienteId, profesional.getId(), e);
                    indice.append("- ERROR: no se pudo generar la historia clínica del paciente #").append(pacienteId)
                          .append(". Descargala desde la ficha del paciente o contactanos.\n");
                }
            }
            zip.putNextEntry(new ZipEntry("LEEME.txt"));
            zip.write(indice.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        registrarExportacion(profesional.getId());
        accesoService.registrarVarios(origen, pacienteIds, AccionAcceso.EXPORTAR_TODAS);
        log.info("[ExportHC] profesional={} exportó {} historias clínicas ({} con error)", profesional.getId(), pacienteIds.size(), errores);
    }

    /** save() del repositorio ya corre en su propia transacción (esto se llama desde el hilo de la descarga). */
    private void registrarExportacion(Long profesionalId) {
        profesionalRepository.findById(profesionalId).ifPresent(p -> {
            p.setUltimaExportacionHcEn(LocalDateTime.now(ZONA_AR));
            profesionalRepository.save(p);
        });
    }
}
