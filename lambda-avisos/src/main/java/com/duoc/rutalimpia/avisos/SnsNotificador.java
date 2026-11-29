package com.duoc.rutalimpia.avisos;

import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;

// Publica en el tema SNS; los suscritos (el correo del coordinador) reciben el aviso
public class SnsNotificador implements Notificador {

    private final SnsClient sns;
    private final String temaArn;

    public SnsNotificador(String temaArn) {
        if (temaArn == null || temaArn.isBlank()) {
            throw new IllegalStateException("Falta la variable AVISOS_TOPIC_ARN");
        }
        // región y credenciales las pone Lambda en las variables de entorno (rol LabRole)
        this.sns = SnsClient.builder()
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
        this.temaArn = temaArn;
    }

    @Override
    public void enviar(String asunto, String mensaje) {
        sns.publish(PublishRequest.builder()
                .topicArn(temaArn)
                .subject(asunto)
                .message(mensaje)
                .build());
    }
}
