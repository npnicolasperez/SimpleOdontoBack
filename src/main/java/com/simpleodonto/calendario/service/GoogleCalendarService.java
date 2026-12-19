package com.simpleodonto.calendario.service;

import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeTokenRequest;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.googleapis.auth.oauth2.GoogleCredential;
import com.google.api.services.calendar.Calendar;
import com.google.api.services.calendar.CalendarScopes;
import com.google.api.services.calendar.model.*;
import com.simpleodonto.calendario.domain.EventoBorradoPendiente;
import com.simpleodonto.calendario.repository.EventoBorradoPendienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import com.simpleodonto.turno.domain.EstadoTurno;
import com.simpleodonto.turno.domain.Turno;
import com.simpleodonto.turno.repository.TurnoRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
@Slf4j
public class GoogleCalendarService {

    @Value("${google.client-id}")
    private String clientId;

    @Value("${google.client-secret}")
    private String clientSecret;

    @Value("${app.base-url}")
    private String baseUrl;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    @jakarta.annotation.PostConstruct
    private void trimUrls() {
        baseUrl    = baseUrl.trim();
        frontendUrl = frontendUrl.trim();
    }

    private static final String REDIRECT_URI_PATH = "/api/calendar/callback";
    private static final String APPLICATION_NAME  = "HelloDoc";
    private static final long   STATE_TTL_MS      = 10L * 60 * 1000;
    // Los LocalDateTime en la DB representan hora local del profesional (Argentina).
    // No usamos ZoneId.systemDefault() porque el contenedor de Railway corre en UTC.
    private static final ZoneId ZONA_PROFESIONAL  = ZoneId.of("America/Argentina/Buenos_Aires");

    private final ProfesionalRepository profesionalRepository;
    private final TurnoRepository       turnoRepository;
    private final EventoBorradoPendienteRepository borradoPendienteRepository;

    // state OAuth → { profesionalId, creadoMs } — solo vive en memoria hasta que se consume
    private final ConcurrentHashMap<String, StateEntry> oauthStates = new ConcurrentHashMap<>();
    private record StateEntry(Long profesionalId, long creadoMs) {}

    // ── OAuth ──────────────────────────────────────────────────────────────

    public String getAuthorizationUrl(Profesional profesional) throws Exception {
        purgarStatesExpirados();
        String state = UUID.randomUUID().toString();
        oauthStates.put(state, new StateEntry(profesional.getId(), System.currentTimeMillis()));

        GoogleAuthorizationCodeFlow flow = buildFlow();
        return flow.newAuthorizationUrl()
                .setRedirectUri(baseUrl + REDIRECT_URI_PATH)
                .setState(state)
                .set("login_hint", profesional.getEmail())
                .build();
    }

    /** Guarda la conexión y devuelve el id del profesional. */
    @Transactional
    public Long handleCallback(String code, String state) throws Exception {
        StateEntry entry = oauthStates.remove(state);   // single-use
        if (entry == null || System.currentTimeMillis() - entry.creadoMs() > STATE_TTL_MS) {
            throw new IllegalArgumentException("State OAuth inválido o expirado");
        }
        Long profesionalId = entry.profesionalId();

        GoogleTokenResponse tokenResponse = new GoogleAuthorizationCodeTokenRequest(
                new NetHttpTransport(),
                GsonFactory.getDefaultInstance(),
                "https://oauth2.googleapis.com/token",
                clientId, clientSecret, code,
                baseUrl + REDIRECT_URI_PATH
        ).execute();

        Profesional profesional = profesionalRepository.findById(profesionalId)
                .orElseThrow(() -> new EntityNotFoundException("Profesional no encontrado"));

        profesional.setGoogleCalendarRefreshToken(tokenResponse.getRefreshToken());
        profesionalRepository.save(profesional);

        try {
            registrarWebhook(profesional, tokenResponse.getRefreshToken());
        } catch (Exception e) {
            log.warn("No se pudo registrar webhook de Google Calendar (normal en entorno local): {}", e.getMessage());
        }

        return profesionalId;
    }

