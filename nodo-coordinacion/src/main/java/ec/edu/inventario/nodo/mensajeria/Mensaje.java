package ec.edu.inventario.nodo.mensajeria;

import java.util.Map;
import java.util.UUID;

/** Contrato común de mensajes entre procesos. */
public record Mensaje(
        UUID id,
        UUID operacionId,
        String algoritmo,
        String tipo,
        int origen,
        int destino,
        long lamport,
        long epoca,
        String recurso,
        Map<String, Object> datos
) {}
