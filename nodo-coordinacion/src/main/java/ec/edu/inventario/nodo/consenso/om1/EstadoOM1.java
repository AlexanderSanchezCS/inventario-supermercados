package ec.edu.inventario.nodo.consenso.om1;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Estado de una ronda de OM(1) en un nodo. No depende de Spring ni de RabbitMQ,
 * por eso se prueba con JUnit sin levantar el clúster.
 *
 * Con N = 4 nodos y f = 1 traidor se cumple N >= 3f + 1:
 * cada teniente recibe 1 valor del comandante + 2 reenvíos y decide por mayoría.
 */
public final class EstadoOM1 {

    /** Decisión por defecto cuando no hay mayoría (no se aplica ningún ajuste). */
    public static final int SIN_AJUSTE = 0;

    public enum EstadoAplicacion {
        NO_APLICA, PENDIENTE, CONFIRMADA, SIN_STOCK, ERROR
    }

    public record Aplicacion(EstadoAplicacion estado, UUID operacionMutex, Integer stockResultante) {}

    public record Vista(UUID operacionId, String recurso, int comandante,
                        Map<Integer, Integer> valoresRecibidos, Integer decision, Aplicacion aplicacion) {}

    private final UUID operacionId;
    private final String recurso;
    private final int comandante;
    private final int esperados;
    private final Map<Integer, Integer> valores = new TreeMap<>();
    private final Map<Integer, Integer> decisionesTenientes = new TreeMap<>();
    private Integer decision;
    private boolean decisionEnviada;
    private boolean decisionesTenientesResueltas;
    private Aplicacion aplicacion = new Aplicacion(EstadoAplicacion.NO_APLICA, null, null);

    /** esperados = número de tenientes (1 valor directo + reenvíos de los demás). */
    public EstadoOM1(UUID operacionId, String recurso, int comandante, int esperados) {
        this.operacionId = operacionId;
        this.recurso = recurso;
        this.comandante = comandante;
        this.esperados = esperados;
    }

    /** El comandante decide su propio valor. */
    public synchronized void proponer(int valor) {
        decision = valor;
        aplicacion = new Aplicacion(EstadoAplicacion.PENDIENTE, null, null);
    }

    /**
     * Registra el valor que llegó desde un nodo. Devuelve false si ya se tenía
     * (RabbitMQ puede reentregar). Al completar los valores esperados, decide.
     */
    public synchronized boolean registrar(int origen, int valor) {
        if (valores.putIfAbsent(origen, valor) != null) {
            return false;
        }
        if (decision == null && valores.size() == esperados) {
            decision = mayoria(valores.values());
        }
        return true;
    }

    /** Registra votos únicos de tenientes y devuelve el acuerdo una sola vez. */
    public synchronized OptionalInt registrarDecisionTeniente(int origen, int valor) {
        if (origen == comandante || decisionesTenientesResueltas || decisionesTenientes.size() >= esperados
                || decisionesTenientes.putIfAbsent(origen, valor) != null) {
            return OptionalInt.empty();
        }

        Map<Integer, Integer> conteo = new HashMap<>();
        decisionesTenientes.values().forEach(v -> conteo.merge(v, 1, Integer::sum));
        int mayoriaNecesaria = esperados / 2 + 1;
        for (Map.Entry<Integer, Integer> entrada : conteo.entrySet()) {
            if (entrada.getValue() >= mayoriaNecesaria) {
                decisionesTenientesResueltas = true;
                return OptionalInt.of(entrada.getKey());
            }
        }
        if (decisionesTenientes.size() == esperados) {
            decisionesTenientesResueltas = true;
            return OptionalInt.of(SIN_AJUSTE);
        }
        return OptionalInt.empty();
    }

    public synchronized boolean marcarDecisionEnviada() {
        if (decision == null || decisionEnviada) {
            return false;
        }
        decisionEnviada = true;
        return true;
    }

    public synchronized void actualizarAplicacion(EstadoAplicacion estado, UUID operacionMutex,
                                                    Integer stockResultante) {
        if (aplicacion.estado() == EstadoAplicacion.PENDIENTE) {
            aplicacion = new Aplicacion(estado, operacionMutex, stockResultante);
        }
    }

    public int comandante() {
        return comandante;
    }

    public synchronized Vista vista() {
        return new Vista(operacionId, recurso, comandante,
                Collections.unmodifiableMap(new TreeMap<>(valores)), decision, aplicacion);
    }

    /** Valor que aparece en más de la mitad de los votos; si no hay, SIN_AJUSTE. */
    public static int mayoria(Collection<Integer> votos) {
        Map<Integer, Integer> conteo = new HashMap<>();
        for (int v : votos) {
            conteo.merge(v, 1, Integer::sum);
        }
        return conteo.entrySet().stream()
                .filter(e -> e.getValue() > votos.size() / 2)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(SIN_AJUSTE);
    }
}