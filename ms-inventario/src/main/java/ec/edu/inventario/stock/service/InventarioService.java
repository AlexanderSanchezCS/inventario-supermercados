package ec.edu.inventario.stock.service;

import ec.edu.inventario.stock.mensajeria.ComandoVenta;
import ec.edu.inventario.stock.mensajeria.ResultadoVenta;
import ec.edu.inventario.stock.outbox.OutboxService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class InventarioService {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private final JdbcTemplate jdbc;
    private final ControlEscrituraService control;
    private final OutboxService outbox;
    private final Set<Integer> nodos;

    public record Stock(String productoId, String sucursalId, int stock, long version) {}
    private record Registro(String producto, String sucursal, int cantidad,
                            String estado, Integer stock, Long version) {}

    public InventarioService(JdbcTemplate jdbc, ControlEscrituraService control, OutboxService outbox,
                             @Value("${cluster.nodes}") String miembros) {
        this.jdbc = jdbc;
        this.control = control;
        this.outbox = outbox;
        this.nodos = Arrays.stream(miembros.split(",")).map(String::trim)
                .map(Integer::parseInt).collect(Collectors.toUnmodifiableSet());
    }

    private static void validarId(String id) {
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("ID de producto o sucursal invalido");
    }

    @Transactional
    public Stock crearStock(String producto, String sucursal, int cantidad) {
        validarId(producto);
        validarId(sucursal);
        if (cantidad < 0 || cantidad > 1_000_000) throw new IllegalArgumentException("Stock inicial invalido");
        int n = jdbc.update("""
                 INSERT INTO stock(producto_id, sucursal_id, cantidad)
                 VALUES (?, ?, ?) ON CONFLICT (producto_id, sucursal_id) DO NOTHING
                 """, producto, sucursal, cantidad);
        if (n != 1) throw new IllegalStateException("El stock de prueba ya existe");
        Stock inicial = consultar(producto, sucursal).orElseThrow();
        outbox.registrar("STOCK_INICIALIZADO", producto, sucursal, inicial.stock(), inicial.version(), null);
        return inicial;
    }

    public Optional<Stock> consultar(String producto, String sucursal) {
        validarId(producto);
        validarId(sucursal);
        return jdbc.query("""
                SELECT producto_id, sucursal_id, cantidad, version FROM stock
                WHERE producto_id=? AND sucursal_id=?
                """, (rs, i) -> new Stock(rs.getString("producto_id"), rs.getString("sucursal_id"),
                rs.getInt("cantidad"), rs.getLong("version")), producto, sucursal).stream().findFirst();
    }

    @Transactional
    public ResultadoVenta descontar(ComandoVenta cmd) {
        if (cmd == null || cmd.ventaId() == null || cmd.permisoId() == null) {
            throw new IllegalArgumentException("Venta y permiso requieren UUID");
        }
        validarId(cmd.productoId());
        validarId(cmd.sucursalId());
        if (cmd.cantidad() <= 0 || cmd.cantidad() > 1_000_000) {
            throw new IllegalArgumentException("Cantidad invalida");
        }

        // Validación de fencing contra el estado duradero: bloquear la
        // fila hasta finalizar la misma transacción de descuento.
        ControlEscrituraService.Estado vigente = control.bloquearDuranteVenta();
        if (!vigente.habilitada() || cmd.epoca() != vigente.epoca()
                || !vigente.algoritmo().equals(cmd.algoritmo()) || !nodos.contains(cmd.nodo())
                || ("CENTRALIZADO".equals(cmd.algoritmo()) &&
                    (cmd.coordinadorId() == null || cmd.coordinadorId() != vigente.coordinadorId()))) {
            return resultado(cmd, "PERMISO_INVALIDO", null, null, false);
        }

        // La clave única y el descuento viven en la misma transacción.
        // PostgreSQL serializa la colisión de venta_id entre clientes concurrentes.
        int creado = jdbc.update("""
                INSERT INTO operacion_inventario
                    (venta_id, permiso_id, nodo_id, algoritmo, coordinador_id, epoca, producto_id, sucursal_id, cantidad, estado)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDIENTE')
                ON CONFLICT (venta_id) DO NOTHING
                """, cmd.ventaId(), cmd.permisoId(), cmd.nodo(), cmd.algoritmo(), cmd.coordinadorId(), cmd.epoca(),
                cmd.productoId(), cmd.sucursalId(), cmd.cantidad());

        if (creado == 0) {
            Registro r = consultarOperacion(cmd.ventaId());
            if (!r.producto().equals(cmd.productoId()) || !r.sucursal().equals(cmd.sucursalId())
                    || r.cantidad() != cmd.cantidad()) {
                return resultado(cmd, "ID_REUTILIZADO", null, null, false);
            }
            if ("PENDIENTE".equals(r.estado())) throw new IllegalStateException("Operacion no resuelta");
            return resultado(cmd, r.estado(), r.stock(), r.version(), true);
        }

        List<Stock> actualizados = jdbc.query("""
                UPDATE stock
                SET cantidad = cantidad - ?, version = version + 1
                WHERE producto_id = ? AND sucursal_id = ? AND cantidad >= ?
                RETURNING producto_id, sucursal_id, cantidad, version
                """, (rs, i) -> new Stock(rs.getString("producto_id"), rs.getString("sucursal_id"),
                rs.getInt("cantidad"), rs.getLong("version")),
                cmd.cantidad(), cmd.productoId(), cmd.sucursalId(), cmd.cantidad());

        String estado;
        Integer stock;
        Long version;

        if (!actualizados.isEmpty()) {
            var actual = actualizados.get(0);
            estado = "CONFIRMADA";
            stock = actual.stock();
            version = actual.version();
        } else {
            Optional<Stock> actual = consultar(cmd.productoId(), cmd.sucursalId());
            estado = actual.isPresent() ? "SIN_STOCK" : "NO_EXISTE";
            stock = actual.map(Stock::stock).orElse(null);
            version = actual.map(Stock::version).orElse(null);
        }

        jdbc.update("""
                UPDATE operacion_inventario
                SET estado=?, stock_resultante=?, version_resultante=?
                WHERE venta_id=?
                """, estado, stock, version, cmd.ventaId());

        if ("CONFIRMADA".equals(estado)) {
            outbox.registrar("INVENTORY_UPDATED", cmd.productoId(), cmd.sucursalId(),
                    stock, version, cmd.ventaId());
        }
        return resultado(cmd, estado, stock, version, false);
    }

    private Registro consultarOperacion(UUID id) {
        return jdbc.queryForObject("""
                SELECT producto_id, sucursal_id, cantidad, estado, stock_resultante, version_resultante
                FROM operacion_inventario WHERE venta_id=?
                """, (rs, n) -> new Registro(rs.getString("producto_id"), rs.getString("sucursal_id"),
                rs.getInt("cantidad"), rs.getString("estado"),
                rs.getObject("stock_resultante", Integer.class),
                rs.getObject("version_resultante", Long.class)), id);
    }

    private ResultadoVenta resultado(ComandoVenta c, String estado, Integer stock, Long version, boolean duplicada) {
        return new ResultadoVenta(c.ventaId(), c.permisoId(), estado, stock, version, duplicada);
    }
}