    public String getFrontendUrl() { return frontendUrl; }

    public boolean estaConectado(Profesional profesional) {
        return profesional.getGoogleCalendarRefreshToken() != null
                && !profesional.getGoogleCalendarRefreshToken().isBlank();
    }

    /**
     * Valida activamente el token contra Google con una llamada barata. Si Google rechaza el token
     * (revocado / expirado), desconecta automáticamente y devuelve false. Es lo que el front llama
     * desde /calendar/status — así el banner "Google Calendar no conectado" aparece al entrar a
     * Turnos en vez de aparecer recién al fallar la creación del primer turno.
     */
    public boolean estaConectadoYValido(Profesional profesional) {
        if (!estaConectado(profesional)) return false;
        try {
            Calendar service = buildCalendarClient(profesional.getGoogleCalendarRefreshToken());
            service.calendars().get("primary").execute();
            return true;
        } catch (com.google.api.client.googleapis.json.GoogleJsonResponseException e) {
            // Error de la API de Google (token inválido, revocado, etc.) → manejar y desconectar si corresponde
            manejarExcepcionToken(e, profesional);
            return estaConectado(profesional);
        } catch (Exception e) {
            // Error de red (timeout, DNS, etc.) → no desconectar, pero reportar como no válido
            log.warn("No se pudo verificar Google Calendar para profesional {} (error de red): {}", profesional.getId(), e.getMessage());
            return false;
        }
    }

    // ── Eventos ────────────────────────────────────────────────────────────

    // Estos tres métodos nunca fallan hacia el turno: si Google no responde o el calendario está
    // desconectado, el cambio queda pendiente y lo envía sincronizarPendientes().

    /** Crea el evento y completa turno.googleEventId. El caller persiste el turno. */
    public void crearEvento(Profesional profesional, Turno turno) {
        enviarOMarcarPendiente(profesional, turno);
    }

    /** Actualiza el evento (o lo crea si nunca llegó a Google). El caller persiste el turno. */
    public void actualizarEvento(Profesional profesional, Turno turno) {
        if (turno.getGoogleEventId() == null && !correspondeCrear(turno)) return;
        enviarOMarcarPendiente(profesional, turno);
    }

    public void eliminarEvento(Profesional profesional, String googleEventId) {
        if (googleEventId == null) return;
        if (estaConectado(profesional)) {
            try {
                borrarEnGoogle(buildCalendarClient(profesional.getGoogleCalendarRefreshToken()), googleEventId);
                return;
            } catch (Exception e) {
                manejarExcepcionToken(e, profesional);
            }
        }
        borradoPendienteRepository.save(EventoBorradoPendiente.builder()
                .profesionalId(profesional.getId()).googleEventId(googleEventId).build());
    }

    private void enviarOMarcarPendiente(Profesional profesional, Turno turno) {
        if (estaConectado(profesional)) {
            try {
                Calendar service = buildCalendarClient(profesional.getGoogleCalendarRefreshToken());
                turno.setGoogleEventId(enviarAGoogle(service, turno));
                turno.setSyncPendiente(false);
                return;
            } catch (Exception e) {
                manejarExcepcionToken(e, profesional);
            }
        }
        // Sin googleEventId ya se sabe que falta crearlo: la marca solo hace falta para cambios.
        turno.setSyncPendiente(turno.getGoogleEventId() != null);
    }

    /**
     * Actualiza el evento del turno; si no existe (o nunca existió) lo crea. Devuelve el id del evento,
     * o null si el evento ya no está y no hay que recrearlo (turno cancelado o pasado).
     */
    private String enviarAGoogle(Calendar service, Turno turno) throws IOException {
        if (turno.getGoogleEventId() != null) {
            if (existeEnGoogle(service, turno.getGoogleEventId())) {
                service.events().update("primary", turno.getGoogleEventId(), buildEvent(turno)).execute();
                return turno.getGoogleEventId();
            }
            if (!correspondeCrear(turno)) return null;
        }
        return service.events().insert("primary", buildEvent(turno)).execute().getId();
    }

