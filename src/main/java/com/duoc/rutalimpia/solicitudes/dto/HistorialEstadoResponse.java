package com.duoc.rutalimpia.solicitudes.dto;

import com.duoc.rutalimpia.solicitudes.model.enums.EstadoSolicitud;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "Un cambio de estado de la solicitud")
public record HistorialEstadoResponse(
        @Schema(description = "Estado antes del cambio (vacío al crear la solicitud)", example = "ASIGNADA") EstadoSolicitud estadoAnterior,
        @Schema(description = "Estado después del cambio", example = "FALLIDA") EstadoSolicitud estadoNuevo,
        @Schema(description = "Detalle del cambio", example = "Nadie en el domicilio") String detalle,
        LocalDateTime fecha
) {
}
