package ec.edu.inventario.nodo.inventario;

import java.util.UUID;

public record SolicitudVenta(String recurso, UUID ventaId, int cantidad) {
    public VentaSolicitada venta() {
        return new VentaSolicitada(ventaId, cantidad);
    }
}
