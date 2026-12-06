package com.duoc.rutalimpia.solicitudes.repository;

import com.duoc.rutalimpia.solicitudes.model.HistorialEstado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface HistorialEstadoRepository extends JpaRepository<HistorialEstado, Long> {

    // consulta derivada del nombre: WHERE solicitud_id = ? ORDER BY fecha, id
    List<HistorialEstado> findBySolicitudIdOrderByFechaAscIdAsc(Long solicitudId);
}
