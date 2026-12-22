package com.simpleodonto.consulta.service;

import com.simpleodonto.historiaclinica.acceso.AccionAcceso;
import com.simpleodonto.historiaclinica.acceso.AccesoHistoriaClinicaService;
import com.simpleodonto.consulta.domain.Consulta;
import com.simpleodonto.consulta.domain.ConsultaArchivo;
import com.simpleodonto.consulta.domain.ConsultaCambio;
import com.simpleodonto.consulta.domain.ConsultaNota;
import com.simpleodonto.consulta.dto.ArchivoInfo;
import com.simpleodonto.consulta.dto.ConsultaHistorialResponse;
import com.simpleodonto.consulta.dto.ConsultaRequest;
import com.simpleodonto.consulta.dto.ConsultaResponse;
import com.simpleodonto.consulta.dto.ConsultaUpdateRequest;
import com.simpleodonto.consulta.dto.NotaAclaratoriaInfo;
import com.simpleodonto.consulta.repository.ConsultaArchivoRepository;
import com.simpleodonto.consulta.repository.ConsultaCambioRepository;
import com.simpleodonto.consulta.repository.ConsultaNotaRepository;
import com.simpleodonto.consulta.repository.ConsultaRepository;
import com.simpleodonto.consultorio.domain.Consultorio;
import com.simpleodonto.consultorio.repository.ConsultorioRepository;
import com.simpleodonto.consulta.domain.TipoPago;
import com.simpleodonto.finanzas.domain.Ingreso;
import com.simpleodonto.finanzas.repository.IngresoRepository;
import com.simpleodonto.finanzas.service.IngresoService;
import com.simpleodonto.obrasocial.domain.ObraSocial;
import com.simpleodonto.obrasocial.repository.ObraSocialRepository;
import com.simpleodonto.paciente.domain.Paciente;
import com.simpleodonto.paciente.repository.PacienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.shared.ArchivoValidador;
import com.simpleodonto.shared.ImagenProcesador;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ConsultaService {

    /**
     * Campos de la consulta que registra el historial de cambios, en el orden en que se muestran.
     * Consultorio y obra social se guardan por NOMBRE para que el historial se entienda aunque
     * después se renombren o eliminen. El medio de pago no se registra: vive en el ingreso, no en
     * la consulta (y el ingreso se borra al anular).
     */
    private static final List<String> CAMPOS_HISTORIAL = List.of(
            "fecha", "motivo", "descripcion", "monto", "tipoPago", "consultorio", "obraSocial");

    private final ConsultaRepository        consultaRepository;
    private final ConsultaArchivoRepository consultaArchivoRepository;
    private final ConsultaCambioRepository  consultaCambioRepository;
    private final ConsultaNotaRepository    consultaNotaRepository;
    private final PacienteRepository        pacienteRepository;
    private final ConsultorioRepository     consultorioRepository;
    private final ObraSocialRepository      obraSocialRepository;
    private final IngresoService            ingresoService;
    private final IngresoRepository         ingresoRepository;
    private final ImagenProcesador          imagenProcesador;
    private final AccesoHistoriaClinicaService accesoService;

    /**
     * Hora de Argentina, explícita: el server de prod corre en UTC y estos timestamps se muestran
     * con hora en la historia clínica ("anulada el 17/12, 10:32").
     */
    private static final ZoneId ZONA_AR = ZoneId.of("America/Argentina/Buenos_Aires");

    private static LocalDateTime ahora() {
        return LocalDateTime.now(ZONA_AR);
    }

    /**
     * firma_fecha se guarda con el reloj del server (UTC en prod): se pasa a hora argentina para
     * mostrarla, igual que hace el PDF de la historia clínica.
     */
    public static LocalDateTime horaArgentina(LocalDateTime delServidor) {
        return delServidor == null ? null
                : delServidor.atZone(ZoneId.systemDefault()).withZoneSameInstant(ZONA_AR).toLocalDateTime();
    }

    public ConsultaResponse obtener(Long consultaId, Profesional profesional) {
        Consulta consulta = findOwned(consultaId, profesional);
        return toResponse(consulta, resumenEdiciones(List.of(consulta.getId())));
    }

    public List<ConsultaResponse> listarPorPaciente(Long pacienteId, Profesional profesional) {
        var sort = Sort.by(Sort.Direction.DESC, "fecha").and(Sort.by(Sort.Direction.DESC, "dateCreated"));
        List<Consulta> consultas = consultaRepository.findByPacienteIdAndProfesionalId(pacienteId, profesional.getId(), sort);
        if (consultas.isEmpty()) return List.of();
        Map<Long, ResumenEdiciones> resumen = resumenEdiciones(consultas.stream().map(Consulta::getId).toList());
        return consultas.stream().map(c -> toResponse(c, resumen)).toList();
    }

    @Transactional
    public ConsultaResponse crear(ConsultaRequest req, Profesional profesional) {
        Paciente paciente = pacienteRepository
                .findByIdAndProfesionalId(req.pacienteId(), profesional.getId())
                .orElseThrow(() -> new EntityNotFoundException("Paciente no encontrado"));

        Consultorio consultorio = null;
        if (req.consultorioId() != null) {
            consultorio = consultorioRepository
                    .findByIdAndProfesionalId(req.consultorioId(), profesional.getId())
                    .orElseThrow(() -> new EntityNotFoundException("Consultorio no encontrado"));
        }

        ObraSocial obraSocial = resolverObraSocial(req.tipoPago(), req.obraSocialId(), profesional);

        Consulta consulta = Consulta.builder()
                .paciente(paciente)
                .profesional(profesional)
                .consultorio(consultorio)
                .fecha(req.fecha() != null ? req.fecha() : LocalDate.now())
                .motivo(req.motivo())
                .descripcion(req.descripcion())
                .monto(req.monto())
                .tipoPago(req.tipoPago())
                .obraSocial(obraSocial)
                .build();

        Consulta saved = consultaRepository.save(consulta);
        ingresoService.crearDesdeConsulta(saved, req.medioPagoId(), req.pendienteCobro());
        return toResponse(saved, Map.of());
    }

    /**
     * Edita la consulta y registra en el historial los valores anteriores de los campos que
     * cambiaron (una fila por edición; ninguna si no cambió nada).
     */
    @Transactional
    public ConsultaResponse actualizar(Long consultaId, ConsultaUpdateRequest req, Profesional profesional) {
        Consulta consulta = findOwned(consultaId, profesional);
        if (consulta.isAnulada()) {
            throw new IllegalStateException("No se puede editar una consulta anulada.");
        }
        if (consulta.getFirmaPng() != null) {
            validarSinCambiosEnLoFirmado(consulta, req);
        }

        Consultorio consultorio = null;
        if (req.consultorioId() != null) {
            consultorio = consultorioRepository
                    .findByIdAndProfesionalId(req.consultorioId(), profesional.getId())
                    .orElseThrow(() -> new EntityNotFoundException("Consultorio no encontrado"));
        }

        Map<String, String> antes = snapshot(consulta);

        consulta.setConsultorio(consultorio);
        // En una consulta firmada, lo firmado ni se reescribe (ya validamos que no cambió): así un
        // "" que llega en lugar de null no dispara el trigger que protege lo firmado en la base.
        if (consulta.getFirmaPng() == null) {
            if (req.fecha() != null) consulta.setFecha(req.fecha());
            consulta.setMotivo(req.motivo());
            consulta.setDescripcion(req.descripcion());
            consulta.setMonto(req.monto());
        } else if (consulta.getMonto() == null) {
            consulta.setMonto(req.monto()); // firmada sin monto: se puede completar
        }
        consulta.setTipoPago(req.tipoPago());
        consulta.setObraSocial(resolverObraSocial(req.tipoPago(), req.obraSocialId(), profesional));

        Consulta saved = consultaRepository.save(consulta);
        ingresoService.actualizarDesdeConsulta(saved, req.medioPagoId(), req.pendienteCobro());

        Map<String, String> despues = snapshot(saved);
        Map<String, String> anteriores = new LinkedHashMap<>();
        for (String campo : CAMPOS_HISTORIAL) {
            if (!Objects.equals(antes.get(campo), despues.get(campo))) {
                anteriores.put(campo, antes.get(campo));
            }
        }
        if (!anteriores.isEmpty()) {
            consultaCambioRepository.save(ConsultaCambio.builder()
                    .consulta(saved)
                    .fechaCambio(ahora())
                    .autor(profesional)
                    .valoresAnteriores(anteriores)
                    .build());
        }
        return toResponse(saved, resumenEdiciones(List.of(saved.getId())));
    }

    /**
     * Lo que el paciente vio y firmó (fecha, motivo, descripción y monto) no se puede cambiar.
     * Lo administrativo (consultorio, forma y estado de pago) sí, porque no forma parte de lo firmado.
     * Para corregir o ampliar lo firmado se agrega una nota aclaratoria.
     */
    private void validarSinCambiosEnLoFirmado(Consulta c, ConsultaUpdateRequest req) {
        List<String> cambiados = new ArrayList<>();
        if (req.fecha() != null && !req.fecha().equals(c.getFecha())) cambiados.add("la fecha");
        if (!Objects.equals(textoONull(req.motivo()), textoONull(c.getMotivo()))) cambiados.add("el motivo");
        if (!Objects.equals(textoONull(req.descripcion()), textoONull(c.getDescripcion()))) cambiados.add("la descripción");
        // Si se firmó sin monto (pendiente sin monto, coseguro vacío), se puede cargar después:
        // el paciente firmó "monto a definir" y Finanzas necesita el valor real.
        boolean montoDistinto = c.getMonto() != null
                && (req.monto() == null || req.monto().compareTo(c.getMonto()) != 0);
        if (montoDistinto) cambiados.add("el monto");
        if (!cambiados.isEmpty()) {
            throw new IllegalStateException("La consulta está firmada por el paciente: no se puede cambiar "
                    + String.join(", ", cambiados) + ". Si necesitás corregir algo, agregá una nota aclaratoria.");
        }
    }

    /** Agrega una nota aclaratoria a una consulta firmada. Las notas no se editan ni se borran. */
    @Transactional
    public NotaAclaratoriaInfo agregarNota(Long consultaId, String texto, Profesional profesional) {
        Consulta consulta = findOwned(consultaId, profesional);
        if (consulta.isAnulada()) {
            throw new IllegalStateException("No se pueden agregar notas a una consulta anulada.");
        }
        if (consulta.getFirmaPng() == null) {
            throw new IllegalStateException("Las notas aclaratorias son para consultas firmadas. Esta consulta se puede editar directamente.");
        }
        String limpio = texto == null ? "" : texto.trim();
        if (limpio.isEmpty()) {
            throw new IllegalArgumentException("Escribí la nota aclaratoria.");
        }
        ConsultaNota nota = consultaNotaRepository.save(ConsultaNota.builder()
                .consulta(consulta)
                .texto(limpio)
                .creadaEn(ahora())
                .autor(profesional)
                .build());
        return new NotaAclaratoriaInfo(nota.getId(), nota.getTexto(), nota.getCreadaEn(), nombreAutor(profesional));
    }

    /**
     * Resuelve la obra social de una consulta. Si tipoPago=OBRA_SOCIAL, obraSocialId es obligatorio.
     * Para los demás tipos de pago, retorna null (no se asocia obra social al ingreso).
     */
    private ObraSocial resolverObraSocial(TipoPago tipoPago, Long obraSocialId, Profesional profesional) {
        if (tipoPago != TipoPago.OBRA_SOCIAL) return null;
        if (obraSocialId == null) {
            throw new IllegalArgumentException("Seleccioná una obra social para esta consulta.");
        }
        return obraSocialRepository.findByIdAndProfesionalId(obraSocialId, profesional.getId())
                .orElseThrow(() -> new EntityNotFoundException("Obra social no encontrada"));
    }

    /**
     * Las consultas no se borran (Ley 26.529): se anulan. Queda visible como anulada, no se puede
     * editar más y su ingreso se borra (deja de sumar en finanzas).
     */
    @Transactional
    public ConsultaResponse anular(Long consultaId, String motivo, Profesional profesional) {
        Consulta consulta = findOwned(consultaId, profesional);
        if (consulta.isAnulada()) {
            throw new IllegalStateException("La consulta ya está anulada.");
        }
        ingresoService.eliminarPorAnulacionDeConsulta(consultaId);
        consulta.setAnuladaEn(ahora());
        consulta.setMotivoAnulacion(motivo.trim());
        consulta.setFirmaSolicitadaEn(null);
        Consulta saved = consultaRepository.save(consulta);
        return toResponse(saved, resumenEdiciones(List.of(saved.getId())));
    }

    public ConsultaHistorialResponse historial(Long consultaId, Profesional profesional) {
        Consulta consulta = findOwned(consultaId, profesional);

        // Se reconstruye hacia atrás: el "después" del cambio más reciente es el estado actual; el
        // "antes" de ese cambio pasa a ser el "después" del anterior, y así.
        Map<String, String> estado = snapshot(consulta);
        List<ConsultaHistorialResponse.Edicion> ediciones = new ArrayList<>();
        for (ConsultaCambio cambio : consultaCambioRepository.findByConsultaIdNewestFirst(consultaId)) {
            Map<String, String> anteriores = cambio.getValoresAnteriores();
            List<ConsultaHistorialResponse.Campo> campos = new ArrayList<>();
            for (String campo : CAMPOS_HISTORIAL) {
                if (!anteriores.containsKey(campo)) continue;
                campos.add(new ConsultaHistorialResponse.Campo(campo, anteriores.get(campo), estado.get(campo)));
                estado.put(campo, anteriores.get(campo));
            }
            ediciones.add(new ConsultaHistorialResponse.Edicion(
                    cambio.getId(), cambio.getFechaCambio(), nombreAutor(cambio.getAutor()), campos));
        }
        return new ConsultaHistorialResponse(ediciones, consultaArchivoRepository.findQuitadosInfo(consultaId));
    }

    @Transactional
    public ArchivoInfo agregarArchivo(Long consultaId, MultipartFile archivo, Profesional profesional) {
        Consulta consulta = findOwned(consultaId, profesional);
        if (consulta.isAnulada()) {
            throw new IllegalStateException("No se pueden agregar adjuntos a una consulta anulada.");
        }
        try {
            ArchivoValidador.validar(archivo, ArchivoValidador.TIPOS_ADJUNTO,
                    "Tipo de archivo no permitido. Podés adjuntar imágenes (JPG, PNG, WebP, GIF, HEIC) o PDF.");
            ConsultaArchivo ca = ConsultaArchivo.builder()
                    .consulta(consulta)
                    .nombre(archivo.getOriginalFilename())
                    .tipo(archivo.getContentType())
                    .data(imagenProcesador.procesarSiEsImagen(archivo))
                    .build();
            ConsultaArchivo saved = consultaArchivoRepository.save(ca);
            return new ArchivoInfo(saved.getId(), saved.getNombre(), saved.getTipo());
        } catch (IOException e) {
            throw new RuntimeException("Error al leer el archivo adjunto", e);
        }
    }

    /** Descarga un adjunto, incluidos los quitados (se ven desde el historial de cambios). */
    public ResponseEntity<byte[]> descargarArchivo(Long consultaId, Long archivoId, Profesional profesional,
                                                   AccesoHistoriaClinicaService.Origen origen) {
        Consulta consulta = findOwned(consultaId, profesional);
        ConsultaArchivo ca = consultaArchivoRepository.findByIdAndConsultaId(archivoId, consultaId)
                .orElseThrow(() -> new EntityNotFoundException("Archivo no encontrado"));
        accesoService.registrar(origen, consulta.getPaciente().getId(), AccionAcceso.DESCARGAR_ADJUNTO, ca.getNombre());
        // attachment (no inline) + nombre escapado por ContentDisposition: el nombre lo eligió quien
        // subió el archivo, no puede romper el header ni hacer que el navegador lo renderice.
        String nombre = ca.getNombre() != null ? ca.getNombre() : "archivo";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(ca.getTipo()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(nombre, StandardCharsets.UTF_8).build().toString())
                .body(ca.getData());
    }

    /** Quita un adjunto de la consulta. No lo borra: queda en el historial de cambios. */
    @Transactional
    public void quitarArchivo(Long consultaId, Long archivoId, Profesional profesional) {
        Consulta consulta = findOwned(consultaId, profesional);
        if (consulta.isAnulada()) {
            throw new IllegalStateException("No se pueden quitar adjuntos de una consulta anulada.");
        }
        if (consulta.getFirmaPng() != null) {
            throw new IllegalStateException("La consulta está firmada por el paciente: no se pueden quitar adjuntos. Podés agregar una nota aclaratoria.");
        }
        ConsultaArchivo ca = consultaArchivoRepository.findByIdAndConsultaId(archivoId, consultaId)
                .filter(a -> a.getQuitadoEn() == null)
                .orElseThrow(() -> new EntityNotFoundException("Archivo no encontrado"));
        ca.setQuitadoEn(ahora());
        consultaArchivoRepository.save(ca);
    }

    private Consulta findOwned(Long consultaId, Profesional profesional) {
        return consultaRepository.findByIdAndProfesionalId(consultaId, profesional.getId())
                .orElseThrow(() -> new EntityNotFoundException("Consulta no encontrada"));
    }

    /** Valores actuales de los campos del historial, como texto (null = vacío). */
    private Map<String, String> snapshot(Consulta c) {
        Map<String, String> m = new HashMap<>();
        m.put("fecha",       c.getFecha() != null ? c.getFecha().toString() : null);
        m.put("motivo",      textoONull(c.getMotivo()));
        m.put("descripcion", textoONull(c.getDescripcion()));
        m.put("monto",       c.getMonto() != null ? c.getMonto().stripTrailingZeros().toPlainString() : null);
        m.put("tipoPago",    c.getTipoPago() != null ? c.getTipoPago().name() : null);
        m.put("consultorio", c.getConsultorio() != null ? c.getConsultorio().getNombre() : null);
        m.put("obraSocial",  c.getObraSocial() != null ? c.getObraSocial().getNombre() : null);
        return m;
    }

    private static String textoONull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String nombreAutor(Profesional p) {
        if (p == null) return null;
        String nombre = ((p.getNombre() != null ? p.getNombre() : "") + " "
                + (p.getApellido() != null ? p.getApellido() : "")).trim();
        return nombre.isEmpty() ? p.getEmail() : nombre;
    }

    /** Cantidad de ediciones y fecha de la última, por consulta (incluye adjuntos quitados). */
    private record ResumenEdiciones(long cantidad, LocalDateTime ultima) {
        ResumenEdiciones sumar(long otraCantidad, LocalDateTime otraUltima) {
            LocalDateTime max = ultima == null || (otraUltima != null && otraUltima.isAfter(ultima)) ? otraUltima : ultima;
            return new ResumenEdiciones(cantidad + otraCantidad, max);
        }
    }

    private Map<Long, ResumenEdiciones> resumenEdiciones(List<Long> consultaIds) {
        Map<Long, ResumenEdiciones> res = new HashMap<>();
        List<Object[]> filas = new ArrayList<>(consultaCambioRepository.resumenPorConsulta(consultaIds));
        filas.addAll(consultaArchivoRepository.resumenQuitadosPorConsulta(consultaIds));
        for (Object[] f : filas) {
            res.merge((Long) f[0], new ResumenEdiciones((Long) f[1], (LocalDateTime) f[2]),
                    (a, b) -> a.sumar(b.cantidad(), b.ultima()));
        }
        return res;
    }

    private ConsultaResponse toResponse(Consulta c, Map<Long, ResumenEdiciones> resumenes) {
        List<ArchivoInfo> archivos = consultaArchivoRepository.findVigentesInfo(c.getId());
        ResumenEdiciones resumen = resumenes.getOrDefault(c.getId(), new ResumenEdiciones(0, null));
        Ingreso ingreso = ingresoRepository.findByConsultaId(c.getId()).orElse(null);
        return new ConsultaResponse(
                c.getId(),
                c.getPaciente().getId(),
                c.getPaciente().getApellido(),
                c.getPaciente().getNombre(),
                c.getProfesional().getId(),
                c.getConsultorio() != null ? c.getConsultorio().getId()     : null,
                c.getConsultorio() != null ? c.getConsultorio().getNombre() : null,
                c.getFecha(),
                c.getMotivo(),
                c.getDescripcion(),
                c.getMonto(),
                c.getTipoPago(),
                ingreso != null && ingreso.getMedioPago() != null ? ingreso.getMedioPago().getId()     : null,
                ingreso != null && ingreso.getMedioPago() != null ? ingreso.getMedioPago().getNombre() : null,
                c.getObraSocial() != null ? c.getObraSocial().getId()     : null,
                c.getObraSocial() != null ? c.getObraSocial().getNombre() : null,
                ingreso != null ? ingreso.getEstado() : null,
                ingreso != null && ingreso.getCobroObraSocial() != null ? ingreso.getCobroObraSocial().getId() : null,
                c.getDateCreated(),
                c.getLastUpdated(),
                archivos,
                c.getFirmaPng() != null,
                horaArgentina(c.getFirmaFecha()),
                c.isAnulada(),
                c.getAnuladaEn(),
                c.getMotivoAnulacion(),
                resumen.cantidad(),
                resumen.ultima(),
                c.getFirmaPng() != null ? notas(c.getId()) : List.of()
        );
    }

    private List<NotaAclaratoriaInfo> notas(Long consultaId) {
        return consultaNotaRepository.findByConsultaIdOrdenadas(consultaId).stream()
                .map(n -> new NotaAclaratoriaInfo(n.getId(), n.getTexto(), n.getCreadaEn(), nombreAutor(n.getAutor())))
                .toList();
    }
}
