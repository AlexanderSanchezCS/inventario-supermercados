package ec.edu.inventario.nodo.relojes;

import ec.edu.inventario.nodo.coordinador.CoordinadorActual;
import ec.edu.inventario.nodo.mensajeria.Mensaje;
import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Algoritmo de Berkeley sobre el reloj físico virtual.
 * El coordinador consulta la hora de los demás nodos (CLOCK_POLL / CLOCK_REPLY),
 * calcula el promedio con CalculoBerkeley y envía a cada nodo su ajuste (ADJUST).
 * No modifica el reloj lógico de Lamport.
 */
@Service
public class BerkeleyService {
    private static final Logger log = LoggerFactory.getLogger(BerkeleyService.class);
    public static final String ALGORITMO = "RELOJES";
    private static final int MAX_AJUSTES_RECORDADOS = 1000;

    /** Resultado visible de la última ronda completada. */
    public record UltimaRonda(UUID operacionId, int coordinador, long epoca,
                              Map<Integer, Long> diferencias, Set<Integer> descartados,
                              long promedio, Map<Integer, Long> ajustes, Set<Integer> sinRespuesta,
                              int mensajes, long duracionMs,
                              Map<Integer, Long> desfasesAntes, Map<Integer, Long> desfasesDespues) {}

    /** Estado interno de una ronda en curso (solo existe en el coordinador). */
    private static final class Ronda {
        final UUID id = UUID.randomUUID();
        final long epoca;
        final Map<Integer, Long> envios = new ConcurrentHashMap<>();
        final Map<Integer, Long> diferencias = new ConcurrentHashMap<>();
        final Map<Integer, Long> desfasesAntes = new ConcurrentHashMap<>();
        final CountDownLatch pendientes;
        boolean cerrada;

        Ronda(long epoca, int esperados) {
            this.epoca = epoca;
            this.pendientes = new CountDownLatch(esperados);
        }
    }

    private final MensajeriaService mensajes;
    private final CoordinadorActual coordinador;
    private final RelojVirtual reloj;
    private final long esperaMs;
    private final long toleranciaMs;

