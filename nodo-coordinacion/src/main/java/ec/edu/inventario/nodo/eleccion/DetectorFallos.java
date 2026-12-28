package ec.edu.inventario.nodo.eleccion;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Sospecha de un nodo si no se reciben mensajes suyos durante el límite. */
public final class DetectorFallos {
    private final int nodoId;
    private final long limiteMs;
    private final LongSupplier reloj;
    private final Map<Integer, Long> ultimo = new ConcurrentHashMap<>();

    public DetectorFallos(int nodoId, long limiteMs, LongSupplier reloj) {
        if (limiteMs <= 0) throw new IllegalArgumentException("Limite de heartbeat invalido");
        this.nodoId = nodoId;
        this.limiteMs = limiteMs;
        this.reloj = reloj;
    }

    public void registrar(int nodo) {
        ultimo.put(nodo, reloj.getAsLong());
    }

    public boolean vivo(int nodo) {
        if (nodo == nodoId) return true;
        Long hace = haceMs(nodo);
        return hace != null && hace < limiteMs;
    }

    /** Milisegundos desde el último mensaje, o null si nunca se recibió uno. */
    public Long haceMs(int nodo) {
        Long t = ultimo.get(nodo);
        return t == null ? null : Math.max(0, reloj.getAsLong() - t);
    }
}
