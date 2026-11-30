package com.duoc.rutalimpia.solicitudes.evento;

// Si la cola no responde, el evento queda en el log,
// pero la solicitud se crea igual: el vecino no depende de SQS
public interface PublicadorEventos {

    void publicar(EventoSolicitud evento);
}
