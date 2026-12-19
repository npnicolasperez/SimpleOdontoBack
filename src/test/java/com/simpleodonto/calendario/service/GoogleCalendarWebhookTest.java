package com.simpleodonto.calendario.service;

import com.simpleodonto.calendario.repository.EventoBorradoPendienteRepository;
import com.simpleodonto.profesional.domain.Profesional;
import com.simpleodonto.profesional.repository.ProfesionalRepository;
import com.simpleodonto.turno.repository.TurnoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GoogleCalendarWebhookTest {

    private final ProfesionalRepository profesionales = mock(ProfesionalRepository.class);
    private final Profesional profesional = new Profesional();
    private GoogleCalendarService service;

    @BeforeEach
    void setUp() throws Exception {
        service = spy(new GoogleCalendarService(profesionales, mock(TurnoRepository.class),
                mock(EventoBorradoPendienteRepository.class)));
        doNothing().when(service).sincronizarCambios(any());
        profesional.setGoogleCalendarChannelToken("secreto");
        when(profesionales.findByGoogleCalendarChannelId("canal")).thenReturn(Optional.of(profesional));
    }

    @Test
    void sincronizaConTokenCorrecto() throws Exception {
        service.procesarWebhook("canal", "secreto", "exists");
        verify(service).sincronizarCambios(profesional);
    }

    @Test
    void ignoraTokenIncorrectoOAusente() throws Exception {
        service.procesarWebhook("canal", "otro", "exists");
        service.procesarWebhook("canal", null, "exists");
        verify(service, never()).sincronizarCambios(any());
    }

    @Test
    void ignoraCanalSinTokenGuardado() throws Exception {
        profesional.setGoogleCalendarChannelToken(null);
        service.procesarWebhook("canal", null, "exists");
        service.procesarWebhook("canal", "", "exists");
        verify(service, never()).sincronizarCambios(any());
    }
}
