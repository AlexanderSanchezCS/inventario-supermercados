package ec.edu.inventario.stock.service;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/** Autoridad persistente de época de escritura. No es un algoritmo de elección. */
@Service
@DependsOnDatabaseInitialization
public class ControlEscrituraService {
    private static final Logger log = LoggerFactory.getLogger(ControlEscrituraService.class);
    private static final Set<String> MODOS = Set.of("CENTRALIZADO", "RICART_AGRAWALA", "TOKEN_RING");
    private final JdbcTemplate jdbc;
    private final long inicialEpoca;
    private final int inicialCoordinador;
    private final String inicialAlgoritmo;
    private final Set<Integer> nodos;

    public record Estado(long epoca, int coordinadorId, String algoritmo, boolean habilitada) {}

    public ControlEscrituraService(JdbcTemplate jdbc,
                                   @Value("${cluster.epoch}") long inicialEpoca,
                                   @Value("${cluster.coordinator-id}") int inicialCoordinador,
                                   @Value("${cluster.mutex-algorithm}") String inicialAlgoritmo,
                                   @Value("${cluster.nodes}") String miembros) {
        this.jdbc = jdbc;
        this.inicialEpoca = inicialEpoca;
        this.inicialCoordinador = inicialCoordinador;
        this.inicialAlgoritmo = inicialAlgoritmo;
        this.nodos = Arrays.stream(miembros.split(",")).map(String::trim)
                .map(Integer::parseInt).collect(Collectors.toUnmodifiableSet());
    }

    @PostConstruct
    void inicializar() {
        validar(inicialEpoca, inicialCoordinador, inicialAlgoritmo);
        // Usar configuración solo al crear por primera vez, jamás para
        // retroceder o sustituir la época duradera de una base existente.
        jdbc.update("""
                INSERT INTO control_escritura(id, epoca, coordinador_id, algoritmo, habilitada)
                VALUES (1, ?, ?, ?, true) ON CONFLICT (id) DO NOTHING
                """, inicialEpoca, inicialCoordinador, inicialAlgoritmo);
        log.info("Control de escritura persistente: {}", estado());
    }

    public Estado estado() {
        return leer("");
    }

    private Estado leer(String bloqueo) {
        return jdbc.queryForObject("""
                SELECT epoca, coordinador_id, algoritmo, habilitada
                FROM control_escritura WHERE id=1
                """ + bloqueo, (rs, i) -> new Estado(rs.getLong("epoca"),
                rs.getInt("coordinador_id"), rs.getString("algoritmo"), rs.getBoolean("habilitada")));
    }

    /**
     * Debe invocarse dentro de la transacción de descuento.
     * El bloqueo compartido permanece hasta commit/rollback de esa venta,
     * mientras que la suspensión y el cambio de época toman FOR UPDATE.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Estado bloquearDuranteVenta() {
        return leer(" FOR SHARE");
    }

    @Transactional
    public Estado suspender(long epocaEsperada) {
        Estado actual = leer(" FOR UPDATE");
        exigirEpoca(actual, epocaEsperada);
        if (!actual.habilitada()) return actual;
        jdbc.update("""
                UPDATE control_escritura SET habilitada=false, actualizada_en=CURRENT_TIMESTAMP
                WHERE id=1
                """);
        log.info("ESCRITURAS_SUSPENDIDAS epoca={}", actual.epoca());
        return new Estado(actual.epoca(), actual.coordinadorId(), actual.algoritmo(), false);
    }

    @Transactional
    public Estado activar(long epocaEsperada, int coordinador, String algoritmo) {
        validar(epocaEsperada, coordinador, algoritmo);
        Estado actual = leer(" FOR UPDATE");
        exigirEpoca(actual, epocaEsperada);
        if (actual.habilitada()) {
            throw new IllegalStateException("Suspender las escrituras y completar transición segura antes de activar");
        }
        long siguiente = Math.addExact(actual.epoca(), 1);
        jdbc.update("""
                UPDATE control_escritura SET epoca=?, coordinador_id=?, algoritmo=?,
                    habilitada=true, actualizada_en=CURRENT_TIMESTAMP WHERE id=1
                """, siguiente, coordinador, algoritmo);
        Estado nuevo = new Estado(siguiente, coordinador, algoritmo, true);
        log.info("NUEVA_EPOCA_PERSISTENTE {}", nuevo);
        return nuevo;
    }

    private void exigirEpoca(Estado actual, long esperada) {
        if (esperada != actual.epoca()) throw new IllegalStateException("Epoca esperada obsoleta: actual=" + actual.epoca());
    }

    private void validar(long epoca, int coordinador, String algoritmo) {
        if (epoca <= 0 || !nodos.contains(coordinador) || algoritmo == null || !MODOS.contains(algoritmo)) {
            throw new IllegalArgumentException("Epoca, coordinador o modo invalido");
        }
    }
}
