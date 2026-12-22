package com.simpleodonto.historiaclinica;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import com.simpleodonto.consulta.domain.Consulta;
import com.simpleodonto.consulta.domain.ConsultaArchivo;
import com.simpleodonto.consulta.domain.TipoPago;
import com.simpleodonto.consulta.dto.ArchivoQuitadoInfo;
import com.simpleodonto.consulta.dto.ConsultaHistorialResponse;
import com.simpleodonto.consulta.repository.ConsultaArchivoRepository;
import com.simpleodonto.consulta.repository.ConsultaNotaRepository;
import com.simpleodonto.consulta.domain.ConsultaNota;
import com.simpleodonto.consulta.repository.ConsultaRepository;
import com.simpleodonto.consulta.service.ConsultaService;
import com.simpleodonto.estudio.domain.Estudio;
import com.simpleodonto.estudio.repository.EstudioRepository;
import com.simpleodonto.paciente.domain.Odontograma;
import com.simpleodonto.paciente.domain.Paciente;
import com.simpleodonto.paciente.domain.PacienteObraSocial;
import com.simpleodonto.paciente.repository.OdontogramaRepository;
import com.simpleodonto.paciente.repository.PacienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Genera el PDF con la historia clínica completa de un paciente (Ley 26.529: el paciente tiene
 * derecho a una copia; también sirve para entregarle todo al profesional si se da de baja).
 *
 * Incluye datos y antecedentes del paciente, todas las consultas en orden cronológico (las anuladas
 * marcadas, con su historial de cambios, adjuntos de imagen y firma del paciente), odontogramas y
 * estudios con sus trazos. No incluye montos: son administrativos, no clínicos.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HistoriaClinicaPdfService {

    private static final ZoneId ZONA_AR = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final DateTimeFormatter F_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter F_FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private static final Color NEGRO = new Color(17, 17, 17);
    private static final Color GRIS  = new Color(110, 110, 110);
    private static final Color GRIS_CLARO = new Color(225, 225, 225);
    private static final Color ROJO  = new Color(185, 28, 28);

    private static final Font F_TITULO    = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, NEGRO);
    private static final Font F_SUBTITULO = FontFactory.getFont(FontFactory.HELVETICA, 12, GRIS);
    private static final Font F_SECCION   = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13, NEGRO);
    private static final Font F_NEGRITA   = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, NEGRO);
    private static final Font F_NORMAL    = FontFactory.getFont(FontFactory.HELVETICA, 10, NEGRO);
    private static final Font F_CHICO     = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, GRIS);
    private static final Font F_CHICO_NEG = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f, GRIS);
    private static final Font F_ROJO      = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, ROJO);
    private static final Font F_TACHADO   = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, Font.STRIKETHRU, GRIS);

    private static final Map<String, String> CAMPO_LABEL = Map.of(
            "fecha", "Fecha", "motivo", "Motivo", "descripcion", "Descripción", "monto", "Monto",
            "tipoPago", "Tipo de pago", "consultorio", "Consultorio", "obraSocial", "Obra social");
    private static final Map<String, String> CARA_LABEL = Map.of(
            "o", "Oclusal / incisal", "v", "Vestibular", "l", "Lingual / palatino", "m", "Mesial", "d", "Distal");
    private static final Map<String, String> CONDICION_LABEL = Map.of(
            "caries", "Caries", "arreglo", "Arreglo / obturación", "corona", "Corona",
            "extraccion", "Extracción indicada", "ausente", "Ausente");

    private final PacienteRepository        pacienteRepository;
    private final ConsultaRepository        consultaRepository;
    private final ConsultaArchivoRepository consultaArchivoRepository;
    private final ConsultaNotaRepository    consultaNotaRepository;
    private final ConsultaService           consultaService;
    private final OdontogramaRepository     odontogramaRepository;
    private final EstudioRepository         estudioRepository;
    private final ProfesionalRepository     profesionalRepository;

    /** Datos del archivo generado (bytes + nombre sugerido para la descarga). */
    public record PdfGenerado(byte[] contenido, String nombreArchivo) {}

    @Transactional(readOnly = true)
    public PdfGenerado generar(Long pacienteId, Profesional profesionalSesion) {
        // Se relee dentro de esta transacción: la especialidad es LAZY y, en la exportación masiva
        // (ZIP), esto corre en un hilo aparte donde el profesional de la sesión ya está desconectado.
        Profesional profesional = profesionalRepository.findById(profesionalSesion.getId())
                .orElseThrow(() -> new EntityNotFoundException("Profesional no encontrado"));
        Paciente paciente = pacienteRepository.findByIdAndProfesionalId(pacienteId, profesional.getId())
                .orElseThrow(() -> new EntityNotFoundException("Paciente no encontrado"));
        LocalDateTime emitida = LocalDateTime.now(ZONA_AR);
        String nombrePaciente = nombreCompleto(paciente.getApellido(), paciente.getNombre());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 42, 42, 48, 56);
        PdfWriter writer = PdfWriter.getInstance(doc, out);
        // Sin esto, una imagen que no entra en la página se difiere y el texto siguiente se adelanta.
        writer.setStrictImageSequence(true);
        writer.setPageEvent(new PiePagina("Historia clínica de " + nombrePaciente + " · emitida el " + emitida.format(F_FECHA_HORA)));
        doc.addTitle("Historia clínica — " + nombrePaciente);
        doc.addAuthor(nombreProfesional(profesional));
        doc.addCreator("HolaDoc");
        doc.open();

        encabezado(doc, paciente, profesional, emitida);
        datosPaciente(doc, paciente);
        antecedentes(doc, paciente);
        consultas(doc, writer, paciente, profesional);
        odontogramas(doc, paciente);
        estudios(doc, writer, paciente, profesional);

        Paragraph cierre = new Paragraph(
                "Este documento es una copia de la historia clínica registrada en HolaDoc a la fecha de emisión. "
                + "Los registros de historia clínica no se borran: las consultas anuladas y las modificaciones "
                + "quedan registradas y se incluyen en esta copia.", F_CHICO);
        cierre.setSpacingBefore(18);
        doc.add(cierre);
        doc.close();

        log.info("[HistoriaClinicaPdf] profesional={} generó la historia clínica del paciente={}", profesional.getId(), pacienteId);
        String nombreArchivo = "historia-clinica-" + slug(paciente.getApellido() + "-" + paciente.getNombre())
                + "-" + emitida.toLocalDate() + ".pdf";
        return new PdfGenerado(out.toByteArray(), nombreArchivo);
    }

    // ── Secciones ──────────────────────────────────────────────────────────

    private void encabezado(Document doc, Paciente p, Profesional prof, LocalDateTime emitida) {
        doc.add(new Paragraph("Historia clínica", F_TITULO));
        Paragraph sub = new Paragraph(nombreCompleto(p.getApellido(), p.getNombre()), F_SUBTITULO);
        sub.setSpacingAfter(4);
        doc.add(sub);
        String especialidad = prof.getEspecialidad() != null ? " — " + prof.getEspecialidad().getNombre() : "";
        doc.add(new Paragraph("Profesional: " + nombreProfesional(prof) + especialidad, F_CHICO));
        doc.add(new Paragraph("Emitida el " + emitida.format(F_FECHA_HORA) + " · Generada con HolaDoc", F_CHICO));
        separador(doc);
    }

    private void datosPaciente(Document doc, Paciente p) {
        seccion(doc, "Datos del paciente");
        PdfPTable t = tablaDatos();
        fila(t, "Apellido y nombre", nombreCompleto(p.getApellido(), p.getNombre()));
        fila(t, "DNI", p.getDni());
        if (p.getFechaNac() != null) {
            int edad = Period.between(p.getFechaNac(), LocalDate.now(ZONA_AR)).getYears();
            fila(t, "Fecha de nacimiento", p.getFechaNac().format(F_FECHA) + " (" + edad + " años)");
        }
        fila(t, "Teléfono", p.getTelefono());
        fila(t, "Email", p.getEmail());
        fila(t, "Dirección", p.getDireccion());
        fila(t, "Ocupación", p.getOcupacion());
        for (PacienteObraSocial pos : p.getObrasSociales()) {
            List<String> partes = new ArrayList<>();
            partes.add(pos.getObraSocial() != null ? pos.getObraSocial().getNombre() : "Obra social");
            if (tiene(pos.getPlan()))        partes.add("Plan " + pos.getPlan());
            if (tiene(pos.getNroAfiliado())) partes.add("Nº afiliado " + pos.getNroAfiliado());
            if (tiene(pos.getTitular()))     partes.add("Titular: " + pos.getTitular());
            fila(t, "Obra social", String.join(" · ", partes));
        }
        doc.add(t);
    }

    private void antecedentes(Document doc, Paciente p) {
        seccion(doc, "Antecedentes clínicos");
        PdfPTable t = tablaDatos();
        fila(t, "Grupo sanguíneo", p.getGrupoSanguineo());
        fila(t, "Peso", p.getPeso() != null ? String.format("%.1f kg", p.getPeso()).replace('.', ',') : null);
        fila(t, "Altura", p.getAltura() != null ? p.getAltura() + " cm" : null);
        fila(t, "Alergias", p.getAlergias());
        fila(t, "Medicaciones", p.getMedicaciones());
        fila(t, "Antecedentes personales", p.getAntecedentes());
        fila(t, "Antecedentes familiares", p.getAntecedentesFamiliares());
        if (t.getRows().isEmpty()) doc.add(new Paragraph("Sin antecedentes registrados.", F_CHICO));
        else doc.add(t);
    }

    private void consultas(Document doc, PdfWriter writer, Paciente p, Profesional prof) {
        Sort orden = Sort.by(Sort.Direction.ASC, "fecha").and(Sort.by(Sort.Direction.ASC, "dateCreated"));
        List<Consulta> consultas = consultaRepository.findByPacienteIdAndProfesionalId(p.getId(), prof.getId(), orden);
        long anuladas = consultas.stream().filter(Consulta::isAnulada).count();
        seccion(doc, "Consultas (" + consultas.size() + (anuladas > 0 ? ", " + anuladas + " anuladas" : "") + ")");
        if (consultas.isEmpty()) {
            doc.add(new Paragraph("Sin consultas registradas.", F_CHICO));
            return;
        }
        for (Consulta c : consultas) {
            consulta(doc, writer, c, prof);
        }
    }

    private void consulta(Document doc, PdfWriter writer, Consulta c, Profesional prof) {
        // Que el título no quede solo al pie de una página, separado de su contenido.
        asegurarEspacio(doc, writer, 110);
        Paragraph titulo = new Paragraph();
        titulo.setSpacingBefore(10);
        titulo.add(new Chunk((c.getFecha() != null ? c.getFecha().format(F_FECHA) : "Sin fecha") + "  ", F_NEGRITA));
        titulo.add(new Chunk(tiene(c.getMotivo()) ? c.getMotivo() : "(sin motivo)", F_NEGRITA));
        if (c.isAnulada()) titulo.add(new Chunk("   ANULADA", F_ROJO));
        titulo.setKeepTogether(true);
        doc.add(titulo);

        List<String> meta = new ArrayList<>();
        if (c.getConsultorio() != null) meta.add(c.getConsultorio().getNombre());
        if (c.getTipoPago() == TipoPago.OBRA_SOCIAL && c.getObraSocial() != null) meta.add("Obra social: " + c.getObraSocial().getNombre());
        if (c.getDateCreated() != null) meta.add("Registrada el " + delServidor(c.getDateCreated()).format(F_FECHA_HORA));
        doc.add(new Paragraph(String.join(" · ", meta), F_CHICO));

        if (tiene(c.getDescripcion())) {
            Paragraph desc = new Paragraph(c.getDescripcion(), F_NORMAL);
            desc.setSpacingBefore(4);
            doc.add(desc);
        }

        if (c.isAnulada()) {
            Paragraph an = new Paragraph("Consulta anulada el " + c.getAnuladaEn().format(F_FECHA_HORA)
                    + ". Motivo: " + c.getMotivoAnulacion(), F_ROJO);
            an.setSpacingBefore(4);
            doc.add(an);
        }

        // Adjuntos vigentes: las imágenes se embeben; lo que no es imagen (PDF, HEIC) se lista.
        for (ConsultaArchivo a : consultaArchivoRepository.findByConsultaIdAndQuitadoEnIsNullOrderByIdAsc(c.getId())) {
            byte[] img = a.getTipo() != null && a.getTipo().startsWith("image/") ? ImagenesPdf.preparar(a.getData()) : null;
            if (img != null) {
                doc.add(new Paragraph("Adjunto: " + a.getNombre(), F_CHICO));
                imagen(doc, img, 300, 260);
            } else {
                doc.add(new Paragraph("Adjunto: " + a.getNombre() + " (" + a.getTipo() + ") — disponible en HolaDoc, no se incluye en el PDF.", F_CHICO));
            }
        }

        if (c.getFirmaPng() != null) {
            String cuando = c.getFirmaFecha() != null ? " el " + delServidor(c.getFirmaFecha()).format(F_FECHA_HORA) : "";
            doc.add(new Paragraph("Firma del paciente" + cuando + ":", F_CHICO));
            byte[] firma = ImagenesPdf.preparar(c.getFirmaPng());
            if (firma != null) imagen(doc, firma, 160, 70);

            // Notas aclaratorias: lo firmado no se edita; las correcciones van como notas fechadas.
            for (ConsultaNota n : consultaNotaRepository.findByConsultaIdOrdenadas(c.getId())) {
                Paragraph nota = new Paragraph();
                nota.add(new Chunk("Nota aclaratoria del " + n.getCreadaEn().format(F_FECHA_HORA) + ": ", F_CHICO_NEG));
                nota.add(new Chunk(n.getTexto(), F_CHICO));
                nota.setSpacingBefore(3);
                doc.add(nota);
            }
        }

        historialCambios(doc, consultaService.historial(c.getId(), prof));
        separador(doc);
    }

    private void historialCambios(Document doc, ConsultaHistorialResponse h) {
        if (h.ediciones().isEmpty() && h.archivosQuitados().isEmpty()) return;
        Paragraph tit = new Paragraph("Historial de cambios", F_CHICO_NEG);
        tit.setSpacingBefore(6);
        doc.add(tit);
        // Del más antiguo al más reciente, como el resto del documento.
        List<ConsultaHistorialResponse.Edicion> ediciones = new ArrayList<>(h.ediciones());
        ediciones.sort(Comparator.comparing(ConsultaHistorialResponse.Edicion::fecha));
        for (ConsultaHistorialResponse.Edicion ed : ediciones) {
            doc.add(new Paragraph("Editada el " + ed.fecha().format(F_FECHA_HORA)
                    + (ed.autor() != null ? " por " + ed.autor() : ""), F_CHICO));
            for (ConsultaHistorialResponse.Campo campo : ed.campos()) {
                Paragraph linea = new Paragraph();
                linea.setIndentationLeft(12);
                linea.add(new Chunk(CAMPO_LABEL.getOrDefault(campo.campo(), campo.campo()) + ": ", F_CHICO_NEG));
                linea.add(new Chunk(valorCampo(campo.campo(), campo.antes()), F_TACHADO));
                linea.add(new Chunk("  »  " + valorCampo(campo.campo(), campo.despues()), F_CHICO));
                doc.add(linea);
            }
        }
        for (ArchivoQuitadoInfo q : h.archivosQuitados()) {
            doc.add(new Paragraph("Adjunto quitado el " + q.quitadoEn().format(F_FECHA_HORA) + ": " + q.nombre(), F_CHICO));
        }
    }

    private void odontogramas(Document doc, Paciente p) {
        List<Odontograma> lista = new ArrayList<>(odontogramaRepository.findByPacienteIdOrderByDateCreatedDesc(p.getId()));
        lista.removeIf(o -> o.getSuperficies() == null || o.getSuperficies().values().stream().allMatch("sano"::equals));
        if (lista.isEmpty()) return;
        lista.sort(Comparator.comparing(Odontograma::getDateCreated));
        seccion(doc, "Odontograma");
        for (Odontograma o : lista) {
            Paragraph tit = new Paragraph("Registrado el " + delServidor(o.getDateCreated()).format(F_FECHA)
                    + (o.getLastUpdated() != null && !o.getLastUpdated().equals(o.getDateCreated())
                        ? " · última modificación " + delServidor(o.getLastUpdated()).format(F_FECHA) : ""), F_CHICO);
            tit.setSpacingAfter(4);
            doc.add(tit);
            // Clave "pieza_cara" (ej. "17_o") → agrupado por pieza, ordenado por número.
            Map<Integer, List<String>> porPieza = new TreeMap<>();
            o.getSuperficies().forEach((clave, cond) -> {
                if ("sano".equals(cond)) return;
                String[] partes = clave.split("_");
                int pieza;
                try { pieza = Integer.parseInt(partes[0]); } catch (NumberFormatException e) { return; }
                String cara = partes.length > 1 ? CARA_LABEL.getOrDefault(partes[1], partes[1]) : "";
                porPieza.computeIfAbsent(pieza, k -> new ArrayList<>())
                        .add(cara + ": " + CONDICION_LABEL.getOrDefault(cond, cond));
            });
            PdfPTable t = tablaDatos();
            porPieza.forEach((pieza, items) -> fila(t, "Pieza " + pieza, String.join(" · ", items)));
            doc.add(t);
        }
    }

    private void estudios(Document doc, PdfWriter writer, Paciente p, Profesional prof) {
        List<Estudio> lista = new ArrayList<>(estudioRepository.findByProfesionalIdAndPacienteIdOrderByLastUpdatedDesc(prof.getId(), p.getId()));
        if (lista.isEmpty()) return;
        lista.sort(Comparator.comparing(Estudio::getDateCreated));
        seccion(doc, "Estudios (" + lista.size() + ")");
        for (Estudio e : lista) {
            byte[] img = ImagenesPdf.prepararEstudio(e.getImagen(), e.getTrazos());
            // Título + imagen juntos: si la imagen no entra en lo que queda de la página, se pasa todo.
            asegurarEspacio(doc, writer, 40 + (img != null ? altoEscalado(img, 511, 560) : 20));
            Paragraph tit = new Paragraph();
            tit.setSpacingBefore(8);
            tit.add(new Chunk(delServidor(e.getDateCreated()).format(F_FECHA) + "  ", F_NEGRITA));
            tit.add(new Chunk(tiene(e.getNombre()) ? e.getNombre() : "Estudio", F_NEGRITA));
            doc.add(tit);
            if (tiene(e.getDescripcion())) doc.add(new Paragraph(e.getDescripcion(), F_NORMAL));
            if (img != null) imagen(doc, img, 511, 560);
            else doc.add(new Paragraph("Imagen no disponible en el PDF (" + e.getImagenTipo() + ").", F_CHICO));
            if (e.getTrazos() != null && !e.getTrazos().isEmpty()) {
                doc.add(new Paragraph("Incluye " + e.getTrazos().size() + " trazos/mediciones realizados en HolaDoc.", F_CHICO));
            }
        }
    }

    // ── Helpers de maquetación ─────────────────────────────────────────────

    private static void seccion(Document doc, String titulo) {
        Paragraph p = new Paragraph(titulo, F_SECCION);
        p.setSpacingBefore(16);
        p.setSpacingAfter(6);
        doc.add(p);
    }

    /** Salta de página si queda menos de `alto` puntos libres. */
    private static void asegurarEspacio(Document doc, PdfWriter writer, float alto) {
        if (writer.getVerticalPosition(true) - doc.bottom() < alto) doc.newPage();
    }

    private static float altoEscalado(byte[] jpeg, float anchoMax, float altoMax) {
        try {
            Image img = Image.getInstance(jpeg);
            img.scaleToFit(anchoMax, altoMax);
            return img.getScaledHeight() + 8;
        } catch (Exception e) {
            return 0;
        }
    }

    private static void separador(Document doc) {
        PdfPTable linea = new PdfPTable(1);
        linea.setWidthPercentage(100);
        linea.setSpacingBefore(8);
        PdfPCell celda = new PdfPCell();
        celda.setBorder(Rectangle.BOTTOM);
        celda.setBorderColor(GRIS_CLARO);
        celda.setFixedHeight(2);
        linea.addCell(celda);
        doc.add(linea);
    }

    private static PdfPTable tablaDatos() {
        PdfPTable t = new PdfPTable(new float[]{1.3f, 3.7f});
        t.setWidthPercentage(100);
        return t;
    }

    private static void fila(PdfPTable t, String label, String valor) {
        if (!tiene(valor)) return;
        PdfPCell l = new PdfPCell(new Phrase(label, F_CHICO_NEG));
        PdfPCell v = new PdfPCell(new Phrase(valor, F_NORMAL));
        for (PdfPCell c : List.of(l, v)) {
            c.setBorder(Rectangle.BOTTOM);
            c.setBorderColor(GRIS_CLARO);
            c.setPaddingTop(4);
            c.setPaddingBottom(5);
        }
        t.addCell(l);
        t.addCell(v);
    }

    private static void imagen(Document doc, byte[] jpeg, float anchoMax, float altoMax) {
        try {
            Image img = Image.getInstance(jpeg);
            img.scaleToFit(anchoMax, altoMax);
            img.setSpacingBefore(4);
            img.setSpacingAfter(4);
            doc.add(img);
        } catch (Exception e) {
            doc.add(new Paragraph("(No se pudo incluir la imagen)", F_CHICO));
        }
    }

    // ── Helpers de datos ───────────────────────────────────────────────────

    /**
     * date_created / last_updated / firma_fecha se guardan con el reloj del server (UTC en prod,
     * hora local en desarrollo): se pasan a hora argentina. Los timestamps de la historia clínica
     * inalterable (anulación, ediciones) ya se guardan en hora AR y no pasan por acá.
     */
    private static LocalDateTime delServidor(LocalDateTime ldt) {
        return ldt.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZONA_AR).toLocalDateTime();
    }

    private static String valorCampo(String campo, String v) {
        if (!tiene(v)) return "(vacío)";
        if ("fecha".equals(campo)) {
            try { return LocalDate.parse(v).format(F_FECHA); } catch (Exception e) { return v; }
        }
        if ("tipoPago".equals(campo)) {
            try { return TipoPago.valueOf(v) == TipoPago.OBRA_SOCIAL ? "Obra social" : "Particular"; } catch (Exception e) { return v; }
        }
        if ("monto".equals(campo)) return "$" + v;
        return v;
    }

    private static boolean tiene(String s) {
        return s != null && !s.isBlank();
    }

    private static String nombreCompleto(String apellido, String nombre) {
        String a = apellido != null ? apellido.trim() : "", n = nombre != null ? nombre.trim() : "";
        return a.isEmpty() ? n : n.isEmpty() ? a : a + ", " + n;
    }

    private static String nombreProfesional(Profesional p) {
        String n = ((p.getNombre() != null ? p.getNombre() : "") + " " + (p.getApellido() != null ? p.getApellido() : "")).trim();
        return n.isEmpty() ? p.getEmail() : n;
    }

    /** Texto apto para nombre de archivo: sin tildes ni caracteres raros. */
    private static String slug(String s) {
        String sinTildes = java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        String r = sinTildes.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return r.isEmpty() ? "paciente" : r;
    }

    /** Pie de página en todas las hojas: identificación del documento + número de página. */
    private static final class PiePagina extends PdfPageEventHelper {
        private final String texto;

        PiePagina(String texto) { this.texto = texto; }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte cb = writer.getDirectContent();
            float y = document.bottom() - 24;
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(texto, F_CHICO), document.left(), y, 0);
            ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT, new Phrase("Página " + writer.getPageNumber(), F_CHICO),
                    document.right(), y, 0);
        }
    }
}
