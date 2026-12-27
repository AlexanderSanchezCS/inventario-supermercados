package ec.edu.inventario.nodo.exclusionmutua.tokenring;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import ec.edu.inventario.nodo.inventario.*;
import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

@Service
@ConditionalOnProperty(name = "cluster.mutex-algorithm", havingValue = "TOKEN_RING")
public class TokenRingService {
    private static final Logger log = LoggerFactory.getLogger(TokenRingService.class);
    private static final String ALGORITMO = "TOKEN_RING";
    private static final int VISITA_MS = 150;
    private static final Pattern RECURSO = Pattern.compile("[A-Za-z0-9_-]{1,64}:[A-Za-z0-9_-]{1,64}");

    public record EstadoOperacion(UUID operacionId, int nodo, String recurso,
                                  String estado, long epoca, Long salto,
                                  Long inicioMs, Long finMs, ResultadoVenta resultado) {}
    public record EstadoRecurso(int nodo, String recurso, UUID tokenId,
                                long ultimoSalto, boolean tieneToken,
                                boolean detenerSolicitado, boolean detenido,
                                int pendientes, boolean errorEnvio) {}
    public record Evento(long secuencia, String tipo, UUID tokenId, UUID operacionId,
                         int origen, int destino, String recurso, long salto) {}

    private static final class Operacion {
        final UUID id = UUID.randomUUID();
        final String recurso;
        final int duracionMs;
        final VentaSolicitada venta;
        ResultadoVenta resultado;
        String estado = "EN_COLA_LOCAL";
        Long salto, inicioMs, finMs;
        Operacion(String recurso, int duracionMs, VentaSolicitada venta) {
            this.recurso = recurso;
            this.duracionMs = duracionMs;
            this.venta = venta;
        }
    }

    private static final class Recurso {
        final EstadoTokenRing motor;
        final Deque<Operacion> pendientes = new ArrayDeque<>();
        Operacion activa;
        boolean visitaProgramada;
        boolean detenerSolicitado;
        boolean errorEnvio;
        Recurso(EstadoTokenRing motor) { this.motor = motor; }
    }

    private final MensajeriaService mensajes;
    private final InventarioClient inventario;
    private final int nodo;
    private final long epoca;
    private final Set<Integer> miembros;
    private final Map<String, Recurso> recursos = new HashMap<>();
    private final Map<UUID, Operacion> locales = new HashMap<>();
    private final List<Evento> eventos = new ArrayList<>();
    private final ScheduledExecutorService ejecutor = Executors.newScheduledThreadPool(4);
    private long secuencia;

    public TokenRingService(MensajeriaService mensajes, InventarioClient inventario, @Value("${cluster.epoch}") long epoca) {
        this.mensajes = mensajes;
        this.inventario = inventario;
        this.nodo = mensajes.nodoId();
        this.miembros = mensajes.nodos();
        this.epoca = epoca;
        if (miembros.size() < 2) throw new IllegalArgumentException("Anillo necesita al menos dos nodos");
    }

    private void validar(String clave) {
        if (clave == null || !RECURSO.matcher(clave).matches()) {
            throw new IllegalArgumentException("Recurso invalido; usar producto:sucursal");
        }
    }

    private Recurso recurso(String clave) {
        return recursos.computeIfAbsent(clave, k -> new Recurso(new EstadoTokenRing(nodo, miembros)));
    }

    private EstadoOperacion vista(Operacion op) {
        return new EstadoOperacion(op.id, nodo, op.recurso, op.estado, epoca,
                op.salto, op.inicioMs, op.finMs, op.resultado);
    }

    private EstadoRecurso vista(String clave, Recurso r) {
        return new EstadoRecurso(nodo, clave, r.motor.tokenId(), r.motor.ultimoSalto(),
                r.motor.tokenActual().isPresent(), r.detenerSolicitado, r.motor.detenido(),
                r.pendientes.size(), r.errorEnvio);
    }

