package com.duoc.rutalimpia.solicitudes.evento;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

// Los eventos salen recién cuando la transacción se confirmó:
// así nunca se avisa de una solicitud que después se deshizo
@Component
@RequiredArgsConstructor
public class EventosListener {

    private final PublicadorEventos publicadorEventos;

    @TransactionalEventListener(fallbackExecution = true)
    public void alConfirmar(EventoSolicitud evento) {
        publicadorEventos.publicar(evento);
    }
}
