package ec.edu.inventario.ventas.modelo;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Venta(UUID ventaId, String productoId, String sucursalId, int cantidad, int nodoOrigen,
                    UUID operacionId, String estado, Integer stockResultante,
                    OffsetDateTime creadaEn, OffsetDateTime resueltaEn) {}
