package com.simpleodonto.calendario.service;

import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.services.calendar.Calendar;
import com.google.api.services.calendar.model.Event;
import com.google.api.services.calendar.model.Events;
import com.simpleodonto.calendario.domain.EventoBorradoPendiente;
import com.simpleodonto.calendario.repository.EventoBorradoPendienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import com.simpleodonto.turno.domain.EstadoTurno;
import com.simpleodonto.turno.domain.Turno;
import com.simpleodonto.turno.repository.TurnoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** Prueba la sincronización contra un Google Calendar en memoria (HTTP simulado). */
class GoogleCalendarPuestaAlDiaTest {

    private static final LocalDateTime MANANA = LocalDateTime.now().plusDays(1).withHour(10).withMinute(0).withSecond(0).withNano(0);

    private final GoogleFalso google = new GoogleFalso();
    private final Map<Long, Turno> turnos = new LinkedHashMap<>();
    private final List<EventoBorradoPendiente> borrados = new ArrayList<>();
    private final Profesional profesional = new Profesional();
    private GoogleCalendarService service;

    @BeforeEach
    void setUp() throws Exception {
        profesional.setGoogleCalendarRefreshToken("refresh");
        ReflectionTestUtils.setField(profesional, "id", 1L);

        var profesionales = mock(ProfesionalRepository.class);
        when(profesionales.findById(1L)).thenReturn(Optional.of(profesional));

        var turnoRepo = mock(TurnoRepository.class);
        when(turnoRepo.findParaSincronizar(anyLong(), any())).thenAnswer(i -> {
            LocalDateTime desde = i.getArgument(1);
            return turnos.values().stream().filter(t -> !t.getFechaHora().isBefore(desde) || t.isSyncPendiente()).toList();
        });
        doAnswer(i -> {
            Turno t = turnos.get(i.<Long>getArgument(0));
            t.setGoogleEventId(i.getArgument(1));
            t.setSyncPendiente(false);
            return null;
        }).when(turnoRepo).marcarSincronizado(anyLong(), any());
        when(turnoRepo.findByGoogleEventId(any())).thenAnswer(i ->
                turnos.values().stream().filter(t -> i.getArgument(0).equals(t.getGoogleEventId())).findFirst());

        var borradoRepo = mock(EventoBorradoPendienteRepository.class);
        when(borradoRepo.findByProfesionalId(1L)).thenAnswer(i -> List.copyOf(borrados));
        when(borradoRepo.save(any())).thenAnswer(i -> { borrados.add(i.getArgument(0)); return i.getArgument(0); });
        doAnswer(i -> borrados.remove(i.<EventoBorradoPendiente>getArgument(0))).when(borradoRepo).delete(any());

        service = spy(new GoogleCalendarService(profesionales, turnoRepo, borradoRepo));
        doReturn(new Calendar.Builder(google, GsonFactory.getDefaultInstance(), null).setApplicationName("test").build())
                .when(service).buildCalendarClient("refresh");
    }

    private Turno turno(long id, LocalDateTime fecha, String eventId) {
        Turno t = Turno.builder().profesional(profesional).nombrePacienteLibre("Paciente " + id)
                .fechaHora(fecha).googleEventId(eventId).build();
        ReflectionTestUtils.setField(t, "id", id);
        turnos.put(id, t);
        return t;
    }

    private void desconectar() { profesional.setGoogleCalendarRefreshToken(null); }
    private void reconectar()  { profesional.setGoogleCalendarRefreshToken("refresh"); }

    @Test
    void creaLosTurnosCargadosSinConexionYNoDuplicaAlRepetir() throws Exception {
        desconectar();
        service.crearEvento(profesional, turno(1, MANANA, null));
        service.crearEvento(profesional, turno(2, MANANA.plusDays(3), null));
        reconectar();

        assertThat(service.sincronizarPendientes(1L, true)).isEqualTo(new GoogleCalendarService.ResultadoSync(2, 0));
        assertThat(google.eventos).hasSize(2);
        assertThat(turnos.values()).allMatch(t -> t.getGoogleEventId() != null);

        assertThat(service.sincronizarPendientes(1L, true).enviados()).isZero();
        assertThat(google.eventos).hasSize(2);
    }

    @Test
    void noMandaTurnosPasadosNiCancelados() throws Exception {
        turno(1, MANANA.minusDays(5), null);
        turno(2, MANANA, null).setEstado(EstadoTurno.CANCELADO);
        assertThat(service.sincronizarPendientes(1L, true).enviados()).isZero();
        assertThat(google.eventos).isEmpty();
    }