    public synchronized EstadoOperacion solicitar(String clave, int duracionMs) {
        return solicitar(clave, duracionMs, null);
    }

    public synchronized EstadoOperacion solicitarVenta(SolicitudVenta solicitud) {
        if (solicitud.pausarAntesDeInventario()) {
            throw new IllegalArgumentException("Pausa de prueba disponible solo para servidor centralizado");
        }
        return solicitar(solicitud.recurso(), 0, solicitud.venta());
    }

    private EstadoOperacion solicitar(String clave, int duracionMs, VentaSolicitada venta) {
        validar(clave);
        if (venta == null && (duracionMs < 50 || duracionMs > 5000)) {
            throw new IllegalArgumentException("duracionMs entre 50 y 5000");
        }
        Recurso r = recurso(clave);
        if (r.detenerSolicitado || r.motor.detenido() || r.errorEnvio) {
            throw new IllegalStateException("Recurso detenido o en fallo");
        }
        Operacion op = new Operacion(clave, duracionMs, venta);
        locales.put(op.id, op);
        r.pendientes.addLast(op);
        programarVisita(clave, r);
        return vista(op);
    }

    public synchronized Optional<EstadoOperacion> estadoOperacion(UUID id) {
        return Optional.ofNullable(locales.get(id)).map(this::vista);
    }

    public synchronized EstadoRecurso estadoRecurso(String clave) {
        validar(clave);
        return vista(clave, recurso(clave));
    }

    public synchronized List<Evento> auditoria(String clave) {
        validar(clave);
        return eventos.stream().filter(e -> e.recurso().equals(clave)).toList();
    }

    /** Creación explícita y única, exclusivamente en el nodo de menor ID. */
    public synchronized EstadoRecurso iniciar(String clave) {
        validar(clave);
        Recurso r = recurso(clave);
        var token = r.motor.crear(UUID.randomUUID());
        registrar("TOKEN_CREADO", token, null, nodo, nodo, clave);
        programarVisita(clave, r);
        return vista(clave, r);
    }

    /** El banco de pruebas pide detener solo después de terminar sus operaciones. */
    public synchronized EstadoRecurso detener(String clave) {
        validar(clave);
        Recurso r = recurso(clave);
        if (nodo != r.motor.primero() || r.motor.tokenId() == null || r.errorEnvio) {
            throw new IllegalStateException("Solicitar retiro en el primer nodo de un ensayo iniciado");
        }
        r.detenerSolicitado = true;
        programarVisita(clave, r);
        return vista(clave, r);
    }

    @EventListener
    public synchronized void recibir(Mensaje m) {
        if (!ALGORITMO.equals(m.algoritmo()) || !"TOKEN".equals(m.tipo())
                || m.operacionId() == null || m.epoca() != epoca
                || m.recurso() == null || !RECURSO.matcher(m.recurso()).matches()) {
            return;
        }
        Object valor = m.datos() == null ? null : m.datos().get("salto");
        if (!(valor instanceof Number numero) || numero.longValue() <= 0) return;
        Recurso r = recurso(m.recurso());
        var token = new EstadoTokenRing.Token(m.operacionId(), numero.longValue());
        if (r.errorEnvio || !r.motor.recibir(m.origen(), token)) {
            log.warn("Token rechazado: recurso={} id={} salto={}", m.recurso(), token.id(), token.salto());
            return;
        }
        registrar("TOKEN_RECIBIDO", token, null, m.origen(), nodo, m.recurso());
        programarVisita(m.recurso(), r);
    }

