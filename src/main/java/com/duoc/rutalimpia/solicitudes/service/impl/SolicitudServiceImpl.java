package com.duoc.rutalimpia.solicitudes.service.impl;

import com.duoc.rutalimpia.solicitudes.dto.ActualizarEstadoSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.CrearSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.EditarSolicitudRequest;
import com.duoc.rutalimpia.solicitudes.dto.HistorialEstadoResponse;
import com.duoc.rutalimpia.solicitudes.dto.SolicitudResponse;
import com.duoc.rutalimpia.solicitudes.evento.EventoSolicitud;
import com.duoc.rutalimpia.solicitudes.exception.RecursoNoEncontradoException;
import com.duoc.rutalimpia.solicitudes.exception.ReglaNegocioException;
import com.duoc.rutalimpia.solicitudes.mapper.SolicitudMapper;
import com.duoc.rutalimpia.solicitudes.model.Solicitud;
import com.duoc.rutalimpia.solicitudes.model.enums.EstadoSolicitud;
import com.duoc.rutalimpia.solicitudes.repository.HistorialEstadoRepository;
import com.duoc.rutalimpia.solicitudes.repository.SolicitudRepository;
import com.duoc.rutalimpia.solicitudes.service.FolioGenerator;
import com.duoc.rutalimpia.solicitudes.service.SolicitudService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SolicitudServiceImpl implements SolicitudService {

    private final SolicitudRepository repository;
    private final HistorialEstadoRepository historialRepository;
    private final SolicitudMapper mapper;
    private final FolioGenerator folioGenerator;
    private final ApplicationEventPublisher eventos;

    @Override
    @Transactional
    public SolicitudResponse crear(CrearSolicitudRequest request, Long vecinoId) {
        LocalDateTime ahora = LocalDateTime.now();
        Solicitud solicitud = mapper.toEntity(request);
        solicitud.setVecinoId(vecinoId);
        solicitud.setEstado(EstadoSolicitud.PENDIENTE);
        solicitud.setFechaCreacion(ahora);
        solicitud.registrarCambio(null, EstadoSolicitud.PENDIENTE, "Solicitud creada por el vecino", ahora);
        solicitud = repository.save(solicitud);

        solicitud.setFolio(folioGenerator.generar(solicitud.getId()));
        solicitud = repository.save(solicitud);

        // sale a la cola SQS cuando la transacción se confirma (EventosListener)
        eventos.publishEvent(EventoSolicitud.creada(solicitud));
        return mapper.toResponse(solicitud);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SolicitudResponse> listarPorVecino(Long vecinoId) {
        return repository.findByVecinoIdOrderByFechaCreacionDesc(vecinoId).stream()
                .map(mapper::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SolicitudResponse obtenerPorId(Long id, Long vecinoId) {
        return mapper.toResponse(buscarDelVecino(id, vecinoId));
    }

    @Override
    @Transactional(readOnly = true)
    public SolicitudResponse obtenerPorFolio(String folio, Long vecinoId) {
        Solicitud solicitud = repository.findByFolio(folio)
                .filter(s -> s.getVecinoId().equals(vecinoId))
                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud con folio " + folio + " no encontrada"));
        return mapper.toResponse(solicitud);
    }

    @Override
    @Transactional
    public SolicitudResponse editar(Long id, EditarSolicitudRequest request, Long vecinoId) {
        Solicitud solicitud = buscarDelVecino(id, vecinoId);
        exigirPendiente(solicitud, "editar");

        mapper.aplicar(request, solicitud);
        LocalDateTime ahora = LocalDateTime.now();
        solicitud.setFechaActualizacion(ahora);
        solicitud.registrarCambio(EstadoSolicitud.PENDIENTE, EstadoSolicitud.PENDIENTE,
                "Datos editados por el vecino", ahora);
        return mapper.toResponse(repository.save(solicitud));
    }

    // Eliminación lógica: la solicitud queda CANCELADA y se mantiene en la base (trazabilidad)
    @Override
    @Transactional
    public void cancelar(Long id, Long vecinoId) {
        Solicitud solicitud = buscarDelVecino(id, vecinoId);
        exigirPendiente(solicitud, "cancelar");

        LocalDateTime ahora = LocalDateTime.now();
        solicitud.setEstado(EstadoSolicitud.CANCELADA);
        solicitud.setFechaActualizacion(ahora);
        solicitud.registrarCambio(EstadoSolicitud.PENDIENTE, EstadoSolicitud.CANCELADA, "Cancelada por el vecino", ahora);
        solicitud = repository.save(solicitud);
        eventos.publishEvent(EventoSolicitud.estadoActualizado(solicitud, EstadoSolicitud.PENDIENTE));
    }

    // una vez asignada a un camión ya está en una ruta planificada: no se puede editar ni cancelar
    private void exigirPendiente(Solicitud solicitud, String accion) {
        if (solicitud.getEstado() != EstadoSolicitud.PENDIENTE) {
            throw new ReglaNegocioException("Solo se puede " + accion + " una solicitud PENDIENTE (está "
                    + solicitud.getEstado() + ")");
        }
    }

    @Override
    @Transactional
    public SolicitudResponse actualizarEstado(Long id, ActualizarEstadoSolicitudRequest request) {
        Solicitud solicitud = repository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud " + id + " no encontrada"));

        EstadoSolicitud anterior = solicitud.getEstado();
        validarTransicion(anterior, request.estado());

        solicitud.setEstado(request.estado());
        if (request.camionId() != null) {
            solicitud.setCamionId(request.camionId());
        }
        if (request.paradaId() != null) {
            solicitud.setParadaId(request.paradaId());
        }
        if (request.motivoFallo() != null) {
            solicitud.setMotivoFallo(request.motivoFallo());
        }
        LocalDateTime ahora = LocalDateTime.now();
        solicitud.setFechaActualizacion(ahora);
        solicitud.registrarCambio(anterior, request.estado(), detalleDelCambio(request), ahora);

        solicitud = repository.save(solicitud);
        eventos.publishEvent(EventoSolicitud.estadoActualizado(solicitud, anterior));
        return mapper.toResponse(solicitud);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistorialEstadoResponse> obtenerHistorial(Long id, Long vecinoId) {
        // primero se comprueba que la solicitud sea del vecino (si no, 404)
        buscarDelVecino(id, vecinoId);
        return historialRepository.findBySolicitudIdOrderByFechaAscIdAsc(id).stream()
                .map(mapper::toResponse)
                .toList();
    }

    private Solicitud buscarDelVecino(Long id, Long vecinoId) {
        return repository.findById(id)
                .filter(s -> s.getVecinoId().equals(vecinoId))
                .orElseThrow(() -> new RecursoNoEncontradoException("Solicitud " + id + " no encontrada"));
    }

    private String detalleDelCambio(ActualizarEstadoSolicitudRequest request) {
        return switch (request.estado()) {
            case ASIGNADA -> request.camionId() != null ? "Asignada al camión " + request.camionId() : "Asignada a una ruta";
            case FALLIDA -> request.motivoFallo() != null ? request.motivoFallo() : "Retiro fallido";
            case RETIRADA -> "Residuos retirados";
            default -> null;
        };
    }

    // Válidas: PENDIENTE -> ASIGNADA, ASIGNADA -> RETIRADA, ASIGNADA -> FALLIDA
    private void validarTransicion(EstadoSolicitud actual, EstadoSolicitud nuevo) {
        boolean valida = switch (actual) {
            case PENDIENTE -> nuevo == EstadoSolicitud.ASIGNADA;
            case ASIGNADA -> nuevo == EstadoSolicitud.RETIRADA || nuevo == EstadoSolicitud.FALLIDA;
            // la cancelación la hace solo el vecino (DELETE), no los otros servicios
            case RETIRADA, FALLIDA, CANCELADA -> false;
        };
        if (!valida) {
            throw new ReglaNegocioException("No se puede cambiar de " + actual + " a " + nuevo);
        }
    }
}
