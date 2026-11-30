package com.duoc.rutalimpia.solicitudes.evento;

import com.duoc.rutalimpia.solicitudes.model.Solicitud;
import com.duoc.rutalimpia.solicitudes.model.enums.EstadoSolicitud;

import java.time.Instant;
import java.util.UUID;

// Mensaje que va a la cola SQS y que lee la Lambda de avisos.
// No lleva la dirección ni datos del vecino: solo lo necesario para avisar al coordinador.
public record EventoSolicitud(
        String id,
        TipoEvento tipo,
        Long solicitudId,
        String folio,
        String comuna,
        String tipoResiduo,
        String fechaPreferida,
        String bloqueHorario,
        String estadoAnterior,
        String estado,
        Long camionId,
        String motivoFallo,
        String fecha) {

    public static EventoSolicitud creada(Solicitud s) {
        return new EventoSolicitud(nuevoId(), TipoEvento.SOLICITUD_CREADA, s.getId(), s.getFolio(), s.getComuna(),
                s.getTipoResiduo().name(), s.getFechaPreferida().toString(), s.getBloqueHorario().name(),
                null, s.getEstado().name(), null, null, ahora());
    }

    public static EventoSolicitud estadoActualizado(Solicitud s, EstadoSolicitud anterior) {
        return new EventoSolicitud(nuevoId(), TipoEvento.ESTADO_ACTUALIZADO, s.getId(), s.getFolio(), s.getComuna(),
                s.getTipoResiduo().name(), s.getFechaPreferida().toString(), s.getBloqueHorario().name(),
                anterior.name(), s.getEstado().name(), s.getCamionId(), s.getMotivoFallo(), ahora());
    }

    private static String nuevoId() {
        return UUID.randomUUID().toString();
    }

    private static String ahora() {
        return Instant.now().toString();
    }
}
