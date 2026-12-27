package ec.edu.inventario.stock.mensajeria;

import java.util.UUID;

public record ResultadoVenta(UUID ventaId, UUID permisoId, String estado,
                             Integer stockResultante, Long version, boolean duplicada) {}
