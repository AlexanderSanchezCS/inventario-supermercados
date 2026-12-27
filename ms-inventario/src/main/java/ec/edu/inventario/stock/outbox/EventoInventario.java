package ec.edu.inventario.stock.outbox;

import java.util.UUID;

/** Evento de proyección absoluta, no de un descuento incremental. */
public record EventoInventario(UUID eventoId, String tipo, String productoId, String sucursalId,
                               int stock, long version, UUID ventaId) {}
