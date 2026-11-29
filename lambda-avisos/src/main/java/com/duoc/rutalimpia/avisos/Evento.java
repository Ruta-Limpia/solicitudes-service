package com.duoc.rutalimpia.avisos;

// Lo mismo que manda solicitudes-service (EventoSolicitud), leído desde el JSON del mensaje
public record Evento(
        String id,
        String tipo,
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
}