    @Test
    void siCambioEnLosDosLadosGanaHolaDoc() throws Exception {
        Turno t = turno(1, MANANA, null);
        service.crearEvento(profesional, t);
        desconectar();
        t.setFechaHora(MANANA.plusHours(2));
        service.actualizarEvento(profesional, t);
        assertThat(t.isSyncPendiente()).isTrue();
        google.mover(t.getGoogleEventId(), MANANA.plusHours(5));
        reconectar();

        assertThat(service.sincronizarPendientes(1L, true).enviados()).isEqualTo(1);
        assertThat(t.getFechaHora()).isEqualTo(MANANA.plusHours(2));
        assertThat(google.inicio(t.getGoogleEventId())).isEqualTo(GoogleFalso.millis(MANANA.plusHours(2)));
        assertThat(t.isSyncPendiente()).isFalse();
    }

    @Test
    void traeLoMovidoDesdeGoogle() throws Exception {
        Turno t = turno(1, MANANA, null);
        service.crearEvento(profesional, t);
        google.mover(t.getGoogleEventId(), MANANA.plusHours(5));
        service.sincronizarPendientes(1L, true);
        assertThat(t.getFechaHora()).isEqualTo(MANANA.plusHours(5));
    }

    @Test
    void borraDeGoogleLoEliminadoSinConexion() throws Exception {
        Turno t = turno(1, MANANA, null);
        service.crearEvento(profesional, t);
        desconectar();
        service.eliminarEvento(profesional, t.getGoogleEventId());
        turnos.clear();
        assertThat(borrados).hasSize(1);
        reconectar();

        assertThat(service.sincronizarPendientes(1L, true).enviados()).isEqualTo(1);
        assertThat(google.eventos).isEmpty();
        assertThat(borrados).isEmpty();
    }

    @Test
    void recreaElTurnoFuturoQueYaNoEstaEnGoogle() throws Exception {
        Turno t = turno(1, MANANA, "evento-que-no-existe");
        assertThat(service.sincronizarPendientes(1L, true).enviados()).isEqualTo(1);
        assertThat(google.eventos).containsOnlyKeys(t.getGoogleEventId());
    }

    @Test
    void siUnTurnoFallaSigueConElRestoYQuedaPendiente() throws Exception {
        turno(1, MANANA, null).setNombrePacienteLibre("FALLA");
        turno(2, MANANA, null);
        assertThat(service.sincronizarPendientes(1L, true)).isEqualTo(new GoogleCalendarService.ResultadoSync(1, 1));
        assertThat(turnos.get(1L).getGoogleEventId()).isNull();
        assertThat(turnos.get(2L).getGoogleEventId()).isNotNull();
    }

    /** API v3 de Calendar mínima: list, get, insert, update y delete de eventos. */
    private static class GoogleFalso extends MockHttpTransport {
        final Map<String, Event> eventos = new LinkedHashMap<>();
        private int n = 0;

        static long millis(LocalDateTime f) {
            return f.atZone(java.time.ZoneId.of("America/Argentina/Buenos_Aires")).toInstant().toEpochMilli();
        }
        long inicio(String id) { return eventos.get(id).getStart().getDateTime().getValue(); }
        void mover(String id, LocalDateTime f) {
            eventos.get(id).getStart().setDateTime(new com.google.api.client.util.DateTime(millis(f)));
        }

        @Override
        public LowLevelHttpRequest buildRequest(String metodo, String url) {
            return new MockLowLevelHttpRequest() {
                @Override
                public LowLevelHttpResponse execute() throws IOException {
                    var json = GsonFactory.getDefaultInstance();
                    String ruta = java.net.URI.create(url).getPath();
                    String id = ruta.endsWith("/events") ? null : ruta.substring(ruta.lastIndexOf('/') + 1);
                    if (id != null && !eventos.containsKey(id)) return respuesta(404, "{\"error\":{\"code\":404}}");
                    Object cuerpo;
                    switch (metodo) {
                        case "POST", "PUT" -> {
                            Event e = json.fromString(getContentAsString(), Event.class);
                            if ("FALLA".equals(e.getSummary())) return respuesta(500, "{\"error\":{\"code\":500}}");
                            e.setId(id != null ? id : "ev" + (++n));
                            eventos.put(e.getId(), e);
                            cuerpo = e;
                        }
                        case "DELETE" -> { eventos.remove(id); return respuesta(204, ""); }
                        default -> cuerpo = id != null ? eventos.get(id)
                                : new Events().setItems(new ArrayList<>(eventos.values())).setNextSyncToken("sync");
                    }
                    return respuesta(200, json.toString(cuerpo));
                }
            };
        }

        private static MockLowLevelHttpResponse respuesta(int codigo, String json) {
            return new MockLowLevelHttpResponse().setStatusCode(codigo).setContentType("application/json").setContent(json);
        }
    }
}
