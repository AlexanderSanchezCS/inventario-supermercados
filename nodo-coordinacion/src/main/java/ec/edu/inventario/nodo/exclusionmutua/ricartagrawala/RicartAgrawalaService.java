package ec.edu.inventario.nodo.exclusionmutua.ricartagrawala;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import ec.edu.inventario.nodo.inventario.*;
import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import ec.edu.inventario.nodo.mensajeria.RelojLogico;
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
@ConditionalOnProperty(name = "cluster.mutex-algorithm", havingValue = "RICART_AGRAWALA")
public class RicartAgrawalaService {
    private static final Logger log = LoggerFactory.getLogger(RicartAgrawalaService.class);
    public static final String ALGORITMO = "RICART_AGRAWALA";
    private static final Pattern RECURSO = Pattern.compile("[A-Za-z0-9_-]{1,64}:[A-Za-z0-9_-]{1,64}");

    public record EstadoOperacion(UUID operacionId, int nodo, String recurso,
                                  String estado, long prioridad, long epoca,
                                  Long inicioMs, Long finMs, ResultadoVenta resultado) {}
    public record Evento(long secuencia, String tipo, UUID operacionId,
                         int origen, int destino, String recurso, long prioridad) {}

    private static final class Operacion {
        final UUID id = UUID.randomUUID();
        final String recurso;
        final int duracionMs;
        final VentaSolicitada venta;
        ResultadoVenta resultado;
        String estado = "EN_COLA_LOCAL";
        long prioridad;
        Long inicioMs, finMs;

        Operacion(String recurso, int duracionMs, VentaSolicitada venta) {
            this.recurso = recurso;
            this.duracionMs = duracionMs;
            this.venta = venta;
        }
    }

    private static final class Recurso {
        final EstadoRicartAgrawala motor;
        final Deque<Operacion> colaLocal = new ArrayDeque<>();
        Operacion activa;
        Recurso(EstadoRicartAgrawala motor) { this.motor = motor; }
    }

    private final MensajeriaService mensajes;
    private final InventarioClient inventario;
    private final RelojLogico reloj;
    private final int nodo;
    private final Set<Integer> otros;
    private final long epoca;
    private final Map<String, Recurso> recursos = new HashMap<>();
    private final Map<UUID, Operacion> locales = new HashMap<>();
    private final List<Evento> eventos = new ArrayList<>();
    private final ExecutorService ejecutor = Executors.newFixedThreadPool(4);
    private long secuencia;

    public RicartAgrawalaService(MensajeriaService mensajes, RelojLogico reloj, InventarioClient inventario,
                                @Value("${cluster.epoch}") long epoca) {
        this.mensajes = mensajes;
        this.inventario = inventario;
        this.reloj = reloj;
        this.nodo = mensajes.nodoId();
        this.epoca = epoca;
        var pares = new TreeSet<>(mensajes.nodos());
        pares.remove(nodo);
        this.otros = Collections.unmodifiableSet(pares);
    }

    private Recurso recurso(String clave) {
        return recursos.computeIfAbsent(clave,
                k -> new Recurso(new EstadoRicartAgrawala(nodo, otros)));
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
        if (!recursoValido(clave) || (venta == null && (duracionMs < 50 || duracionMs > 5000))) {
            throw new IllegalArgumentException("Recurso producto:sucursal; duracionMs entre 50 y 5000");
        }
        Operacion op = new Operacion(clave, duracionMs, venta);
        locales.put(op.id, op);
        Recurso r = recurso(clave);
        r.colaLocal.addLast(op);
        iniciarSiguiente(r);
        return vista(op);
    }

    private boolean recursoValido(String clave) {
        return clave != null && RECURSO.matcher(clave).matches();
    }

    private EstadoOperacion vista(Operacion op) {
        return new EstadoOperacion(op.id, nodo, op.recurso, op.estado,
                op.prioridad, epoca, op.inicioMs, op.finMs, op.resultado);
    }

    public synchronized Optional<EstadoOperacion> estado(UUID id) {
        return Optional.ofNullable(locales.get(id)).map(this::vista);
    }

    public synchronized List<Evento> auditoria(String clave) {
        if (!recursoValido(clave)) throw new IllegalArgumentException("Recurso invalido");
        return eventos.stream().filter(e -> e.recurso().equals(clave)).toList();
    }

    /**
     * Solo se mantiene una solicitud saliente por nodo y recurso.
     * El timestamp se reserva una vez, no uno diferente por destinatario.
     */
    private void iniciarSiguiente(Recurso r) {
        if (r.activa != null || r.colaLocal.isEmpty()) return;
        Operacion op = r.colaLocal.removeFirst();
        r.activa = op;
        op.prioridad = reloj.envio();
        op.estado = "SOLICITANDO";
        boolean entrar = r.motor.solicitar(op.id, op.prioridad);
        try {
            for (int destino : otros) {
                mensajes.enviar(ALGORITMO, "REQUEST", destino, op.id, epoca,
                        op.recurso, Map.of("prioridad", op.prioridad));
                registrar("REQUEST_ENVIADO", op.id, nodo, destino, op.recurso, op.prioridad);
            }
            if (entrar) conceder(op);
        } catch (RuntimeException e) {
            op.estado = "ERROR";
            log.error("Difusion incompleta; se conserva la solicitud sin autorizar acceso", e);
        }
    }

