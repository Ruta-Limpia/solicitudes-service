package com.duoc.rutalimpia.solicitudes.service;

import com.duoc.rutalimpia.solicitudes.dto.ActualizarEstadoSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.CrearSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.HistorialEstadoResponse;
import com.duoc.rutalimpia.solicitudes.dto.SolicitudResponse;
import com.duoc.rutalimpia.solicitudes.evento.PublicadorEventos;
import com.duoc.rutalimpia.solicitudes.exception.RecursoNoEncontradoException;
import com.duoc.rutalimpia.solicitudes.model.enums.BloqueHorario;
import com.duoc.rutalimpia.solicitudes.model.enums.EstadoSolicitud;
import com.duoc.rutalimpia.solicitudes.model.enums.TipoResiduo;
import com.duoc.rutalimpia.solicitudes.repository.HistorialEstadoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Relación Solicitud (1) -> (N) HistorialEstado guardada de verdad en la base (H2)
@SpringBootTest
class HistorialEstadoIntegracionTest {

    @Autowired
    private SolicitudService service;

    @Autowired
    private HistorialEstadoRepository historialRepository;

    @MockitoBean
    private PublicadorEventos publicador;

    @Test
    void cadaCambioDeEstadoQuedaEnElHistorialEnOrden() {
        SolicitudResponse creada = service.crear(nueva(), 7L);
        service.actualizarEstado(creada.id(), new ActualizarEstadoSolicitudRequest(EstadoSolicitud.ASIGNADA, 3L, null, null));
        service.actualizarEstado(creada.id(),
                new ActualizarEstadoSolicitudRequest(EstadoSolicitud.FALLIDA, null, null, "Nadie en el domicilio"));

        List<HistorialEstadoResponse> historial = service.obtenerHistorial(creada.id(), 7L);

        assertThat(historial).extracting(HistorialEstadoResponse::estadoNuevo)
                .containsExactly(EstadoSolicitud.PENDIENTE, EstadoSolicitud.ASIGNADA, EstadoSolicitud.FALLIDA);
        assertThat(historial).extracting(HistorialEstadoResponse::estadoAnterior)
                .containsExactly(null, EstadoSolicitud.PENDIENTE, EstadoSolicitud.ASIGNADA);
        assertThat(historial.get(1).detalle()).isEqualTo("Asignada al camión 3");
        assertThat(historial.get(2).detalle()).isEqualTo("Nadie en el domicilio");
        assertThat(historialRepository.findBySolicitudIdOrderByFechaAscIdAsc(creada.id())).hasSize(3);
    }

    @Test
    void otroVecinoNoVeElHistorial() {
        SolicitudResponse creada = service.crear(nueva(), 7L);

        assertThatThrownBy(() -> service.obtenerHistorial(creada.id(), 8L))
                .isInstanceOf(RecursoNoEncontradoException.class);
    }

    private CrearSolicitudRequest nueva() {
        return new CrearSolicitudRequest("Av. Siempre Viva 742", "Maipú", TipoResiduo.VIDRIO,
                LocalDate.now().plusDays(2), BloqueHorario.MANANA, null);
    }
}
