package ec.edu.inventario.nodo.mensajeria;

import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Reloj lógico de Lamport de este proceso.
 *
 * <p>Reglas:
 * <ol>
 *   <li>Evento local o envío: {@code L = L + 1}; la marca viaja en {@code Mensaje.lamport}
 *       ({@link #envio()}).</li>
 *   <li>Recepción de un mensaje con marca {@code t}: {@code L = max(L, t) + 1}, antes de
 *       entregar el mensaje al manejador ({@link #recepcion(long)}).</li>
 * </ol>
 *
 * <p>Con esto se cumple la condición de reloj: si a → b (a ocurre antes que b), entonces
 * {@code L(a) < L(b)}. Lo contrario no es cierto: dos eventos concurrentes pueden tener la
 * misma marca; para un orden total se desempata por (marca, nodoId), como en Ricart y Agrawala.
 *
 * <p>Las operaciones son atómicas ({@link AtomicLong}): cada evento recibe una marca única
 * y el reloj nunca retrocede, aunque lo usen varios hilos. Es independiente del reloj físico
 * virtual ({@code relojes.RelojVirtual}) usado por Berkeley.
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
