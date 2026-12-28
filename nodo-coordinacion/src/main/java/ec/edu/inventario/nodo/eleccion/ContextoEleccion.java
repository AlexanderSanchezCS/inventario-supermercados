package ec.edu.inventario.nodo.eleccion;

import java.util.Map;
import java.util.SortedSet;
import java.util.UUID;

/** Lo que un algoritmo de elección necesita del nodo. Permite probarlo sin RabbitMQ. */
public interface ContextoEleccion {
    int nodoId();
    SortedSet<Integer> nodos();
    /** Verdadero si el detector ha recibido mensajes recientes del nodo. */
    boolean vivo(int nodo);
    /** Reloj monótono en milisegundos. */
    long ahora();
    void enviar(String tipo, int destino, UUID eleccionId, long epoca, Map<String, Object> datos);
    /** El algoritmo determinó que este nodo ganó; falta la transición de época. */
    void gane(UUID eleccionId);
}
