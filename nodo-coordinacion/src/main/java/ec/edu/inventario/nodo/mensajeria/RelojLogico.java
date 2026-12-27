package ec.edu.inventario.nodo.mensajeria;

import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Reloj mínimo provisional, para comprobar el contrato de mensajes.
 * María podrá sustituirlo por su implementación de Lamport.
 */
@Component
public class RelojLogico {
    private final AtomicLong valor = new AtomicLong();

    public long envio() {
        return valor.incrementAndGet();
    }

    public long recepcion(long remoto) {
        return valor.updateAndGet(local -> Math.max(local, remoto) + 1);
    }

    public long actual() {
        return valor.get();
    }
}
