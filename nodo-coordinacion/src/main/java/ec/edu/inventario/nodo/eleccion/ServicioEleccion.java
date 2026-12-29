package ec.edu.inventario.nodo.eleccion;

import ec.edu.inventario.nodo.coordinador.CambioCoordinador;
import ec.edu.inventario.nodo.coordinador.CoordinadorActual;
import ec.edu.inventario.nodo.coordinador.CoordinadorDinamico;
import ec.edu.inventario.nodo.mensajeria.Mensaje;
import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;

/**
 * Heartbeat, detección de la caída del coordinador, elección y cambio de época.
 * El estado de la elección se modifica únicamente en el hilo "eleccion"; la
 * transición de época espera a ms-inventario en otro hilo para no detener los
 * heartbeats.
 */
@Service
@ConditionalOnExpression("'${cluster.election-algorithm}' != 'FIJO'")
public class ServicioEleccion {
    private static final Logger log = LoggerFactory.getLogger(ServicioEleccion.class);
    public static final String ALGORITMO = "ELECCION";
    public static final String HEARTBEAT = "HEARTBEAT";
    private static final int MAX_HISTORIAL = 50;
    private static final long REINTENTO_MS = 2000;

    /** detectadoMs es null si el nodo solo recibió el anuncio, sin participar. */
    public record Registro(String motivo, Long detectadoMs, long acordadoMs,
                           int coordinador, long epoca) {}
    public record Vecino(int nodo, boolean vivo, Long haceMs) {}
    public record EstadoEleccion(int nodo, String algoritmo, Integer coordinador, long epoca,
                                 String rol, String fase, boolean cambiandoEpoca,
                                 long heartbeatMs, long limiteMs,
                                 List<Vecino> vecinos, List<Registro> historial) {}

    private final MensajeriaService mensajes;
    private final CoordinadorDinamico coordinador;
    private final ApplicationEventPublisher eventos;
    private final TransicionEpoca transicion;
    private final DetectorFallos detector;
    private final AlgoritmoEleccion algoritmo;
    private final SortedSet<Integer> nodos;
    private final int nodoId;
    private final String nombre;
    private final long heartbeatMs, limiteMs, graciaMs;