    private final ReentrantLock enCurso = new ReentrantLock();
    private final AtomicReference<Ronda> activa = new AtomicReference<>();
    private final AtomicReference<UltimaRonda> ultima = new AtomicReference<>();
    // ADJUST ya aplicados: los mensajes pueden reentregarse y no deben aplicarse dos veces.
    private final Set<UUID> ajustesAplicados = Collections.newSetFromMap(
            Collections.synchronizedMap(new LinkedHashMap<>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, Boolean> mayor) {
                    return size() > MAX_AJUSTES_RECORDADOS;
                }
            }));

    public BerkeleyService(MensajeriaService mensajes, CoordinadorActual coordinador, RelojVirtual reloj,
                           @Value("${cluster.berkeley-espera-ms:2000}") long esperaMs,
                           @Value("${cluster.berkeley-tolerancia-ms:1000}") long toleranciaMs) {
        if (esperaMs <= 0 || toleranciaMs < 0) {
            throw new IllegalArgumentException("Espera o tolerancia de Berkeley invalida");
        }
        this.mensajes = mensajes;
        this.coordinador = coordinador;
        this.reloj = reloj;
        this.esperaMs = esperaMs;
        this.toleranciaMs = toleranciaMs;
    }

    public boolean esCoordinador() {
        return mensajes.nodoId() == coordinador.actual().nodoId();
    }

    public int coordinadorActual() {
        return coordinador.actual().nodoId();
    }

    public Optional<UltimaRonda> ultimaRonda() {
        return Optional.ofNullable(ultima.get());
    }

    /** Ronda automática: en los nodos que no son coordinador no hace nada. */
    @Scheduled(initialDelayString = "${cluster.berkeley-intervalo-ms:15000}",
               fixedDelayString = "${cluster.berkeley-intervalo-ms:15000}")
    public void rondaAutomatica() {
        if (!esCoordinador()) return;
        try {
            sincronizar();
        } catch (IllegalStateException e) {
            log.info("BERKELEY ronda automatica omitida: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.error("BERKELEY ronda automatica fallida", e);
        }
    }

    /**
     * Ejecuta una ronda completa. Se llama desde el hilo de @Scheduled o desde HTTP,
     * nunca desde el consumidor de RabbitMQ: la espera de respuestas lo bloquearía.
     */
    public UltimaRonda sincronizar() {
        CoordinadorActual.Estado lider = coordinador.actual();
        if (mensajes.nodoId() != lider.nodoId()) {
            throw new IllegalStateException("Solo el coordinador N" + lider.nodoId() + " inicia rondas");
        }
        if (!enCurso.tryLock()) {
            throw new IllegalStateException("Ya hay una ronda de Berkeley en curso");
        }
        try {
            return ejecutarRonda(lider);
        } finally {
            enCurso.unlock();
        }
    }

    private UltimaRonda ejecutarRonda(CoordinadorActual.Estado lider) {
        long inicio = System.nanoTime();
        int yo = mensajes.nodoId();
        List<Integer> otros = mensajes.nodos().stream().filter(n -> n != yo).sorted().toList();
        Ronda ronda = new Ronda(lider.epoca(), otros.size());
        activa.set(ronda);
        int enviados = 0;

        log.info("BERKELEY inicio ronda={} coordinador=N{} epoca={} horaVirtual={}",
                ronda.id, yo, lider.epoca(), reloj.ahora());
        for (int destino : otros) {
            // La hora de envío se registra antes de enviar: la respuesta podría llegar enseguida.
            ronda.envios.put(destino, reloj.ahora());
            try {
                mensajes.enviar(ALGORITMO, "CLOCK_POLL", destino, ronda.id, lider.epoca(), "", Map.of());
                enviados++;
            } catch (RuntimeException e) {
                ronda.envios.remove(destino);
                ronda.pendientes.countDown();
                log.warn("BERKELEY ronda={} no se pudo consultar a N{}: {}", ronda.id, destino, e.getMessage());
            }
        }

        try {
            if (!ronda.pendientes.await(esperaMs, TimeUnit.MILLISECONDS)) {
                log.warn("BERKELEY ronda={} tiempo de espera agotado ({} ms)", ronda.id, esperaMs);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        // Cerrar la ronda: las respuestas que lleguen después se ignoran.
        Map<Integer, Long> diferencias;
        Map<Integer, Long> desfasesAntes;
        synchronized (ronda) {
            ronda.cerrada = true;
            activa.compareAndSet(ronda, null);
            diferencias = new TreeMap<>(ronda.diferencias);
            desfasesAntes = new TreeMap<>(ronda.desfasesAntes);
        }
        int respuestas = diferencias.size();
        Set<Integer> sinRespuesta = new TreeSet<>(otros);
        sinRespuesta.removeAll(diferencias.keySet());

        // El coordinador participa con diferencia 0 respecto a sí mismo.
        diferencias.put(yo, 0L);
        desfasesAntes.put(yo, reloj.desfase());
        CalculoBerkeley.Resultado r = CalculoBerkeley.calcular(diferencias, toleranciaMs);

        log.info("BERKELEY ronda={} diferencias={} descartados={} promedio={} ajustes={} sinRespuesta={}",
                ronda.id, r.diferencias(), r.descartados(), r.promedio(), r.ajustes(), sinRespuesta);

        reloj.ajustar(r.ajustes().get(yo));
        for (Map.Entry<Integer, Long> e : r.ajustes().entrySet()) {
            if (e.getKey() == yo) continue;
            try {
                mensajes.enviar(ALGORITMO, "ADJUST", e.getKey(), ronda.id, lider.epoca(), "",
                        Map.of("ajusteMs", e.getValue()));
                enviados++;
            } catch (RuntimeException ex) {
                log.warn("BERKELEY ronda={} no se pudo enviar ADJUST a N{}: {}",
                        ronda.id, e.getKey(), ex.getMessage());
            }
        }

        // Desfase esperado después de aplicar el ajuste (dato de diagnóstico de la simulación).
        Map<Integer, Long> desfasesDespues = new TreeMap<>();
        desfasesAntes.forEach((nodo, antes) -> desfasesDespues.put(nodo, antes + r.ajustes().get(nodo)));

        long duracionMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio);
        UltimaRonda resultado = new UltimaRonda(ronda.id, yo, lider.epoca(), r.diferencias(),
                r.descartados(), r.promedio(), r.ajustes(), Collections.unmodifiableSet(sinRespuesta),
                enviados + respuestas, duracionMs,
                Collections.unmodifiableMap(desfasesAntes), Collections.unmodifiableMap(desfasesDespues));
        ultima.set(resultado);
        log.info("BERKELEY fin ronda={} mensajes={} duracionMs={} desfasesAntes={} desfasesDespues={}",
                ronda.id, resultado.mensajes(), duracionMs, desfasesAntes, desfasesDespues);
        return resultado;
    }

    @EventListener
    public void recibir(Mensaje mensaje) {
        if (!ALGORITMO.equals(mensaje.algoritmo()) || mensaje.operacionId() == null) {
            return;
        }
        switch (mensaje.tipo()) {
            case "CLOCK_POLL" -> responderConsulta(mensaje);
            case "CLOCK_REPLY" -> registrarRespuesta(mensaje);
            case "ADJUST" -> aplicarAjuste(mensaje);
            default -> log.warn("Tipo de mensaje de relojes desconocido: {}", mensaje.tipo());
        }
    }

    private boolean delCoordinadorVigente(Mensaje mensaje) {
        CoordinadorActual.Estado lider = coordinador.actual();
        return mensaje.origen() == lider.nodoId() && mensaje.epoca() == lider.epoca();
    }

    private void responderConsulta(Mensaje mensaje) {
        if (!delCoordinadorVigente(mensaje)) {
            log.warn("BERKELEY CLOCK_POLL descartado: N{} epoca={} no es el coordinador vigente",
                    mensaje.origen(), mensaje.epoca());
            return;
        }
        // desfaseMs solo se usa para mostrar el antes/después; el algoritmo usa horaVirtualMs.
        mensajes.enviar(ALGORITMO, "CLOCK_REPLY", mensaje.origen(), mensaje.operacionId(),
                mensaje.epoca(), "", Map.of("horaVirtualMs", reloj.ahora(), "desfaseMs", reloj.desfase()));
    }

    private void registrarRespuesta(Mensaje mensaje) {
        long recepcion = reloj.ahora();
        Ronda ronda = activa.get();
        if (ronda == null || !ronda.id.equals(mensaje.operacionId())) {
            log.info("BERKELEY CLOCK_REPLY ignorado de N{}: ronda {} desconocida o cerrada",
                    mensaje.origen(), mensaje.operacionId());
            return;
        }
        Map<String, Object> datos = mensaje.datos();
        if (mensaje.epoca() != ronda.epoca || datos == null
                || !(datos.get("horaVirtualMs") instanceof Number horaRemota)) {
            log.warn("BERKELEY CLOCK_REPLY invalido de N{} ronda={}", mensaje.origen(), ronda.id);
            return;
        }
        synchronized (ronda) {
            Long envio = ronda.envios.get(mensaje.origen());
            if (ronda.cerrada || envio == null || ronda.diferencias.containsKey(mensaje.origen())) {
                return; // ronda cerrada, nodo no consultado o respuesta repetida
            }
            long rtt = recepcion - envio;
            long estimada = horaRemota.longValue() + rtt / 2;
            long diferencia = estimada - recepcion;
            ronda.diferencias.put(mensaje.origen(), diferencia);
            if (datos.get("desfaseMs") instanceof Number desfaseRemoto) {
                ronda.desfasesAntes.put(mensaje.origen(), desfaseRemoto.longValue());
            }
            ronda.pendientes.countDown();
            log.info("BERKELEY CLOCK_REPLY N{} ronda={} horaRemota={} rtt={} diferencia={}",
                    mensaje.origen(), ronda.id, horaRemota.longValue(), rtt, diferencia);
        }
    }

    private void aplicarAjuste(Mensaje mensaje) {
        if (!delCoordinadorVigente(mensaje)) {
            log.warn("BERKELEY ADJUST descartado: N{} epoca={} no es el coordinador vigente",
                    mensaje.origen(), mensaje.epoca());
            return;
        }
        Map<String, Object> datos = mensaje.datos();
        if (datos == null || !(datos.get("ajusteMs") instanceof Number ajuste)) {
            log.warn("BERKELEY ADJUST sin ajusteMs ronda={}", mensaje.operacionId());
            return;
        }
        if (!ajustesAplicados.add(mensaje.operacionId())) {
            log.info("BERKELEY ADJUST repetido ignorado ronda={}", mensaje.operacionId());
            return;
        }
        long nuevo = reloj.ajustar(ajuste.longValue());
        log.info("BERKELEY ADJUST aplicado ronda={} ajuste={} desfaseNuevo={}",
                mensaje.operacionId(), ajuste.longValue(), nuevo);
    }
}