    private static void borrarEnGoogle(Calendar service, String eventId) throws IOException {
        try {
            service.events().delete("primary", eventId).execute();
        } catch (GoogleJsonResponseException e) {
            if (!esInexistente(e)) throw e;   // ya no estaba: es lo que queríamos
        }
    }

    /** Google sigue devolviendo los eventos borrados por un tiempo, con status "cancelled". */
    private static boolean existeEnGoogle(Calendar service, String eventId) throws IOException {
        try {
            return !"cancelled".equals(service.events().get("primary", eventId).execute().getStatus());
        } catch (GoogleJsonResponseException e) {
            if (esInexistente(e)) return false;
            throw e;
        }
    }

    private static boolean esInexistente(GoogleJsonResponseException e) {
        return e.getStatusCode() == 404 || e.getStatusCode() == 410;
    }

    private static LocalDateTime inicioDeHoy() {
        return LocalDate.now(ZONA_PROFESIONAL).atStartOfDay();
    }

    private static boolean correspondeCrear(Turno turno) {
        return turno.getEstado() != EstadoTurno.CANCELADO && !turno.getFechaHora().isBefore(inicioDeHoy());
    }

    // ── Puesta al día ──────────────────────────────────────────────────────

    public record ResultadoSync(int enviados, int fallidos) {}

    /**
     * Envía a Google lo que quedó sin sincronizar: turnos de hoy en adelante que nunca se enviaron,
     * cambios y borrados hechos con el calendario desconectado. Si un turno cambió en los dos lados,
     * gana HolaDoc. Lo que falla queda pendiente para el próximo intento.
     *
     * @param reconciliar al reconectar: además recrea los turnos futuros cuyo evento ya no está en
     *                    Google y trae las fechas que se movieron desde Google.
     */
    public ResultadoSync sincronizarPendientes(Long profesionalId, boolean reconciliar) throws Exception {
        Profesional profesional = profesionalRepository.findById(profesionalId)
                .orElseThrow(() -> new EntityNotFoundException("Profesional no encontrado"));
        if (!estaConectado(profesional)) return new ResultadoSync(0, 0);
        Calendar service = buildCalendarClient(profesional.getGoogleCalendarRefreshToken());
        int enviados = 0, fallidos = 0;

        for (EventoBorradoPendiente borrado : borradoPendienteRepository.findByProfesionalId(profesionalId)) {
            try {
                borrarEnGoogle(service, borrado.getGoogleEventId());
                borradoPendienteRepository.delete(borrado);
                enviados++;
            } catch (IOException e) {
                fallidos++;
                log.warn("[CalSync] No se pudo borrar un evento pendiente del profesional {}: {}", profesionalId, e.getMessage());
            }
        }

        LocalDateTime desde = inicioDeHoy();
        Set<String> enGoogle = reconciliar ? idsEnGoogle(service, desde) : Set.of();
        for (Turno turno : turnoRepository.findParaSincronizar(profesionalId, desde)) {
            try {
                String eventId = turno.getGoogleEventId();
                boolean enviar = turno.isSyncPendiente()
                        || (eventId == null && correspondeCrear(turno))
                        || (eventId != null && reconciliar && correspondeCrear(turno)
                            && !enGoogle.contains(eventId) && !existeEnGoogle(service, eventId));
                if (!enviar) continue;
                turnoRepository.marcarSincronizado(turno.getId(), enviarAGoogle(service, turno));
                enviados++;
            } catch (IOException e) {
                fallidos++;
                log.warn("[CalSync] No se pudo enviar el turno {}: {}", turno.getId(), e.getMessage());
            }
        }

        if (reconciliar) {
            sincronizarCambios(profesionalRepository.findById(profesionalId).orElseThrow());
        }
        log.info("[CalSync] Puesta al día del profesional {}: {} enviados, {} fallidos", profesionalId, enviados, fallidos);
        return new ResultadoSync(enviados, fallidos);
    }

