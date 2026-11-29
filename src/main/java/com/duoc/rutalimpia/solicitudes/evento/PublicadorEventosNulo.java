package com.duoc.rutalimpia.solicitudes.evento;

import lombok.extern.slf4j.Slf4j;

// Se usa cuando no hay cola configurada (en local, en Docker Compose y en los tests)
@Slf4j
public class PublicadorEventosNulo implements PublicadorEventos {

    @Override
    public void publicar(EventoSolicitud evento) {
        log.debug("Evento {} de {} no enviado: no hay cola configurada", evento.tipo(), evento.folio());
    }
}
