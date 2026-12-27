package ec.edu.inventario.nodo.exclusionmutua.centralizado;

import ec.edu.inventario.nodo.coordinador.CoordinadorActual;
import ec.edu.inventario.nodo.mensajeria.Mensaje;
import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

@Service
@ConditionalOnProperty(name = "cluster.mutex-algorithm", havingValue = "CENTRALIZADO", matchIfMissing = true)
public class CentralizadoService {
    private static final Logger log = LoggerFactory.getLogger(CentralizadoService.class);
    public static final String ALGORITMO = "CENTRALIZADO";
    private static final Pattern RECURSO = Pattern.compile("[A-Za-z0-9_-]{1,64}:[A-Za-z0-9_-]{1,64}");

    public record EstadoOperacion(UUID operacionId, int nodo, String recurso,
                                  String estado, long epoca, Long inicioMs, Long finMs) {}

    private static final class Operacion {
        final UUID id = UUID.randomUUID();
        final int nodo;
        final String recurso;
        final int duracionMs;
        final CoordinadorActual.Estado coordinador;
        String estado = "PENDIENTE";
        Long inicioMs, finMs;

        Operacion(int nodo, String recurso, int duracionMs, CoordinadorActual.Estado coordinador) {
            this.nodo = nodo;
            this.recurso = recurso;
            this.duracionMs = duracionMs;
            this.coordinador = coordinador;
        }

        synchronized EstadoOperacion vista() {
            return new EstadoOperacion(id, nodo, recurso, estado, coordinador.epoca(), inicioMs, finMs);
        }
    }

    private final MensajeriaService mensajes;
    private final CoordinadorActual coordinador;
    private final TablaPermisos tabla = new TablaPermisos();
    private final Map<UUID, Operacion> locales = new ConcurrentHashMap<>();
    private final ExecutorService ejecutor = Executors.newFixedThreadPool(4);

    public CentralizadoService(MensajeriaService mensajes, CoordinadorActual coordinador) {
        this.mensajes = mensajes;
        this.coordinador = coordinador;
        if (!mensajes.nodos().contains(coordinador.actual().nodoId())) {
            throw new IllegalArgumentException("Coordinador fuera de CLUSTER_NODES");
        }
    }

    public static boolean recursoValido(String recurso) {
        return recurso != null && RECURSO.matcher(recurso).matches();
    }

    public EstadoOperacion solicitar(String recurso, int duracionMs) {
        if (!recursoValido(recurso) || duracionMs < 50 || duracionMs > 5000) {
            throw new IllegalArgumentException("Recurso producto:sucursal; duracionMs entre 50 y 5000");
        }
        Operacion op = new Operacion(mensajes.nodoId(), recurso, duracionMs, coordinador.actual());
        locales.put(op.id, op);
        try {
            mensajes.enviar(ALGORITMO, "REQUEST", op.coordinador.nodoId(), op.id,
                    op.coordinador.epoca(), recurso, Map.of());
        } catch (RuntimeException e) {
            synchronized (op) { op.estado = "ERROR"; }
            throw e;
        }
        return op.vista();
    }

    public Optional<EstadoOperacion> estado(UUID id) {
        return Optional.ofNullable(locales.get(id)).map(Operacion::vista);
    }

    public List<TablaPermisos.Evento> auditoria(String recurso) {
        if (mensajes.nodoId() != coordinador.actual().nodoId()) {
            throw new IllegalStateException("Consultar en el coordinador N" + coordinador.actual().nodoId());
        }
        if (!recursoValido(recurso)) {
            throw new IllegalArgumentException("Recurso invalido");
        }
        return tabla.auditoria(recurso);
    }

    @EventListener
    public void recibir(Mensaje mensaje) {
        if (!ALGORITMO.equals(mensaje.algoritmo())
                || mensaje.operacionId() == null || !recursoValido(mensaje.recurso())) {
            return;
        }

        CoordinadorActual.Estado lider = coordinador.actual();
        if (mensaje.epoca() != lider.epoca()) {
            log.warn("Mensaje centralizado de otra epoca descartado: {}", mensaje.operacionId());
            return;
        }

        if ("GRANT".equals(mensaje.tipo())) {
            recibirPermiso(mensaje, lider);
            return;
        }

        // REQUEST y RELEASE únicamente son atendidos por el coordinador.
        if (mensajes.nodoId() != lider.nodoId()) {
            return;
        }
        TablaPermisos.Solicitud solicitud = new TablaPermisos.Solicitud(
                mensaje.operacionId(), mensaje.origen(), mensaje.recurso(), mensaje.epoca());
        switch (mensaje.tipo()) {
            case "REQUEST" -> tabla.solicitar(solicitud).ifPresent(this::enviarPermiso);
            case "RELEASE" -> tabla.liberar(solicitud).ifPresent(this::enviarPermiso);
            default -> log.warn("Tipo centralizado desconocido: {}", mensaje.tipo());
        }
    }

    private void enviarPermiso(TablaPermisos.Solicitud s) {
        // El permiso queda activo antes de enviar GRANT. Si falla el envío se
        // conserva el titular: no se concede otro permiso por timeout.
        mensajes.enviar(ALGORITMO, "GRANT", s.nodo(), s.operacionId(),
                s.epoca(), s.recurso(), Map.of());
    }

    private void recibirPermiso(Mensaje mensaje, CoordinadorActual.Estado lider) {
        if (mensaje.origen() != lider.nodoId()) return;
        Operacion op = locales.get(mensaje.operacionId());
        if (op == null) return;
        synchronized (op) {
            if (!op.estado.equals("PENDIENTE") || !op.recurso.equals(mensaje.recurso())
                    || !op.coordinador.equals(lider)) return;
            op.estado = "CONCEDIDO";
        }
        try {
            // La espera simulada nunca bloquea el consumidor de RabbitMQ.
            ejecutor.execute(() -> ejecutarSeccionCritica(op));
        } catch (RejectedExecutionException ex) {
            synchronized (op) { op.estado = "ERROR"; }
            log.error("No se pudo ejecutar la seccion critica; permiso retenido", ex);
        }
    }

    private void ejecutarSeccionCritica(Operacion op) {
        synchronized (op) {
            op.inicioMs = System.currentTimeMillis();
            op.estado = "EN_SECCION_CRITICA";
        }
        log.info("ENTRA_SECCION_CRITICA N{} recurso={} op={}", op.nodo, op.recurso, op.id);
        try {
            // Simulación temporal: en la siguiente fase se reemplaza
            // por el descuento transaccional real en ms-inventario.
            Thread.sleep(op.duracionMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            synchronized (op) { op.estado = "ERROR"; }
            // Fallo cerrado: no emitir RELEASE al interrumpir el ensayo.
            return;
        }
        synchronized (op) {
            op.finMs = System.currentTimeMillis();
            op.estado = "FIN_SECCION_CRITICA";
        }
        log.info("SALE_SECCION_CRITICA N{} recurso={} op={}", op.nodo, op.recurso, op.id);
        try {
            mensajes.enviar(ALGORITMO, "RELEASE", op.coordinador.nodoId(), op.id,
                    op.coordinador.epoca(), op.recurso, Map.of());
            synchronized (op) { op.estado = "LIBERADO"; }
        } catch (RuntimeException e) {
            synchronized (op) { op.estado = "ERROR"; }
            log.error("No se pudo enviar RELEASE; permiso retenido", e);
        }
    }

    @PreDestroy
    public void cerrar() {
        ejecutor.shutdownNow();
    }
}
