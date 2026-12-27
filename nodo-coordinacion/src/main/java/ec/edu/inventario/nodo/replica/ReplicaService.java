package ec.edu.inventario.nodo.replica;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Proyección de solo lectura, persistida en H2 local e independiente por nodo. */
@Service
public class ReplicaService {
    private static final Logger log = LoggerFactory.getLogger(ReplicaService.class);
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Set<String> TIPOS = Set.of("STOCK_SNAPSHOT", "STOCK_INICIALIZADO", "INVENTORY_UPDATED");
    private final JdbcTemplate jdbc;
    private final int nodo;

    public record StockReplica(int nodo, String productoId, String sucursalId,
                               int stock, long version, UUID eventoId) {}
    public record EventoProcesado(UUID eventoId, String productoId, String sucursalId,
                                  long version, boolean aplicado, int reentregas) {}

    public ReplicaService(JdbcTemplate jdbc, @Value("${cluster.node-id}") int nodo) {
        this.jdbc = jdbc;
        this.nodo = nodo;
    }

    private static void validarId(String id) {
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("Identificador invalido");
    }

    public Optional<StockReplica> consultar(String producto, String sucursal) {
        validarId(producto);
        validarId(sucursal);
        return jdbc.query("""
                SELECT producto_id, sucursal_id, cantidad, version, evento_id
                FROM replica_stock WHERE producto_id=? AND sucursal_id=?
                """, (rs, i) -> new StockReplica(nodo, rs.getString("producto_id"),
                rs.getString("sucursal_id"), rs.getInt("cantidad"), rs.getLong("version"),
                rs.getObject("evento_id", UUID.class)), producto, sucursal).stream().findFirst();
    }

    public Optional<EventoProcesado> consultarEvento(UUID id) {
        return jdbc.query("""
                SELECT * FROM replica_evento WHERE evento_id=?
                """, (rs, i) -> new EventoProcesado(rs.getObject("evento_id", UUID.class),
                rs.getString("producto_id"), rs.getString("sucursal_id"),
                rs.getLong("version"), rs.getBoolean("aplicado"), rs.getInt("reentregas")),
                id).stream().findFirst();
    }

    // Una cola por proceso y un consumidor serializado.
    // El registro del evento y la proyección se confirman en una transacción.
    @Transactional
    public void aplicar(EventoInventario evento) {
        if (evento == null || evento.eventoId() == null || evento.tipo() == null
                || !TIPOS.contains(evento.tipo()) || evento.stock() < 0 || evento.version() < 0) {
            throw new IllegalArgumentException("Evento invalido");
        }
        validarId(evento.productoId());
        validarId(evento.sucursalId());

        int repetido = jdbc.update("UPDATE replica_evento SET reentregas=reentregas+1 WHERE evento_id=?",
                evento.eventoId());
        if (repetido > 0) {
            log.info("REPLICA_DUPLICADO N{} evento={}", nodo, evento.eventoId());
            return;
        }

        Optional<StockReplica> actual = consultar(evento.productoId(), evento.sucursalId());
        boolean aplicado = actual.isEmpty() || evento.version() > actual.get().version();
        if (aplicado) {
            if (actual.isEmpty()) {
                jdbc.update("""
                        INSERT INTO replica_stock(producto_id, sucursal_id, cantidad, version, evento_id)
                        VALUES (?, ?, ?, ?, ?)
                        """, evento.productoId(), evento.sucursalId(), evento.stock(),
                        evento.version(), evento.eventoId());
            } else {
                jdbc.update("""
                        UPDATE replica_stock SET cantidad=?, version=?, evento_id=?
                        WHERE producto_id=? AND sucursal_id=? AND version<?
                        """, evento.stock(), evento.version(), evento.eventoId(),
                        evento.productoId(), evento.sucursalId(), evento.version());
            }
        }
        jdbc.update("""
                INSERT INTO replica_evento(evento_id, producto_id, sucursal_id, version, aplicado)
                VALUES (?, ?, ?, ?, ?)
                """, evento.eventoId(), evento.productoId(), evento.sucursalId(),
                evento.version(), aplicado);
        log.info("REPLICA_{} N{} recurso={}:{} stock={} version={} evento={}",
                aplicado ? "APLICADA" : "VERSION_IGNORADA", nodo, evento.productoId(),
                evento.sucursalId(), evento.stock(), evento.version(), evento.eventoId());
    }
}
