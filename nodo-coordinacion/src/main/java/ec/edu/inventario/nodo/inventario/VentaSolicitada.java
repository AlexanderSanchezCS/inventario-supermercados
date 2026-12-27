package ec.edu.inventario.nodo.inventario;

import java.util.UUID;

public record VentaSolicitada(UUID ventaId, int cantidad) {
    public VentaSolicitada {
        if (ventaId == null || cantidad <= 0 || cantidad > 1_000_000) {
            throw new IllegalArgumentException("Venta requiere UUID y cantidad entre 1 y 1000000");
        }
    }
}
