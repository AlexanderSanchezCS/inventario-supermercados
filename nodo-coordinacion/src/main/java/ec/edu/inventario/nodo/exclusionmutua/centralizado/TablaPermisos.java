package ec.edu.inventario.nodo.exclusionmutua.centralizado;

import java.util.*;

/**
 * Estado del servidor centralizado.
 * Cada recurso tiene un único titular y una cola FIFO.
 * No se libera un permiso por timeout ni se acepta RELEASE de otro titular.
 */
public final class TablaPermisos {
    public record Solicitud(UUID operacionId, int nodo, String recurso, long epoca) {}
    public record Evento(long secuencia, String tipo, UUID operacionId,
                         int nodo, String recurso, long epoca) {}

    private static final class Recurso {
        Solicitud titular;
        final Deque<Solicitud> pendientes = new ArrayDeque<>();
    }

    private final Map<String, Recurso> recursos = new HashMap<>();
    // Conserva IDs procesados incluso después de liberar el permiso.
    private final Map<UUID, Solicitud> conocidas = new HashMap<>();
    private final List<Evento> eventos = new ArrayList<>();
    private long secuencia;
    private long epoca;

    public synchronized Optional<Solicitud> solicitar(Solicitud solicitud) {
        if (solicitud.epoca() < epoca) return Optional.empty();
        if (solicitud.epoca() > epoca) {
            // Los titulares y las colas de una época anterior no se reutilizan.
            // Se conserva la auditoría.
            recursos.clear();
            conocidas.clear();
            epoca = solicitud.epoca();
        }
        if (conocidas.putIfAbsent(solicitud.operacionId(), solicitud) != null) {
            return Optional.empty();
        }
        registrar("REQUEST", solicitud);
        Recurso recurso = recursos.computeIfAbsent(solicitud.recurso(), k -> new Recurso());
        recurso.pendientes.addLast(solicitud);
        return otorgarSiguiente(recurso);
    }

    public synchronized Optional<Solicitud> liberar(Solicitud solicitud) {
        Recurso recurso = recursos.get(solicitud.recurso());
        if (recurso == null || !solicitud.equals(recurso.titular)) {
            return Optional.empty();
        }
        registrar("RELEASE", solicitud);
        recurso.titular = null;
        return otorgarSiguiente(recurso);
    }

    private Optional<Solicitud> otorgarSiguiente(Recurso recurso) {
        if (recurso.titular != null || recurso.pendientes.isEmpty()) {
            return Optional.empty();
        }
        recurso.titular = recurso.pendientes.removeFirst();
        registrar("GRANT", recurso.titular);
        return Optional.of(recurso.titular);
    }

    private void registrar(String tipo, Solicitud s) {
        eventos.add(new Evento(++secuencia, tipo, s.operacionId(), s.nodo(),
                s.recurso(), s.epoca()));
    }

    public synchronized List<Evento> auditoria(String recurso) {
        return eventos.stream().filter(e -> e.recurso().equals(recurso)).toList();
    }
}
