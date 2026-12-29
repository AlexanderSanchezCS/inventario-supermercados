package ec.edu.inventario.ventas.repositorio;

import ec.edu.inventario.ventas.modelo.Venta;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Repository: implementa el acceso JDBC a postgres-ventas. */
@Repository
public class JdbcVentaRepositorio implements VentaRepositorio {
    private static final RowMapper<Venta> VENTA = (rs, i) -> new Venta(
            rs.getObject("venta_id", UUID.class),
            rs.getString("producto_id"),
            rs.getString("sucursal_id"),
            rs.getInt("cantidad"),
            rs.getInt("nodo_origen"),
            rs.getObject("operacion_id", UUID.class),
            rs.getString("estado"),
            (Integer) rs.getObject("stock_resultante"),
            rs.getObject("creada_en", OffsetDateTime.class),
            rs.getObject("resuelta_en", OffsetDateTime.class));

    private final JdbcTemplate jdbc;

    public JdbcVentaRepositorio(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean registrarPendiente(Venta venta) {
        return jdbc.update("""
                INSERT INTO venta (venta_id, producto_id, sucursal_id, cantidad, nodo_origen, estado)
                VALUES (?, ?, ?, ?, ?, 'PENDIENTE')
                ON CONFLICT (venta_id) DO NOTHING
                """, venta.ventaId(), venta.productoId(), venta.sucursalId(),
                venta.cantidad(), venta.nodoOrigen()) == 1;
    }

    @Override
    public Optional<Venta> buscar(UUID ventaId) {
        return jdbc.query("SELECT * FROM venta WHERE venta_id = ?", VENTA, ventaId)
                .stream().findFirst();
    }

    @Override
    public List<Venta> listar(int limite) {
        return jdbc.query("""
                SELECT * FROM venta ORDER BY creada_en DESC, venta_id DESC LIMIT ?
                """, VENTA, limite);
    }

    @Override
    public List<Venta> pendientes(int limite) {
        return jdbc.query("""
                SELECT * FROM venta WHERE estado = 'PENDIENTE'
                ORDER BY creada_en ASC LIMIT ?
                """, VENTA, limite);
    }

    @Override
    public void guardarOperacion(UUID ventaId, UUID operacionId) {
        jdbc.update("""
                UPDATE venta SET operacion_id = ?
                WHERE venta_id = ? AND estado = 'PENDIENTE'
                """, operacionId, ventaId);
    }

    @Override
    public void limpiarOperacion(UUID ventaId, UUID operacionId) {
        jdbc.update("""
                UPDATE venta SET operacion_id = NULL
                WHERE venta_id = ? AND operacion_id = ? AND estado = 'PENDIENTE'
                """, ventaId, operacionId);
    }

    @Override
    public boolean resolver(UUID ventaId, String estado, Integer stockResultante) {
        return jdbc.update("""
                UPDATE venta
                SET estado = ?, stock_resultante = ?, resuelta_en = CURRENT_TIMESTAMP
                WHERE venta_id = ? AND estado = 'PENDIENTE'
                """, estado, stockResultante, ventaId) == 1;
    }
}
