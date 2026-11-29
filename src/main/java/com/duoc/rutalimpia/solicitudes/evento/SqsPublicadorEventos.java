package com.duoc.rutalimpia.solicitudes.evento;

import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.concurrent.ExecutorService;

// Productor: deja cada evento como JSON en la cola SQS.
// Se envía en un hilo virtual, así el POST del vecino no espera la respuesta de AWS
@Slf4j
public class SqsPublicadorEventos implements PublicadorEventos, AutoCloseable {

    private final SqsClient sqs;
    private final String colaUrl;
    private final JsonMapper jsonMapper;
    private final ExecutorService envios;

    public SqsPublicadorEventos(SqsClient sqs, String colaUrl, JsonMapper jsonMapper, ExecutorService envios) {
        this.sqs = sqs;
        this.colaUrl = colaUrl;
        this.jsonMapper = jsonMapper;
        this.envios = envios;
    }

    @Override
    public void publicar(EventoSolicitud evento) {
        String cuerpo = jsonMapper.writeValueAsString(evento);
        envios.execute(() -> enviar(evento, cuerpo));
    }

    private void enviar(EventoSolicitud evento, String cuerpo) {
        try {
            String idMensaje = sqs.sendMessage(SendMessageRequest.builder()
                            .queueUrl(colaUrl)
                            .messageBody(cuerpo)
                            // el tipo también va como atributo, para filtrar sin leer el JSON
                            .messageAttributes(Map.of("tipo", MessageAttributeValue.builder()
                                    .dataType("String")
                                    .stringValue(evento.tipo().name())
                                    .build()))
                            .build())
                    .messageId();
            log.info("Evento {} de {} enviado a SQS ({})", evento.tipo(), evento.folio(), idMensaje);
        } catch (RuntimeException e) {
            log.error("No se pudo enviar el evento {} de {} a SQS: {}", evento.tipo(), evento.folio(), e.getMessage());
        }
    }

    // al apagar el servicio se espera a que terminen los envíos pendientes
    @Override
    public void close() {
        envios.close();
        sqs.close();
    }
}
