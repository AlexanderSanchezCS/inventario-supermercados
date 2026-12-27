package ec.edu.inventario.nodo.relojes;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Reloj físico virtual del nodo: hora del host más un desfase simulado.
 * Sirve para Cristian y Berkeley; no sustituye al reloj lógico de Lamport
 * ni interviene en las prioridades de exclusión mutua.
 */
@Component
public class RelojVirtual {
    private static final Logger log = LoggerFactory.getLogger(RelojVirtual.class);

    private final LongSupplier horaFisica;
    private final long desfaseInicial;
    private final AtomicLong desfase;

    @Autowired
    public RelojVirtual(@Value("${cluster.desfase-ms:0}") long desfaseInicial) {
        this(desfaseInicial, System::currentTimeMillis);
    }

    /** Solo para pruebas: permite fijar la hora física. */
    RelojVirtual(long desfaseInicial, LongSupplier horaFisica) {
        this.horaFisica = horaFisica;
        this.desfaseInicial = desfaseInicial;
        this.desfase = new AtomicLong(desfaseInicial);
    }

    /** Hora virtual en milisegundos: hora física + desfase actual. */
    public long ahora() {
        return horaFisica.getAsLong() + desfase.get();
    }

    public long desfase() {
        return desfase.get();
    }

    public long desfaseInicial() {
        return desfaseInicial;
    }

    /** Suma deltaMs al desfase (corrección de Cristian o Berkeley) y devuelve el nuevo desfase. */
    public long ajustar(long deltaMs) {
        long nuevo = desfase.addAndGet(deltaMs);
        log.info("RELOJ ajuste={} desfaseNuevo={}", deltaMs, nuevo);
        return nuevo;
    }
}
