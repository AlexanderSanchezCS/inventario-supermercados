package ec.edu.inventario.nodo.replica;

import java.util.UUID;

public record EventoInventario(UUID eventoId, String tipo, String productoId, String sucursalId,
                               int stock, long version, UUID ventaId) {}