    private void programarVisita(String clave, Recurso r) {
        if (r.visitaProgramada || r.activa != null || r.motor.tokenActual().isEmpty()
                || r.motor.detenido() || r.errorEnvio) return;
        r.visitaProgramada = true;
        try {
            // Evita un ciclo de tráfico intenso cuando no hay solicitudes.
            ejecutor.schedule(() -> atenderVisita(clave, r), VISITA_MS, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            r.errorEnvio = true;
            log.error("No se pudo programar visita; token retenido", e);
        }
    }

    private synchronized void atenderVisita(String clave, Recurso r) {
        r.visitaProgramada = false;
        if (r.motor.tokenActual().isEmpty() || r.activa != null || r.errorEnvio) return;
        if (r.pendientes.isEmpty()) {
            if (r.detenerSolicitado) {
                var retirado = r.motor.detener();
                registrar("TOKEN_DETENIDO", retirado, null, nodo, nodo, clave);
            } else {
                transferir(clave, r);
            }
            return;
        }

        // Como máximo una operación local por visita del token: equidad entre nodos.
        Operacion op = r.pendientes.removeFirst();
        r.activa = op;
        r.motor.entrar(op.id);
        var token = r.motor.tokenActual().orElseThrow();
        op.salto = token.salto();
        op.inicioMs = System.currentTimeMillis();
        op.estado = "EN_SECCION_CRITICA";
        registrar("ENTRA", token, op.id, nodo, nodo, clave);
        log.info("ENTRA_SECCION_CRITICA TOKEN_RING N{} recurso={} op={} salto={}",
                nodo, clave, op.id, token.salto());
        try {
            if (op.venta == null) {
                ejecutor.schedule(() -> finalizar(clave, r, op), op.duracionMs, TimeUnit.MILLISECONDS);
            } else {
                ejecutor.execute(() -> ejecutarVenta(clave, r, op));
            }
        } catch (RejectedExecutionException e) {
            op.estado = "ERROR";
            r.errorEnvio = true;
            log.error("Sección crítica no completada; token retenido", e);
        }
    }

    private void ejecutarVenta(String clave, Recurso r, Operacion op) {
        try {
            // RPC en hilo de trabajo, nunca mientras se posee el monitor del servicio.
            ResultadoVenta resultado = inventario.descontar(op.venta, op.id, nodo, ALGORITMO, epoca, clave);
            synchronized (this) { op.resultado = resultado; }
            finalizar(clave, r, op);
        } catch (RuntimeException e) {
            synchronized (this) {
                op.estado = "ERROR";
                r.errorEnvio = true;
            }
            log.error("Resultado de venta incierto; se retiene el token", e);
        }
    }

    private synchronized void finalizar(String clave, Recurso r, Operacion op) {
        if (r.activa != op || r.errorEnvio) return;
        op.finMs = System.currentTimeMillis();
        op.estado = "FIN_SECCION_CRITICA";
        var token = r.motor.tokenActual().orElseThrow();
        r.motor.salir(op.id);
        registrar("SALE", token, op.id, nodo, nodo, clave);
        log.info("SALE_SECCION_CRITICA TOKEN_RING N{} recurso={} op={} salto={}",
                nodo, clave, op.id, token.salto());
        r.activa = null;
        op.estado = transferir(clave, r) ? "LIBERADO" : "ERROR";
    }

    private boolean transferir(String clave, Recurso r) {
        var token = r.motor.transferir();
        int siguiente = r.motor.siguiente();
        try {
            // No se vuelve a crear un token aunque el resultado de envío sea incierto.
            mensajes.enviar(ALGORITMO, "TOKEN", siguiente, token.id(), epoca, clave,
                    Map.of("salto", token.salto()));
            registrar("TOKEN_ENVIADO", token, null, nodo, siguiente, clave);
            return true;
        } catch (RuntimeException e) {
            r.errorEnvio = true;
            log.error("No se pudo confirmar el envío local; no se recreará el token", e);
            return false;
        }
    }

    private void registrar(String tipo, EstadoTokenRing.Token token, UUID op,
                           int origen, int destino, String clave) {
        eventos.add(new Evento(++secuencia, tipo, token.id(), op, origen, destino, clave, token.salto()));
    }

    @PreDestroy
    public void cerrar() { ejecutor.shutdownNow(); }
}
