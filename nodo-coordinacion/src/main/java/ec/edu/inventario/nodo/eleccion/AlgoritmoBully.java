package ec.edu.inventario.nodo.eleccion;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import java.util.Map;
import java.util.UUID;

/**
 * Algoritmo del Grandulón (Bully).
 * 1. El nodo que sospecha envía ELECTION a los de identificador mayor.
 * 2. Un nodo mayor responde OK y continúa la elección por su cuenta.
 * 3. Si nadie responde antes del límite, el nodo gana y envía COORDINATOR.
 */
public final class AlgoritmoBully implements AlgoritmoEleccion {
    enum Fase { INACTIVO, ESPERANDO_OK, ESPERANDO_COORDINADOR, GANADOR }

    private final ContextoEleccion ctx;
    private final long esperaOkMs;
    private final long esperaCoordinadorMs;
    private Fase fase = Fase.INACTIVO;
    private UUID eleccionId;
    private long limite;

    public AlgoritmoBully(ContextoEleccion ctx, long esperaOkMs, long esperaCoordinadorMs) {
        this.ctx = ctx;
        this.esperaOkMs = esperaOkMs;
        this.esperaCoordinadorMs = esperaCoordinadorMs;
    }

    @Override
    public void iniciar() {
        if (fase != Fase.INACTIVO) return;
        eleccionId = UUID.randomUUID();
        var mayores = ctx.nodos().tailSet(ctx.nodoId() + 1);
        if (mayores.isEmpty()) {
            ganar();
            return;
        }
        fase = Fase.ESPERANDO_OK;
        limite = ctx.ahora() + esperaOkMs;
        for (int mayor : mayores) {
            ctx.enviar(ELECTION, mayor, eleccionId, 0, Map.of());
        }
    }

    @Override
    public void recibir(Mensaje m) {
        if (ELECTION.equals(m.tipo())) {
            if (m.origen() >= ctx.nodoId()) return; // Solo consulta un nodo menor.
            ctx.enviar(OK, m.origen(), m.operacionId(), 0, Map.of());
            // Un coordinador vivo vuelve a ganar de inmediato y repite su
            // anuncio; no se crea una época nueva por una sospecha falsa.
            iniciar();
        } else if (OK.equals(m.tipo()) && fase == Fase.ESPERANDO_OK
                && m.origen() > ctx.nodoId() && m.operacionId().equals(eleccionId)) {
            fase = Fase.ESPERANDO_COORDINADOR;
            limite = ctx.ahora() + esperaCoordinadorMs;
        }
    }

    @Override
    public void reenviarAnuncio(Mensaje anuncio) {
        // El ganador avisa directamente a cada nodo.
    }

    @Override
    public void anunciar(UUID id, long epoca) {
        for (int menor : ctx.nodos().headSet(ctx.nodoId())) {
            ctx.enviar(COORDINATOR, menor, id, epoca, Map.of("coordinador", ctx.nodoId()));
        }
    }

    @Override
    public void revisar() {
        if (ctx.ahora() < limite) return;
        if (fase == Fase.ESPERANDO_OK) {
            ganar();
        } else if (fase == Fase.ESPERANDO_COORDINADOR) {
            // El nodo mayor respondió, pero cayó antes de anunciarse.
            fase = Fase.INACTIVO;
            iniciar();
        }
    }

    private void ganar() {
        fase = Fase.GANADOR;
        ctx.gane(eleccionId);
    }

    @Override public void terminar() { fase = Fase.INACTIVO; }
    @Override public boolean enCurso() { return fase != Fase.INACTIVO; }
    @Override public String fase() { return fase.name(); }
}