    @EventListener
    public synchronized void recibir(Mensaje m) {
        if (!ALGORITMO.equals(m.algoritmo()) || m.operacionId() == null
                || m.epoca() != epoca || !otros.contains(m.origen())
                || !recursoValido(m.recurso())) return;

        Recurso r = recurso(m.recurso());
        if ("REQUEST".equals(m.tipo())) {
            Object valor = m.datos() == null ? null : m.datos().get("prioridad");
            if (!(valor instanceof Number numero) || numero.longValue() <= 0
                    || numero.longValue() > m.lamport()) return;
            var peticion = new EstadoRicartAgrawala.Peticion(
                    m.operacionId(), m.origen(), numero.longValue());
            registrar("REQUEST_RECIBIDO", peticion.operacionId(), peticion.nodo(),
                    nodo, m.recurso(), peticion.prioridad());
            var accion = r.motor.recibirSolicitud(peticion);
            if (accion == EstadoRicartAgrawala.AccionSolicitud.RESPONDER) {
                responder(m.recurso(), peticion);
            } else if (accion == EstadoRicartAgrawala.AccionSolicitud.DIFERIR) {
                registrar("DIFERIDO", peticion.operacionId(), peticion.nodo(),
                        nodo, m.recurso(), peticion.prioridad());
            }
        } else if ("REPLY".equals(m.tipo())) {
            registrar("REPLY_RECIBIDO", m.operacionId(), m.origen(), nodo,
                    m.recurso(), 0);
            var respuesta = r.motor.recibirRespuesta(m.operacionId(), m.origen());
            if (respuesta == EstadoRicartAgrawala.AccionRespuesta.ENTRAR
                    && r.activa != null && r.activa.estado.equals("SOLICITANDO")) {
                conceder(r.activa);
            }
        }
    }

    private void responder(String clave, EstadoRicartAgrawala.Peticion p) {
        mensajes.enviar(ALGORITMO, "REPLY", p.nodo(), p.operacionId(), epoca,
                clave, Map.of());
        registrar("REPLY_ENVIADO", p.operacionId(), nodo, p.nodo(), clave, p.prioridad());
    }

    private void conceder(Operacion op) {
        op.estado = "CONCEDIDO";
        try {
            ejecutor.execute(() -> ejecutarSeccionCritica(op));
        } catch (RejectedExecutionException e) {
            op.estado = "ERROR";
            log.error("No se ejecutó la sección crítica; respuestas diferidas retenidas", e);
        }
    }

    private void ejecutarSeccionCritica(Operacion op) {
        synchronized (this) {
            op.inicioMs = System.currentTimeMillis();
            op.estado = "EN_SECCION_CRITICA";
            registrar("ENTRA", op.id, nodo, nodo, op.recurso, op.prioridad);
            log.info("ENTRA_SECCION_CRITICA RICART_AGRAWALA N{} recurso={} op={}", nodo, op.recurso, op.id);
        }
        try {
            if (op.venta == null) {
                Thread.sleep(op.duracionMs);
            } else {
                ResultadoVenta resultado = inventario.descontar(op.venta, op.id, nodo,
                        ALGORITMO, epoca, op.recurso);
                synchronized (this) { op.resultado = resultado; }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            synchronized (this) { op.estado = "ERROR"; }
            return;
        } catch (RuntimeException e) {
            synchronized (this) { op.estado = "ERROR"; }
            log.error("Resultado de venta incierto; se retienen las respuestas diferidas", e);
            return;
        }
        synchronized (this) {
            op.finMs = System.currentTimeMillis();
            op.estado = "FIN_SECCION_CRITICA";
            registrar("SALE", op.id, nodo, nodo, op.recurso, op.prioridad);
            log.info("SALE_SECCION_CRITICA RICART_AGRAWALA N{} recurso={} op={}", nodo, op.recurso, op.id);
            Recurso r = recurso(op.recurso);
            List<EstadoRicartAgrawala.Peticion> diferidas = r.motor.liberar(op.id);
            try {
                for (var p : diferidas) responder(op.recurso, p);
            } catch (RuntimeException e) {
                op.estado = "ERROR";
                log.error("No se enviaron todos los permisos diferidos", e);
                return; // no iniciar otra operación local en este recurso
            }
            op.estado = "LIBERADO";
            r.activa = null;
            iniciarSiguiente(r);
        }
    }

    private void registrar(String tipo, UUID id, int origen, int destino, String clave, long prioridad) {
        eventos.add(new Evento(++secuencia, tipo, id, origen, destino, clave, prioridad));
    }

    @PreDestroy
    public void cerrar() { ejecutor.shutdownNow(); }
}
