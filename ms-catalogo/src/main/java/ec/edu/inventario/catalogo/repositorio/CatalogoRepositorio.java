package ec.edu.inventario.catalogo.repositorio;

import ec.edu.inventario.catalogo.modelo.Producto;
import ec.edu.inventario.catalogo.modelo.Sucursal;

import java.util.List;
import java.util.Optional;

/**
 * Acceso a datos del catálogo. La implementación real usa PostgreSQL (JdbcCatalogoRepositorio);
 * las pruebas usan una versión en memoria, así no necesitan Docker.
 */
public interface CatalogoRepositorio {
    /** activo == null: todos; true/false: filtra. */
    List<Producto> productos(Boolean activo);
    Optional<Producto> producto(String productoId);
    /** Devuelve false si el ID ya existe. */
    boolean insertar(Producto producto);
    /** Devuelve false si el ID no existe. */
    boolean actualizar(Producto producto);

    List<Sucursal> sucursales(Boolean activa);
    Optional<Sucursal> sucursal(String sucursalId);
    boolean insertar(Sucursal sucursal);
    boolean actualizar(Sucursal sucursal);
}
