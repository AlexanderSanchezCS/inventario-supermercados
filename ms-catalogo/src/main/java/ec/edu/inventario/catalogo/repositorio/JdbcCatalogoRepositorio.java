package ec.edu.inventario.catalogo.repositorio;

import ec.edu.inventario.catalogo.modelo.Producto;
import ec.edu.inventario.catalogo.modelo.Sucursal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Repositorio sobre la base propia del catálogo (postgres-catalogo). */
@Repository
public class JdbcCatalogoRepositorio implements CatalogoRepositorio {
    private static final RowMapper<Producto> PRODUCTO = (rs, i) -> new Producto(
            rs.getString("producto_id"), rs.getString("nombre"), rs.getString("categoria"),
            rs.getBigDecimal("precio"), rs.getBoolean("activo"));
    private static final RowMapper<Sucursal> SUCURSAL = (rs, i) -> new Sucursal(
            rs.getString("sucursal_id"), rs.getString("nombre"), rs.getString("ciudad"),
            rs.getBoolean("activa"));

    private final JdbcTemplate jdbc;

    public JdbcCatalogoRepositorio(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Producto> productos(Boolean activo) {
        String sql = "SELECT producto_id, nombre, categoria, precio, activo FROM producto";
        return activo == null
                ? jdbc.query(sql + " ORDER BY producto_id", PRODUCTO)
                : jdbc.query(sql + " WHERE activo = ? ORDER BY producto_id", PRODUCTO, activo);
    }

    @Override
    public Optional<Producto> producto(String productoId) {
        return jdbc.query("""
                SELECT producto_id, nombre, categoria, precio, activo FROM producto
                WHERE producto_id = ?
                """, PRODUCTO, productoId).stream().findFirst();
    }

    @Override
    public boolean insertar(Producto p) {
        // ON CONFLICT: dos altas simultáneas del mismo ID no producen error SQL, una gana.
        return jdbc.update("""
                INSERT INTO producto (producto_id, nombre, categoria, precio, activo)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (producto_id) DO NOTHING
                """, p.productoId(), p.nombre(), p.categoria(), p.precio(), p.activo()) == 1;
    }

    @Override
    public boolean actualizar(Producto p) {
        return jdbc.update("""
                UPDATE producto
                SET nombre = ?, categoria = ?, precio = ?, activo = ?, actualizado_en = CURRENT_TIMESTAMP
                WHERE producto_id = ?
                """, p.nombre(), p.categoria(), p.precio(), p.activo(), p.productoId()) == 1;
    }

    @Override
    public List<Sucursal> sucursales(Boolean activa) {
        String sql = "SELECT sucursal_id, nombre, ciudad, activa FROM sucursal";
        return activa == null
                ? jdbc.query(sql + " ORDER BY sucursal_id", SUCURSAL)
                : jdbc.query(sql + " WHERE activa = ? ORDER BY sucursal_id", SUCURSAL, activa);
    }

    @Override
    public Optional<Sucursal> sucursal(String sucursalId) {
        return jdbc.query("""
                SELECT sucursal_id, nombre, ciudad, activa FROM sucursal WHERE sucursal_id = ?
                """, SUCURSAL, sucursalId).stream().findFirst();
    }

    @Override
    public boolean insertar(Sucursal s) {
        return jdbc.update("""
                INSERT INTO sucursal (sucursal_id, nombre, ciudad, activa)
                VALUES (?, ?, ?, ?) ON CONFLICT (sucursal_id) DO NOTHING
                """, s.sucursalId(), s.nombre(), s.ciudad(), s.activa()) == 1;
    }

    @Override
    public boolean actualizar(Sucursal s) {
        return jdbc.update("""
                UPDATE sucursal
                SET nombre = ?, ciudad = ?, activa = ?, actualizada_en = CURRENT_TIMESTAMP
                WHERE sucursal_id = ?
                """, s.nombre(), s.ciudad(), s.activa(), s.sucursalId()) == 1;
    }
}
