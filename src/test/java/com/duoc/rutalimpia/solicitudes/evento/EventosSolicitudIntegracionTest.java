package com.duoc.rutalimpia.solicitudes.evento;

import com.duoc.rutalimpia.solicitudes.dto.ActualizarEstadoSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.CrearSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.SolicitudResponse;
import com.duoc.rutalimpia.solicitudes.exception.ReglaNegocioException;
import com.duoc.rutalimpia.solicitudes.model.enums.BloqueHorario;
import com.duoc.rutalimpia.solicitudes.model.enums.EstadoSolicitud;
import com.duoc.rutalimpia.solicitudes.model.enums.TipoResiduo;
import com.duoc.rutalimpia.solicitudes.service.SolicitudService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

// El service publica los eventos y salen al confirmar la transacción
@SpringBootTest
class EventosSolicitudIntegracionTest {

    @Autowired
    private SolicitudService service;

    @MockitoBean
    private PublicadorEventos publicador;

    @Test
    void crearSolicitudPublicaSolicitudCreadaConSuFolio() {
        SolicitudResponse creada = service.crear(nueva(), 7L);

        ArgumentCaptor<EventoSolicitud> captor = ArgumentCaptor.forClass(EventoSolicitud.class);
        verify(publicador).publicar(captor.capture());
        EventoSolicitud evento = captor.getValue();
        assertThat(evento.tipo()).isEqualTo(TipoEvento.SOLICITUD_CREADA);
        assertThat(evento.folio()).isEqualTo(creada.folio());
        assertThat(evento.estado()).isEqualTo("PENDIENTE");
    }

    @Test
    void cambioDeEstadoPublicaElAnteriorYElNuevo() {
        SolicitudResponse creada = service.crear(nueva(), 7L);
        service.actualizarEstado(creada.id(), new ActualizarEstadoSolicitudRequest(EstadoSolicitud.ASIGNADA, 1L, null, null));
        clearInvocations(publicador);

        service.actualizarEstado(creada.id(),
                new ActualizarEstadoSolicitudRequest(EstadoSolicitud.FALLIDA, null, null, "Nadie en el domicilio"));

        ArgumentCaptor<EventoSolicitud> captor = ArgumentCaptor.forClass(EventoSolicitud.class);
        verify(publicador, times(1)).publicar(captor.capture());
        EventoSolicitud evento = captor.getValue();
        assertThat(evento.tipo()).isEqualTo(TipoEvento.ESTADO_ACTUALIZADO);
        assertThat(evento.estadoAnterior()).isEqualTo("ASIGNADA");
        assertThat(evento.estado()).isEqualTo("FALLIDA");
        assertThat(evento.motivoFallo()).isEqualTo("Nadie en el domicilio");
        assertThat(evento.camionId()).isEqualTo(1L);
    }

    @Test
    void siLaTransicionNoEsValidaNoSePublicaNada() {
        SolicitudResponse creada = service.crear(nueva(), 7L);
        clearInvocations(publicador);

        assertThatThrownBy(() -> service.actualizarEstado(creada.id(),
                new ActualizarEstadoSolicitudRequest(EstadoSolicitud.RETIRADA, null, null, null)))
                .isInstanceOf(ReglaNegocioException.class);
        verify(publicador, never()).publicar(any());
    }

    private CrearSolicitudRequest nueva() {
        return new CrearSolicitudRequest("Av. Siempre Viva 742", "Maipú", TipoResiduo.VIDRIO,
                LocalDate.now().plusDays(3), BloqueHorario.MANANA, null);
    }
}
