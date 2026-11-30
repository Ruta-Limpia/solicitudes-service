package com.duoc.rutalimpia.avisos;

import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvisosHandlerTest {

    // guarda los avisos en memoria en vez de mandarlos a SNS
    static class NotificadorFalso implements Notificador {
        final List<String> asuntos = new ArrayList<>();
        final List<String> mensajes = new ArrayList<>();
        boolean fallar;

        @Override
        public void enviar(String asunto, String mensaje) {
            if (fallar) {
                throw new IllegalStateException("SNS no responde");
            }
            asuntos.add(asunto);
            mensajes.add(mensaje);
        }
    }

    private final NotificadorFalso notificador = new NotificadorFalso();
    private final AvisosHandler handler = new AvisosHandler(notificador);

    @Test
    void solicitudCreadaAvisaAlCoordinador() {
        SQSBatchResponse respuesta = handler.handleRequest(lote(mensaje("m1", creada())), null);

        assertTrue(respuesta.getBatchItemFailures().isEmpty());
        assertEquals(1, notificador.asuntos.size());
        assertTrue(notificador.asuntos.get(0).contains("RL-20261205-000001"));
        assertTrue(notificador.mensajes.get(0).contains("Maipú"));
        assertTrue(notificador.mensajes.get(0).contains("VIDRIO"));
    }

    @Test
    void retiroFallidoAvisaConElMotivo() {
        handler.handleRequest(lote(mensaje("m1", estado("ASIGNADA", "FALLIDA", "Nadie en el domicilio"))), null);

        assertEquals(1, notificador.asuntos.size());
        assertTrue(notificador.asuntos.get(0).startsWith("RutaLimpia: retiro fallido"));
        assertTrue(notificador.mensajes.get(0).contains("Nadie en el domicilio"));
    }

    @Test
    void otrosCambiosDeEstadoNoMandanCorreo() {
        handler.handleRequest(lote(mensaje("m1", estado("PENDIENTE", "ASIGNADA", null))), null);

        assertTrue(notificador.asuntos.isEmpty());
    }

    @Test
    void mensajeQueNoEsJsonSeDescartaSinReintentar() {
        SQSBatchResponse respuesta = handler.handleRequest(lote(mensaje("m1", "esto no es json")), null);

        assertTrue(respuesta.getBatchItemFailures().isEmpty());
        assertTrue(notificador.asuntos.isEmpty());
    }

    @Test
    void siSnsFallaSoloEseMensajeVuelveALaCola() {
        notificador.fallar = true;

        SQSBatchResponse respuesta = handler.handleRequest(lote(
                mensaje("m1", creada()),
                mensaje("m2", estado("PENDIENTE", "ASIGNADA", null))), null);

        assertEquals(1, respuesta.getBatchItemFailures().size());
        assertEquals("m1", respuesta.getBatchItemFailures().get(0).getItemIdentifier());
    }

    private static String creada() {
        return """
                {"id":"e1","tipo":"SOLICITUD_CREADA","solicitudId":1,"folio":"RL-20261205-000001",
                 "comuna":"Maipú","tipoResiduo":"VIDRIO","fechaPreferida":"2026-12-05","bloqueHorario":"MANANA",
                 "estado":"PENDIENTE","fecha":"2026-11-29T02:00:00Z"}""";
    }

    private static String estado(String anterior, String nuevo, String motivo) {
        return """
                {"id":"e2","tipo":"ESTADO_ACTUALIZADO","solicitudId":1,"folio":"RL-20261205-000001",
                 "comuna":"Maipú","tipoResiduo":"VIDRIO","estadoAnterior":"%s","estado":"%s","camionId":1,
                 "motivoFallo":%s,"fecha":"2026-11-29T02:00:00Z"}"""
                .formatted(anterior, nuevo, motivo == null ? "null" : "\"" + motivo + "\"");
    }

    private static SQSMessage mensaje(String id, String cuerpo) {
        SQSMessage m = new SQSMessage();
        m.setMessageId(id);
        m.setBody(cuerpo);
        return m;
    }

    private static SQSEvent lote(SQSMessage... mensajes) {
        SQSEvent evento = new SQSEvent();
        evento.setRecords(List.of(mensajes));
        return evento;
    }
}