    private static Set<String> idsEnGoogle(Calendar service, LocalDateTime desde) throws IOException {
        Set<String> ids = new HashSet<>();
        String pagina = null;
        do {
            Events eventos = service.events().list("primary").setSingleEvents(true).setMaxResults(2500)
                    .setTimeMin(new com.google.api.client.util.DateTime(desde.atZone(ZONA_PROFESIONAL).toInstant().toEpochMilli()))
                    .setPageToken(pagina).execute();
            eventos.getItems().forEach(e -> ids.add(e.getId()));
            pagina = eventos.getNextPageToken();
        } while (pagina != null);
        return ids;
    }

    /** Reintento diario de lo que haya fallado con el calendario conectado. */
    @Scheduled(cron = "0 30 5 * * *")
    public void reintentarPendientes() {
        profesionalRepository.findAll().stream().filter(this::estaConectado).forEach(p -> {
            try {
                sincronizarPendientes(p.getId(), false);
            } catch (Exception e) {
                manejarExcepcionToken(e, p);
            }
        });
    }

    @Transactional
    public void desconectar(Profesional profesional) {
        profesional.setGoogleCalendarRefreshToken(null);
        profesional.setGoogleCalendarChannelId(null);
        profesional.setGoogleCalendarResourceId(null);
        profesional.setGoogleCalendarChannelToken(null);
        profesional.setGoogleCalendarSyncToken(null);
        profesional.setGoogleCalendarWebhookExpiry(null);
        profesionalRepository.save(profesional);
    }

    private void manejarExcepcionToken(Exception e, Profesional profesional) {
        String msg = e.getMessage() != null ? e.getMessage() : "";
        if (msg.contains("invalid_grant") || msg.contains("Token has been expired or revoked")) {
            log.warn("Token de Google Calendar expirado o revocado para profesional {}. Se desconecta automáticamente.", profesional.getId());
            desconectar(profesional);
        } else {
            log.warn("Error con Google Calendar para profesional {}: {}", profesional.getId(), msg);
        }
    }

    // ── Webhook ────────────────────────────────────────────────────────────

    /**
     * El endpoint es público: solo se procesa si el aviso trae el token que generamos al registrar el
     * canal (ver registrarWebhook). Un canal sin token guardado se rechaza.
     */
    @Transactional
    public void procesarWebhook(String channelId, String channelToken, String resourceState) {
        log.info("[CalSync] Webhook recibido. channelId={}, resourceState={}", channelId, resourceState);
        if ("sync".equals(resourceState)) {
            log.info("[CalSync] Es webhook 'sync' inicial — se ignora.");
            return;
        }

        var optProf = profesionalRepository.findByGoogleCalendarChannelId(channelId);
        if (optProf.isEmpty()) {
            log.warn("[CalSync] No se encontró profesional con channelId={}", channelId);
            return;
        }
        Profesional profesional = optProf.get();
        if (!tokenCoincide(profesional.getGoogleCalendarChannelToken(), channelToken)) {
            log.warn("[CalSync] Token de canal inválido para profesional {} — se ignora el aviso.", profesional.getId());
            return;
        }
        log.info("[CalSync] Profesional encontrado: id={}, email={}", profesional.getId(), profesional.getEmail());
        try {
            sincronizarCambios(profesional);
        } catch (Exception e) {
            log.error("[CalSync] Error procesando webhook para profesional {}: {}", profesional.getId(), e.getMessage(), e);
        }
    }

