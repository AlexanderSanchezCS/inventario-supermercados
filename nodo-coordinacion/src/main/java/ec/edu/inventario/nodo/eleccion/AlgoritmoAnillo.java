package ec.edu.inventario.nodo.eleccion;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import java.util.Map;
import java.util.UUID;

/**
 * Elección por anillo (Chang y Roberts), en orden creciente de identificador.
 * Cada nodo reenvía el candidato mayor a su sucesor vivo. Quien recibe de
 * vuelta su propio identificador gana y hace circular COORDINATOR.
 * No es el anillo de token de exclusión mutua.
 */
public final class AlgoritmoAnillo implements AlgoritmoEleccion {
    enum Fase { INACTIVO, PARTICIPANTE, GANADOR }

    private final ContextoEleccion ctx;
    private final long esperaVueltaMs;
    private Fase fase = Fase.INACTIVO;
    private long limite;

    public AlgoritmoAnillo(ContextoEleccion ctx, long esperaVueltaMs) {
        this.ctx = ctx;
        this.esperaVueltaMs = esperaVueltaMs;
    }

    @Override
    public void iniciar() {
        if (fase != Fase.INACTIVO) return;
        proponer(UUID.randomUUID(), ctx.nodoId());
    }

    private void proponer(UUID id, int candidato) {
        int siguiente = sucesor();
        if (siguiente == ctx.nodoId()) { // No queda otro nodo vivo.
            ganar(id);
            return;
        }
        fase = Fase.PARTICIPANTE;
        limite = ctx.ahora() + esperaVueltaMs;
        ctx.enviar(ELECTION, siguiente, id, 0, Map.of("candidato", candidato));
    }

    /** Siguiente nodo vivo del anillo; el propio nodo si está solo. */
    int sucesor() {
        for (int n : ctx.nodos().tailSet(ctx.nodoId() + 1)) if (ctx.vivo(n)) return n;
        for (int n : ctx.nodos().headSet(ctx.nodoId())) if (ctx.vivo(n)) return n;
        return ctx.nodoId();
    }

    @Override
    public void recibir(Mensaje m) {
        if (!ELECTION.equals(m.tipo()) || !(m.datos().get("candidato") instanceof Number valor)) return;
        int candidato = valor.intValue();
        if (!ctx.nodos().contains(candidato) || fase == Fase.GANADOR) return;
        if (candidato == ctx.nodoId()) {
            // Ignora una vuelta atrasada de una elección que ya terminó.
            if (fase == Fase.PARTICIPANTE) ganar(m.operacionId());
        } else if (candidato > ctx.nodoId()) {
            proponer(m.operacionId(), candidato);
        } else if (fase == Fase.INACTIVO) {
            proponer(m.operacionId(), ctx.nodoId());
        }
        // Un candidato menor se descarta si este nodo ya propuso uno mayor.
    }

    @Override
    public void reenviarAnuncio(Mensaje m) {
        if (!(m.datos().get("coordinador") instanceof Number c) || c.intValue() == ctx.nodoId()) return;
        int siguiente = sucesor();
        if (siguiente != ctx.nodoId()) {
            ctx.enviar(COORDINATOR, siguiente, m.operacionId(), m.epoca(), m.datos());
        }
    }

    @Override
    public void anunciar(UUID id, long epoca) {
        int siguiente = sucesor();
        if (siguiente != ctx.nodoId()) {
            ctx.enviar(COORDINATOR, siguiente, id, epoca, Map.of("coordinador", ctx.nodoId()));
        }
    }

    @Override
    public void revisar() {
        if (fase == Fase.PARTICIPANTE && ctx.ahora() >= limite) {
            // El mensaje se perdió o el sucesor cayó: se intenta otra vuelta.
            fase = Fase.INACTIVO;
            iniciar();
        }
    }

    private void ganar(UUID id) {
        fase = Fase.GANADOR;
        ctx.gane(id);
    }

    @Override public void terminar() { fase = Fase.INACTIVO; }
    @Override public boolean enCurso() { return fase != Fase.INACTIVO; }
    @Override public String fase() { return fase.name(); }
}
