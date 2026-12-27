package ec.edu.inventario.stock.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class OutboxService {
    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);
    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;

    public record EstadoEvento(UUID eventoId, String tipo, String productoId, String sucursalId,
                              int stock, long version, UUID ventaId, boolean publicado,
                              int intentos, String ultimoError) {}

    private final RowMapper<EstadoEvento> mapper = (rs, i) -> new EstadoEvento(
            rs.getObject("evento_id", UUID.class), rs.getString("tipo"),
            rs.getString("producto_id"), rs.getString("sucursal_id"), rs.getInt("cantidad"),
            rs.getLong("version"), rs.getObject("venta_id", UUID.class), rs.getBoolean("publicado"),
            rs.getInt("intentos"), rs.getString("ultimo_error"));

    public OutboxService(JdbcTemplate jdbc, RabbitTemplate rabbit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(String tipo, String producto, String sucursal,
                          int stock, long version, UUID ventaId) {
        insertar(tipo, producto, sucursal, stock, version, ventaId);
    }

    private void insertar(String tipo, String producto, String sucursal,
                          int stock, long version, UUID ventaId) {
        jdbc.update("""
                INSERT INTO outbox_evento(evento_id, tipo, producto_id, sucursal_id, cantidad, version, venta_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (producto_id, sucursal_id, version) DO NOTHING
                """, UUID.randomUUID(), tipo, producto, sucursal, stock, version, ventaId);
    }

    /** Inicializar proyecciones de existencias creadas antes de añadir Outbox. */
    @Transactional
    public void snapshotsExistentes() {
        record Snapshot(String producto, String sucursal, int stock, long version) {}
        List<Snapshot> stock = jdbc.query("SELECT producto_id, sucursal_id, cantidad, version FROM stock",
                (rs, i) -> new Snapshot(rs.getString("producto_id"), rs.getString("sucursal_id"),
                        rs.getInt("cantidad"), rs.getLong("version")));
        for (var s : stock) {
            insertar("STOCK_SNAPSHOT", s.producto(), s.sucursal(), s.stock(), s.version(), null);
        }
    }

    public List<EstadoEvento> consultar(String producto, String sucursal) {
        return jdbc.query("""
                SELECT * FROM outbox_evento WHERE producto_id=? AND sucursal_id=? ORDER BY version
                """, mapper, producto, sucursal);
    }

    /** Control para ensayos de redelivery: conservar exactamente el mismo eventoId. */
    public void republicar(UUID id) {
        int n = jdbc.update("""
                UPDATE outbox_evento SET publicado=false, publicado_en=NULL WHERE evento_id=?
                """, id);
        if (n != 1) throw new IllegalArgumentException("Evento de outbox no encontrado");
    }

    @Transactional
    public void publicarLote() {
        List<EstadoEvento> pendientes = jdbc.query("""
                SELECT * FROM outbox_evento WHERE publicado=false
                ORDER BY creado_en, evento_id LIMIT 10 FOR UPDATE SKIP LOCKED
                """, mapper);
        for (EstadoEvento e : pendientes) {
            try {
                EventoInventario evento = new EventoInventario(e.eventoId(), e.tipo(), e.productoId(),
                        e.sucursalId(), e.stock(), e.version(), e.ventaId());
                // ID de correlación único por intento; UUID del evento estable.
                CorrelationData correlacion = new CorrelationData(UUID.randomUUID().toString());
                rabbit.convertAndSend("inventario.eventos", "", json.writeValueAsString(evento),
                        mensaje -> {
                            mensaje.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                            return mensaje;
                        }, correlacion);
                var confirmacion = correlacion.getFuture().get(4, TimeUnit.SECONDS);
                if (!confirmacion.isAck() || correlacion.getReturned() != null) {
                    throw new IllegalStateException("RabbitMQ no confirmo el enrutamiento");
                }
                jdbc.update("""
                        UPDATE outbox_evento SET publicado=true, publicado_en=CURRENT_TIMESTAMP,
                            intentos=intentos+1, ultimo_error=NULL WHERE evento_id=?
                        """, e.eventoId());
                log.info("OUTBOX_PUBLICADO evento={} recurso={}:{} version={}",
                        e.eventoId(), e.productoId(), e.sucursalId(), e.version());
            } catch (Exception ex) {
                String error = ex.toString();
                jdbc.update("""
                        UPDATE outbox_evento SET intentos=intentos+1, ultimo_error=? WHERE evento_id=?
                        """, error.substring(0, Math.min(500, error.length())), e.eventoId());
                log.warn("Evento pendiente de reintento {}: {}", e.eventoId(), error);
                if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                break;
            }
        }
    }
}
