package com.duoc.rutalimpia.solicitudes.service;

import com.duoc.rutalimpia.solicitudes.dto.ActualizarEstadoSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.CrearSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.EditarSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.HistorialEstadoResponse;
import com.duoc.rutalimpia.solicitudes.dto.SolicitudResponse;
import com.duoc.rutalimpia.solicitudes.evento.EventoSolicitud;
import com.duoc.rutalimpia.solicitudes.evento.PublicadorEventos;
import com.duoc.rutalimpia.solicitudes.evento.TipoEvento;
import com.duoc.rutalimpia.solicitudes.exception.RecursoNoEncontradoException;
import com.duoc.rutalimpia.solicitudes.exception.ReglaNegocioException;
import com.duoc.rutalimpia.solicitudes.model.enums.BloqueHorario;
import com.duoc.rutalimpia.solicitudes.model.enums.EstadoSolicitud;
import com.duoc.rutalimpia.solicitudes.model.enums.TipoResiduo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

// Editar (PUT) y cancelar (DELETE lógico) del vecino, con persistencia real en H2
@SpringBootTest
class CrudVecinoIntegracionTest {

    @Autowired
    private SolicitudService service;

    @MockitoBean
    private PublicadorEventos publicador;

    @Test
    void elVecinoEditaSuSolicitudPendiente() {
        SolicitudResponse creada = service.crear(nueva(), 7L);

        SolicitudResponse editada = service.editar(creada.id(), edicion(), 7L);

        assertThat(editada.tipoResiduo()).isEqualTo(TipoResiduo.PLASTICO);
        assertThat(editada.bloqueHorario()).isEqualTo(BloqueHorario.TARDE);
        assertThat(editada.folio()).isEqualTo(creada.folio());
        assertThat(service.obtenerPorId(creada.id(), 7L).direccion()).isEqualTo("Av. Pajaritos 1234");
    }

    @Test
    void noSePuedeEditarUnaSolicitudAsignada() {
        SolicitudResponse creada = service.crear(nueva(), 7L);
        service.actualizarEstado(creada.id(), new ActualizarEstadoSolicitudRequest(EstadoSolicitud.ASIGNADA, 1L, null, null));

        assertThatThrownBy(() -> service.editar(creada.id(), edicion(), 7L))
                .isInstanceOf(ReglaNegocioException.class);
    }

    @Test
    void cancelarLaDejaCanceladaConHistorialYAvisaALaCola() {
        SolicitudResponse creada = service.crear(nueva(), 7L);
        clearInvocations(publicador);

        service.cancelar(creada.id(), 7L);

        assertThat(service.obtenerPorId(creada.id(), 7L).estado()).isEqualTo(EstadoSolicitud.CANCELADA);
        List<HistorialEstadoResponse> historial = service.obtenerHistorial(creada.id(), 7L);
        assertThat(historial).last().extracting(HistorialEstadoResponse::estadoNuevo).isEqualTo(EstadoSolicitud.CANCELADA);

        ArgumentCaptor<EventoSolicitud> captor = ArgumentCaptor.forClass(EventoSolicitud.class);
        verify(publicador).publicar(captor.capture());
        assertThat(captor.getValue().tipo()).isEqualTo(TipoEvento.ESTADO_ACTUALIZADO);
        assertThat(captor.getValue().estado()).isEqualTo("CANCELADA");
    }

    @Test
    void unaSolicitudCanceladaNoSePuedeCancelarNiAsignar() {
        SolicitudResponse creada = service.crear(nueva(), 7L);
        service.cancelar(creada.id(), 7L);

        assertThatThrownBy(() -> service.cancelar(creada.id(), 7L)).isInstanceOf(ReglaNegocioException.class);
        assertThatThrownBy(() -> service.actualizarEstado(creada.id(),
                new ActualizarEstadoSolicitudRequest(EstadoSolicitud.ASIGNADA, 1L, null, null)))
                .isInstanceOf(ReglaNegocioException.class);
    }

    @Test
    void otroVecinoNoPuedeEditarNiCancelar() {
        SolicitudResponse creada = service.crear(nueva(), 7L);

        assertThatThrownBy(() -> service.editar(creada.id(), edicion(), 8L)).isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> service.cancelar(creada.id(), 8L)).isInstanceOf(RecursoNoEncontradoException.class);
    }

    private CrearSolicitudRequest nueva() {
        return new CrearSolicitudRequest("Av. Siempre Viva 742", "Maipú", TipoResiduo.VIDRIO,
                LocalDate.now().plusDays(2), BloqueHorario.MANANA, null);
    }

    private EditarSolicitudRequest edicion() {
        return new EditarSolicitudRequest("Av. Pajaritos 1234", "Maipú", TipoResiduo.PLASTICO,
                LocalDate.now().plusDays(4), BloqueHorario.TARDE, "Tocar el timbre");
    }
}
