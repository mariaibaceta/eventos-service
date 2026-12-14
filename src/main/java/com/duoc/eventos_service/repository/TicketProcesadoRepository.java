package com.duoc.eventos_service.repository;

import com.duoc.eventos_service.model.TicketProcesado;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketProcesadoRepository extends JpaRepository<TicketProcesado, Long> {

    boolean existsByMensajeId(String mensajeId);
}
