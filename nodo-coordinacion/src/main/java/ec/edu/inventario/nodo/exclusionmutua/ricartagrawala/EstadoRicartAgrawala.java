package ec.edu.inventario.nodo.exclusionmutua.ricartagrawala;

import java.util.*;

/**
 * Máquina de estados de un nodo para un recurso. La prioridad de una
 * solicitud es fija durante toda la difusión: (marca Lamport, ID del nodo).
 * El servicio serializa, además, el cambio de estado y el envío de mensajes.
 */
public final class EstadoRicartAgrawala {
    public enum Estado { LIBRE, SOLICITANDO, EN_SECCION }
    public enum AccionSolicitud { RESPONDER, DIFERIR, IGNORAR }
    public enum AccionRespuesta { IGNORAR, ACEPTAR, ENTRAR }
    public record Peticion(UUID operacionId, int nodo, long prioridad) {}

    private final int nodo;
    private final Set<Integer> otros;
    private final Set<Integer> respuestas = new HashSet<>();
    private final Set<UUID> peticionesConocidas = new HashSet<>();
    private final Map<UUID, Peticion> diferidas = new LinkedHashMap<>();
    private Estado estado = Estado.LIBRE;
    private Peticion propia;

    public EstadoRicartAgrawala(int nodo, Set<Integer> otros) {
        this.nodo = nodo;
        this.otros = Set.copyOf(otros);
        if (otros.contains(nodo)) throw new IllegalArgumentException("Excluir nodo local");
    }

    /** Registra la petición local y devuelve true si no existen otros nodos. */
    public synchronized boolean solicitar(UUID id, long prioridad) {
        if (estado != Estado.LIBRE) throw new IllegalStateException("Recurso ocupado localmente");
        propia = new Peticion(id, nodo, prioridad);
        respuestas.clear();
        estado = otros.isEmpty() ? Estado.EN_SECCION : Estado.SOLICITANDO;
        return estado == Estado.EN_SECCION;
    }

    public synchronized AccionSolicitud recibirSolicitud(Peticion remota) {
        if (!otros.contains(remota.nodo()) || remota.operacionId() == null
                || remota.prioridad() <= 0 || !peticionesConocidas.add(remota.operacionId())) {
            return AccionSolicitud.IGNORAR;
        }
        if (estado == Estado.EN_SECCION ||
                (estado == Estado.SOLICITANDO && anterior(propia, remota))) {
            diferidas.put(remota.operacionId(), remota);
            return AccionSolicitud.DIFERIR;
        }
        return AccionSolicitud.RESPONDER;
    }

    public synchronized AccionRespuesta recibirRespuesta(UUID id, int origen) {
        if (estado != Estado.SOLICITANDO || !propia.operacionId().equals(id)
                || !otros.contains(origen) || !respuestas.add(origen)) {
            return AccionRespuesta.IGNORAR;
        }
        if (respuestas.size() == otros.size()) {
            estado = Estado.EN_SECCION;
            return AccionRespuesta.ENTRAR;
        }
        return AccionRespuesta.ACEPTAR;
    }

    /** No se transmite RELEASE: se envían los REPLY que estaban diferidos. */
    public synchronized List<Peticion> liberar(UUID id) {
        if (estado != Estado.EN_SECCION || !propia.operacionId().equals(id)) {
            throw new IllegalStateException("Solo puede liberar la operación titular");
        }
        estado = Estado.LIBRE;
        propia = null;
        respuestas.clear();
        var pendientes = List.copyOf(diferidas.values());
        diferidas.clear();
        return pendientes;
    }

    private static boolean anterior(Peticion a, Peticion b) {
        int cmp = Long.compare(a.prioridad(), b.prioridad());
        return cmp < 0 || (cmp == 0 && a.nodo() < b.nodo());
    }

    public synchronized Estado estado() {
        return estado;
    }
}
