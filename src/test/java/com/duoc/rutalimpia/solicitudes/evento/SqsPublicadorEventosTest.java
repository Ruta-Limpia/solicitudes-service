package com.duoc.rutalimpia.solicitudes.evento;

import com.duoc.rutalimpia.solicitudes.model.Solicitud;
import com.duoc.rutalimpia.solicitudes.model.enums.BloqueHorario;
import com.duoc.rutalimpia.solicitudes.model.enums.EstadoSolicitud;
import com.duoc.rutalimpia.solicitudes.model.enums.TipoResiduo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SqsPublicadorEventosTest {

    private static final String COLA = "https://sqs.us-east-1.amazonaws.com/123456789012/rl-solicitudes-eventos-prod";

    private final SqsClient sqs = mock(SqsClient.class);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void mandaLaSolicitudCreadaComoJsonALaCola() {
        when(sqs.sendMessage(any(SendMessageRequest.class)))
                .thenReturn(SendMessageResponse.builder().messageId("m-1").build());
        SqsPublicadorEventos publicador = nuevoPublicador();

        publicador.publicar(EventoSolicitud.creada(solicitud(EstadoSolicitud.PENDIENTE)));
        publicador.close(); // espera a que termine el envío

        ArgumentCaptor<SendMessageRequest> captor = ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(sqs).sendMessage(captor.capture());
        SendMessageRequest enviado = captor.getValue();
        assertThat(enviado.queueUrl()).isEqualTo(COLA);
        assertThat(enviado.messageAttributes().get("tipo").stringValue()).isEqualTo("SOLICITUD_CREADA");

        JsonNode cuerpo = jsonMapper.readTree(enviado.messageBody());
        assertThat(cuerpo.get("tipo").asString()).isEqualTo("SOLICITUD_CREADA");
        assertThat(cuerpo.get("folio").asString()).isEqualTo("RL-20261205-000001");
        assertThat(cuerpo.get("tipoResiduo").asString()).isEqualTo("VIDRIO");
        assertThat(cuerpo.get("fechaPreferida").asString()).isEqualTo("2026-12-05");
        // la dirección del vecino no viaja en el mensaje
        assertThat(cuerpo.has("direccion")).isFalse();
    }

    @Test
    void siSqsFallaNoSePropagaElError() {
        when(sqs.sendMessage(any(SendMessageRequest.class)))
                .thenThrow(SdkClientException.create("sin conexión"));
        SqsPublicadorEventos publicador = nuevoPublicador();

        assertThatCode(() -> {
            publicador.publicar(EventoSolicitud.creada(solicitud(EstadoSolicitud.PENDIENTE)));
            publicador.close();
        }).doesNotThrowAnyException();
        verify(sqs).sendMessage(any(SendMessageRequest.class));
    }

    private SqsPublicadorEventos nuevoPublicador() {
        return new SqsPublicadorEventos(sqs, COLA, jsonMapper, Executors.newVirtualThreadPerTaskExecutor());
    }

    static Solicitud solicitud(EstadoSolicitud estado) {
        return Solicitud.builder()
                .id(1L)
                .folio("RL-20261205-000001")
                .vecinoId(7L)
                .direccion("Av. Siempre Viva 742")
                .comuna("Maipú")
                .tipoResiduo(TipoResiduo.VIDRIO)
                .fechaPreferida(LocalDate.of(2026, 12, 5))
                .bloqueHorario(BloqueHorario.MANANA)
                .estado(estado)
                .build();
    }
}