    @Transactional
    protected void sincronizarCambios(Profesional profesional) throws Exception {
        Calendar service = buildCalendarClient(profesional.getGoogleCalendarRefreshToken());

        String syncTokenInicial = profesional.getGoogleCalendarSyncToken();
        String pageToken = null;
        String nextSyncToken = null;
        int actualizados = 0, eliminados = 0, sinMatch = 0, totalItems = 0, paginas = 0;
        boolean syncTokenExpirado = false;

        do {
            Calendar.Events.List request = service.events().list("primary").setSingleEvents(true);

            if (pageToken != null) {
                request.setPageToken(pageToken);
            } else if (!syncTokenExpirado && syncTokenInicial != null) {
                request.setSyncToken(syncTokenInicial);
                if (paginas == 0) log.info("[CalSync] Usando syncToken existente para incremental sync.");
            } else {
                request.setTimeMin(new com.google.api.client.util.DateTime(System.currentTimeMillis()));
                if (paginas == 0) log.info("[CalSync] Sin syncToken válido; usando timeMin=now (full sync de futuros).");
            }

            Events events;
            try {
                events = request.execute();
            } catch (com.google.api.client.googleapis.json.GoogleJsonResponseException e) {
                if (e.getStatusCode() == 410) {
                    // syncToken expirado: limpiar y reintentar desde cero con timeMin=now
                    log.warn("[CalSync] syncToken expirado (410). Reiniciando sync con timeMin=now.");
                    syncTokenExpirado = true;
                    pageToken = null;
                    paginas = 0;
                    continue;
                }
                throw e;
            }

            paginas++;
            totalItems += events.getItems().size();
            for (Event event : events.getItems()) {
                var optTurno = turnoRepository.findByGoogleEventId(event.getId());
                if (optTurno.isEmpty()) {
                    sinMatch++;
                    continue;
                }
                Turno turno = optTurno.get();
                if (turno.isSyncPendiente()) continue;   // hay un cambio de HolaDoc sin enviar: ese gana
                if ("cancelled".equals(event.getStatus())) {
                    turnoRepository.delete(turno);
                    eliminados++;
                    log.info("[CalSync] Turno id={} eliminado (event cancelado en Google).", turno.getId());
                } else if (event.getStart() != null && event.getStart().getDateTime() != null) {
                    LocalDateTime nuevaFecha = LocalDateTime.ofInstant(
                            new Date(event.getStart().getDateTime().getValue()).toInstant(),
                            ZONA_PROFESIONAL);
                    LocalDateTime fechaAnterior = turno.getFechaHora();
                    if (!nuevaFecha.equals(fechaAnterior)) {
                        turno.setFechaHora(nuevaFecha);
                        turnoRepository.save(turno);
                        actualizados++;
                        log.info("[CalSync] Turno id={} actualizado: {} → {}", turno.getId(), fechaAnterior, nuevaFecha);
                    }
                }
            }

            pageToken = events.getNextPageToken();
            // El syncToken sólo viene en la ÚLTIMA página
            if (pageToken == null) {
                nextSyncToken = events.getNextSyncToken();
            }
        } while (pageToken != null);

        log.info("[CalSync] Sync completo. páginas={}, items={}, actualizados={}, eliminados={}, sinMatch={}",
                paginas, totalItems, actualizados, eliminados, sinMatch);

        if (nextSyncToken != null) {
            profesional.setGoogleCalendarSyncToken(nextSyncToken);
            profesionalRepository.save(profesional);
            log.info("[CalSync] syncToken guardado para próximo incremental sync.");
        } else {
            log.warn("[CalSync] No se obtuvo nextSyncToken — próxima sync será full nuevamente.");
        }
    }

    @Scheduled(cron = "0 0 5 * * *")
    public void renovarWebhooksProximos() {
        long limite = System.currentTimeMillis() + (2L * 24 * 60 * 60 * 1000);
        profesionalRepository.findAll().stream()
                .filter(p -> p.getGoogleCalendarRefreshToken() != null
                        && p.getGoogleCalendarWebhookExpiry() != null
                        && p.getGoogleCalendarWebhookExpiry() < limite)
                .forEach(p -> {
                    try {
                        registrarWebhook(p, p.getGoogleCalendarRefreshToken());
                    } catch (Exception e) {
                        log.error("Error renovando webhook para profesional {}: {}", p.getId(), e.getMessage());
                    }
                });
    }