    private final ScheduledExecutorService hilo =
            Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "eleccion"));
    private final ExecutorService hiloEpoca =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "cambio-epoca"));

    // Estado del hilo "eleccion"; volatile solo para que la API pueda leerlo.
    private volatile Integer lider;
    private volatile long epoca;
    private volatile boolean cambiandoEpoca;
    private volatile String faseVisible = "INACTIVO";
    private boolean arrancado;
    private long finGracia;
    private long proximoIntento;
    private String motivo;
    private Long detectadoMs;
    private final Deque<Registro> historial = new ConcurrentLinkedDeque<>();

    public ServicioEleccion(MensajeriaService mensajes, CoordinadorDinamico coordinador,
                            ControlEscrituraClient control, ApplicationEventPublisher eventos,
                            @Value("${cluster.election-algorithm}") String nombre,
                            @Value("${cluster.mutex-algorithm}") String modo,
                            @Value("${cluster.heartbeat-ms}") long heartbeatMs,
                            @Value("${cluster.heartbeat-timeout-ms}") long limiteMs,
                            @Value("${cluster.election-ok-timeout-ms}") long esperaOkMs,
                            @Value("${cluster.election-coordinator-timeout-ms}") long esperaCoordinadorMs) {
        if (heartbeatMs <= 0 || limiteMs <= heartbeatMs) {
            throw new IllegalArgumentException("El limite de heartbeat debe superar el intervalo");
        }
        this.mensajes = mensajes;
        this.coordinador = coordinador;
        this.eventos = eventos;
        this.nombre = nombre;
        this.nodoId = mensajes.nodoId();
        this.nodos = Collections.unmodifiableSortedSet(new TreeSet<>(mensajes.nodos()));
        this.heartbeatMs = heartbeatMs;
        this.limiteMs = limiteMs;
        this.graciaMs = limiteMs;
        this.detector = new DetectorFallos(nodoId, limiteMs, ServicioEleccion::monotono);
        this.transicion = new TransicionEpoca(control, nodoId, modo);
        ContextoEleccion ctx = new Contexto();
        this.algoritmo = switch (nombre) {
            case "BULLY" -> new AlgoritmoBully(ctx, esperaOkMs, esperaCoordinadorMs);
            case "ANILLO" -> new AlgoritmoAnillo(ctx, esperaCoordinadorMs);
            default -> throw new IllegalArgumentException("ELECTION_ALGORITHM debe ser BULLY, ANILLO o FIJO");
        };
    }

    private static long monotono() {
        return System.nanoTime() / 1_000_000;
    }

    private final class Contexto implements ContextoEleccion {
        @Override public int nodoId() { return nodoId; }
        @Override public SortedSet<Integer> nodos() { return nodos; }
        @Override public boolean vivo(int nodo) { return detector.vivo(nodo); }
        @Override public long ahora() { return monotono(); }
        @Override public void enviar(String tipo, int destino, UUID id, long epocaMensaje, Map<String, Object> datos) {
            enviarEleccion(tipo, destino, id, epocaMensaje, datos);
        }
        @Override public void gane(UUID id) { asumir(id); }
    }

    private boolean soyCoordinador() {
        return lider != null && lider == nodoId;
    }

    // ---- Entradas: cada una pasa al hilo "eleccion" ----

    @EventListener(ApplicationReadyEvent.class)
    public void arrancar() {
        enHilo(() -> {
            finGracia = monotono() + graciaMs;
            log.info("ELECCION {} iniciada en N{}: heartbeat={}ms limite={}ms", nombre, nodoId, heartbeatMs, limiteMs);
        });
        hilo.scheduleAtFixedRate(() -> proteger(this::latir), 0, heartbeatMs, TimeUnit.MILLISECONDS);
        long revision = Math.max(20, Math.min(100, heartbeatMs / 4));
        hilo.scheduleAtFixedRate(() -> proteger(this::revisar), revision, revision, TimeUnit.MILLISECONDS);
    }

    @EventListener
    public void recibir(Mensaje m) {
        if (ALGORITMO.equals(m.algoritmo()) && m.origen() != nodoId) enHilo(() -> procesar(m));
    }

    /** Elección solicitada desde la API o el panel. */
    public void iniciarManual() {
        enHilo(() -> iniciar("MANUAL"));
    }

    private void enHilo(Runnable tarea) {
        try {
            hilo.execute(() -> proteger(tarea));
        } catch (RejectedExecutionException e) {
            log.debug("Nodo cerrandose; tarea de eleccion descartada");
        }
    }

    private void proteger(Runnable tarea) {
        try {
            tarea.run();
        } catch (RuntimeException e) {
            // Una tarea periódica que lanza una excepción no se volvería a ejecutar.
            log.warn("Error en el hilo de eleccion: {}", e.toString());
        } finally {
            faseVisible = algoritmo.fase();
        }
    }

    // ---- Hilo "eleccion" ----

    private void latir() {
        UUID id = UUID.randomUUID();
        for (int destino : nodos) {
            if (destino != nodoId) {
                enviarEleccion(HEARTBEAT, destino, id, epoca, Map.of("coordinador", lider == null ? 0 : lider));
            }
        }
    }

    private void enviarEleccion(String tipo, int destino, UUID id, long epocaMensaje, Map<String, Object> datos) {
        try {
            // El mensaje caduca en la cola: un nodo que reinicia no recibe avisos viejos.
            mensajes.enviarConVida(ALGORITMO, tipo, destino, id, epocaMensaje, "", datos, limiteMs);
        } catch (RuntimeException e) {
            log.warn("No se pudo enviar {} a N{}: {}", tipo, destino, e.toString());
        }
    }

    private void procesar(Mensaje m) {
        detector.registrar(m.origen());
        switch (m.tipo()) {
            case HEARTBEAT -> {
                int suyo = entero(m, "coordinador");
                if (suyo == m.origen()) {
                    considerar(suyo, m.epoca());
                } else if (soyCoordinador() && m.epoca() > epoca) {
                    log.warn("N{} conoce la epoca {}; N{} deja de coordinar", m.origen(), m.epoca(), nodoId);
                    perderCoordinador("EPOCA_ANTERIOR");
                }
            }
            case AlgoritmoEleccion.COORDINATOR -> {
                considerar(entero(m, "coordinador"), m.epoca());
                algoritmo.reenviarAnuncio(m);
            }
            case AlgoritmoEleccion.ELECTION, AlgoritmoEleccion.OK -> {
                if (!algoritmo.enCurso()) prepararRegistro("ELECTION_DE_N" + m.origen());
                algoritmo.recibir(m);
            }
            default -> log.warn("Tipo de eleccion desconocido: {}", m.tipo());
        }
    }

    private static int entero(Mensaje m, String campo) {
        return m.datos() != null && m.datos().get(campo) instanceof Number n ? n.intValue() : 0;
    }

    /** Decide si un anuncio, directo o dentro de un heartbeat, es vigente. */
    private void considerar(int candidato, long epocaCandidato) {
        if (candidato == nodoId || !nodos.contains(candidato) || epocaCandidato <= 0) return;
        boolean mismo = lider != null && lider == candidato && epoca == epocaCandidato;
        boolean vigente = mismo || epocaCandidato > epoca || (epocaCandidato == epoca
                && (lider == null || candidato > lider || !detector.vivo(lider)));
        if (!vigente) return;
        detector.registrar(candidato);
        if (!mismo) adoptar(candidato, epocaCandidato);
        if (candidato > nodoId) {
            if (!cambiandoEpoca) {
                algoritmo.terminar();
                olvidarRegistro();
            }
        } else if (arrancado && !cambiandoEpoca && !algoritmo.enCurso() && monotono() >= proximoIntento) {
            iniciar("COORDINADOR_MENOR");
        }
    }

    private void revisar() {
        long ahora = monotono();
        if (!arrancado) {
            if (ahora < finGracia) return;
            arrancado = true;
            if (lider == null || lider < nodoId) iniciar("ARRANQUE");
        }
        if (lider != null && lider != nodoId && !detector.vivo(lider)) {
            log.warn("COORDINADOR_SOSPECHOSO N{}: sin heartbeat en {} ms", lider, limiteMs);
            perderCoordinador("SIN_HEARTBEAT_DE_N" + lider);
        }
        algoritmo.revisar();
        if (lider == null && !cambiandoEpoca && !algoritmo.enCurso() && ahora >= proximoIntento) {
            iniciar("SIN_COORDINADOR");
        }
    }

    private void perderCoordinador(String causa) {
        lider = null;
        coordinador.suspender();
        iniciar(causa);
    }

    private void prepararRegistro(String causa) {
        motivo = causa;
        detectadoMs = System.currentTimeMillis();
    }

    private void olvidarRegistro() {
        motivo = null;
        detectadoMs = null;
    }

    private void iniciar(String causa) {
        if (algoritmo.enCurso() || cambiandoEpoca) return;
        prepararRegistro(causa);
        log.info("INICIA_ELECCION N{} motivo={}", nodoId, causa);
        algoritmo.iniciar();
    }

    /** Este nodo ganó. Solo ejerce después de activar una época nueva. */
    private void asumir(UUID eleccionId) {
        if (soyCoordinador()) {
            algoritmo.anunciar(eleccionId, epoca);
            algoritmo.terminar();
            olvidarRegistro();
            return;
        }
        if (cambiandoEpoca) return;
        cambiandoEpoca = true;
        log.info("GANA_ELECCION N{}; solicita cambio de epoca", nodoId);
        hiloEpoca.execute(() -> {
            try {
                long nueva = transicion.ejecutar();
                enHilo(() -> completar(eleccionId, nueva));
            } catch (RuntimeException e) {
                enHilo(() -> fallar(e));
            }
        });
    }

    private void completar(UUID eleccionId, long nueva) {
        cambiandoEpoca = false;
        algoritmo.terminar();
        boolean superado = nueva < epoca || (nueva == epoca && lider != null && lider > nodoId && detector.vivo(lider));
        if (superado) {
            log.info("N{} no asume: ya existe la epoca {} con N{}", nodoId, epoca, lider);
            return;
        }
        adoptar(nodoId, nueva);
        algoritmo.anunciar(eleccionId, nueva);
    }

    private void fallar(RuntimeException e) {
        cambiandoEpoca = false;
        algoritmo.terminar();
        proximoIntento = monotono() + REINTENTO_MS;
        log.error("N{} no asume como coordinador: {}", nodoId, e.toString());
    }

    private void adoptar(int nuevo, long nuevaEpoca) {
        CoordinadorActual.Estado anterior = coordinador.actual();
        lider = nuevo;
        epoca = nuevaEpoca;
        coordinador.establecer(nuevo, nuevaEpoca);
        historial.addFirst(new Registro(motivo == null ? "ANUNCIO" : motivo, detectadoMs,
                System.currentTimeMillis(), nuevo, nuevaEpoca));
        while (historial.size() > MAX_HISTORIAL) historial.removeLast();
        olvidarRegistro();
        log.info("COORDINADOR_RECONOCIDO N{} epoca={} en N{}", nuevo, nuevaEpoca, nodoId);
        eventos.publishEvent(new CambioCoordinador(anterior, coordinador.actual()));
    }

    // ---- Consulta ----

    public EstadoEleccion estado() {
        Integer actual = lider;
        String rol = actual == null ? "SIN_COORDINADOR" : actual == nodoId ? "COORDINADOR" : "SEGUIDOR";
        List<Vecino> vecinos = nodos.stream().filter(n -> n != nodoId)
                .map(n -> new Vecino(n, detector.vivo(n), detector.haceMs(n))).toList();
        return new EstadoEleccion(nodoId, nombre, actual, epoca, rol, faseVisible, cambiandoEpoca,
                heartbeatMs, limiteMs, vecinos, List.copyOf(historial));
    }

    @PreDestroy
    public void cerrar() {
        hilo.shutdownNow();
        hiloEpoca.shutdownNow();
    }
}
