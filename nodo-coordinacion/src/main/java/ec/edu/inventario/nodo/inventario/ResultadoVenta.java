package ec.edu.inventario.nodo.inventario;

import java.util.UUID;

public record ResultadoVenta(UUID ventaId, UUID permisoId, String estado,
                             Integer stockResultante, Long version, boolean duplicada) {}
