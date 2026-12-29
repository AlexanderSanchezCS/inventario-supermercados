package ec.edu.inventario.ventas.repositorio;

import ec.edu.inventario.ventas.modelo.Venta;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Repository: contrato de persistencia del historial de ventas. */
public interface VentaRepositorio {
    boolean registrarPendiente(Venta venta);
    Optional<Venta> buscar(UUID ventaId);
    List<Venta> listar(int limite);
    List<Venta> pendientes(int limite);
    void guardarOperacion(UUID ventaId, UUID operacionId);
    void limpiarOperacion(UUID ventaId, UUID operacionId);
    boolean resolver(UUID ventaId, String estado, Integer stockResultante);
}
