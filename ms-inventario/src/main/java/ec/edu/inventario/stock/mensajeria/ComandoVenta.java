package ec.edu.inventario.stock.mensajeria;

import java.util.UUID;

public record ComandoVenta(UUID ventaId, UUID permisoId, int nodo, String algoritmo, Integer coordinadorId,
                          long epoca, String productoId, String sucursalId, int cantidad) {}
