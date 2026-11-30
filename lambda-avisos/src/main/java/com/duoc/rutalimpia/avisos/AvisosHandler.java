package com.duoc.rutalimpia.avisos;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse.BatchItemFailure;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

// Consumidor de la cola rl-solicitudes-eventos.
// SOLICITUD_CREADA: avisa al coordinador que hay un retiro nuevo por asignar a una ruta.
// ESTADO_ACTUALIZADO a FALLIDA: avisa que el retiro no se pudo hacer, con el motivo.
// Los demás cambios de estado solo quedan en el log (CloudWatch).
// Si SNS falla, ese mensaje vuelve a la cola (a la tercera vez va a la DLQ).
// Un mensaje que no es JSON se descarta, porque reintentarlo no lo arregla.
public class AvisosHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private final Notificador notificador;
    private final JsonMapper json = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    // el que usa Lambda: se crea una vez por contenedor y se reutiliza entre invocaciones
    public AvisosHandler() {
        this(new SnsNotificador(System.getenv("AVISOS_TOPIC_ARN")));
    }

    AvisosHandler(Notificador notificador) {
        this.notificador = notificador;
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent lote, Context context) {
        List<BatchItemFailure> fallidos = new ArrayList<>();
        for (SQSMessage mensaje : lote.getRecords()) {
            try {
                procesar(json.readValue(mensaje.getBody(), Evento.class));
            } catch (JacksonException e) {
                log("mensaje %s descartado: no es un evento valido", mensaje.getMessageId());
            } catch (RuntimeException e) {
                log("mensaje %s con error, se reintenta: %s", mensaje.getMessageId(), e.getMessage());
                fallidos.add(BatchItemFailure.builder().withItemIdentifier(mensaje.getMessageId()).build());
            }
        }
        // solo los fallidos vuelven a la cola; los demás se borran
        return SQSBatchResponse.builder().withBatchItemFailures(fallidos).build();
    }

    private void procesar(Evento evento) {
        switch (evento.tipo() == null ? "" : evento.tipo()) {
            case "SOLICITUD_CREADA" -> solicitudCreada(evento);
            case "ESTADO_ACTUALIZADO" -> estadoActualizado(evento);
            default -> log("evento %s de tipo desconocido '%s', se ignora", evento.id(), evento.tipo());
        }
    }

    private void solicitudCreada(Evento e) {
        // el asunto de SNS no acepta tildes
        notificador.enviar("RutaLimpia: nueva solicitud " + e.folio() + " por asignar", """
                Llegó una nueva solicitud de retiro y está PENDIENTE de asignar a una ruta.

                Folio: %s
                Comuna: %s
                Residuo: %s
                Fecha preferida: %s (bloque %s)

                Asígnala a un camión con capacidad para ese residuo.
                """.formatted(e.folio(), e.comuna(), e.tipoResiduo(), e.fechaPreferida(), e.bloqueHorario()));
        log("AVISO solicitud creada folio=%s comuna=%s residuo=%s", e.folio(), e.comuna(), e.tipoResiduo());
    }

    private void estadoActualizado(Evento e) {
        if (!"FALLIDA".equals(e.estado())) {
            log("solicitud folio=%s paso de %s a %s camion=%s", e.folio(), e.estadoAnterior(), e.estado(), e.camionId());
            return;
        }
        notificador.enviar("RutaLimpia: retiro fallido " + e.folio(), """
                El retiro de la solicitud %s no se pudo realizar.

                Comuna: %s
                Residuo: %s
                Camión: %s
                Motivo: %s

                Contacta al vecino para reprogramar el retiro.
                """.formatted(e.folio(), e.comuna(), e.tipoResiduo(), e.camionId(), e.motivoFallo()));
        log("AVISO retiro fallido folio=%s motivo=%s", e.folio(), e.motivoFallo());
    }

    // Lambda manda a CloudWatch todo lo que sale por consola
    private static void log(String formato, Object... datos) {
        System.out.println(formato.formatted(datos));
    }
}
