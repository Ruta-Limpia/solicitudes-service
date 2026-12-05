package com.duoc.rutalimpia.solicitudes.model.enums;

public enum EstadoSolicitud {
    PENDIENTE,
    ASIGNADA,
    RETIRADA,
    FALLIDA,
    // el vecino la cancela mientras está PENDIENTE (eliminación lógica: el registro no se borra)
    CANCELADA
}
