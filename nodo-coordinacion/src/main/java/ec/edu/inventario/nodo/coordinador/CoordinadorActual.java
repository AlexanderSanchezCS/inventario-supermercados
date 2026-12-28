package ec.edu.inventario.nodo.coordinador;

/** Punto de integración para elección de coordinador. */
public interface CoordinadorActual {
    record Estado(int nodoId, long epoca) {}
    Estado actual();
    /** Falso mientras no hay coordinador reconocido: no admitir operaciones nuevas. */
    default boolean disponible() { return true; }
}