    // ── Internos ───────────────────────────────────────────────────────────

    private void registrarWebhook(Profesional profesional, String refreshToken) throws Exception {
        Calendar service = buildCalendarClient(refreshToken);
        String channelId = UUID.randomUUID().toString();
        String channelToken = generarToken();

        Channel channel = new Channel()
                .setId(channelId)
                .setToken(channelToken)
                .setType("web_hook")
                .setAddress(baseUrl + "/api/calendar/webhook");

        Channel response = service.events().watch("primary", channel).execute();

        profesional.setGoogleCalendarChannelId(response.getId());
        profesional.setGoogleCalendarResourceId(response.getResourceId());
        profesional.setGoogleCalendarChannelToken(channelToken);
        profesional.setGoogleCalendarWebhookExpiry(response.getExpiration());
        profesional.setGoogleCalendarSyncToken(null);
        profesionalRepository.save(profesional);
    }

    private static String generarToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Comparación en tiempo constante. */
    private static boolean tokenCoincide(String esperado, String recibido) {
        return esperado != null && recibido != null && MessageDigest.isEqual(
                esperado.getBytes(StandardCharsets.UTF_8), recibido.getBytes(StandardCharsets.UTF_8));
    }

    private GoogleAuthorizationCodeFlow buildFlow() throws Exception {
        return new GoogleAuthorizationCodeFlow.Builder(
                GoogleNetHttpTransport.newTrustedTransport(),
                GsonFactory.getDefaultInstance(),
                clientId, clientSecret,
                List.of(CalendarScopes.CALENDAR)
        ).setAccessType("offline").setApprovalPrompt("force").build();
    }

    @SuppressWarnings("deprecation")
    Calendar buildCalendarClient(String refreshToken) throws Exception {
        NetHttpTransport transport = GoogleNetHttpTransport.newTrustedTransport();
        GsonFactory jsonFactory = GsonFactory.getDefaultInstance();

        GoogleCredential credential = new GoogleCredential.Builder()
                .setTransport(transport)
                .setJsonFactory(jsonFactory)
                .setClientSecrets(clientId, clientSecret)
                .build()
                .setRefreshToken(refreshToken);
        credential.refreshToken();

        return new Calendar.Builder(transport, jsonFactory, credential)
                .setApplicationName(APPLICATION_NAME)
                .build();
    }

    private void purgarStatesExpirados() {
        long ahora = System.currentTimeMillis();
        oauthStates.entrySet().removeIf(e -> ahora - e.getValue().creadoMs() > STATE_TTL_MS);
    }

    private Event buildEvent(Turno turno) {
        String titulo = turno.getPaciente() != null
                ? turno.getPaciente().getNombre() + " " + turno.getPaciente().getApellido()
                : (turno.getNombrePacienteLibre() != null ? turno.getNombrePacienteLibre() : "Turno");

        // El LocalDateTime del turno representa hora local del profesional (Argentina),
        // así que lo convertimos a UTC usando esa zona específica.
        long startMs = turno.getFechaHora().atZone(ZONA_PROFESIONAL).toInstant().toEpochMilli();
        long endMs   = turno.getFechaHora().plusMinutes(turno.getDuracionMinutos()).atZone(ZONA_PROFESIONAL).toInstant().toEpochMilli();

        return new Event()
                .setSummary(titulo)
                .setDescription(turno.getMotivo())
                .setStart(new EventDateTime().setDateTime(new com.google.api.client.util.DateTime(startMs)))
                .setEnd(  new EventDateTime().setDateTime(new com.google.api.client.util.DateTime(endMs)));
    }
}
