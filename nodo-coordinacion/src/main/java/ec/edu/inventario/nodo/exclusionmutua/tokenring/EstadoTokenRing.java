package ec.edu.inventario.nodo.exclusionmutua.tokenring;

import java.util.*;

/**
 * Estado del token de un único recurso en un proceso.
 * Cada salto tiene un número creciente. Solo el primer nodo del anillo
 * puede crear el token y una única vez por recurso durante el ensayo.
 */
public final class EstadoTokenRing {
    public record Token(UUID id, long salto) {}
    private final int nodo, indice;
    private final List<Integer> anillo;
    private UUID tokenId;
    private Token poseido;
    private UUID operacionActiva;
    private long ultimoSalto = -1;
    private boolean detenido;

    public EstadoTokenRing(int nodo, Set<Integer> miembros) {
        this.nodo = nodo;
        this.anillo = miembros.stream().sorted().toList();
        this.indice = anillo.indexOf(nodo);
        if (indice < 0 || anillo.size() < 2) {
            throw new IllegalArgumentException("Anillo necesita al menos dos miembros y el nodo local");
        }
    }

    public int primero() { return anillo.get(0); }
    public int siguiente() { return anillo.get((indice + 1) % anillo.size()); }
    public int anterior() { return anillo.get((indice + anillo.size() - 1) % anillo.size()); }

    public synchronized Token crear(UUID id) {
        if (nodo != primero() || tokenId != null || detenido || id == null) {
            throw new IllegalStateException("Solo el primer nodo puede crear un token una vez");
        }
        tokenId = id;
        ultimoSalto = 0;
        poseido = new Token(id, 0);
        return poseido;
    }

    /**
     * El token debe llegar del vecino anterior, con UUID consistente y
     * exactamente el salto esperado en este proceso. Reenvíos y tokens
     * antiguos se ignoran, nunca crean otro permiso.
     */
    public synchronized boolean recibir(int origen, Token token) {
        if (detenido || poseido != null || origen != anterior() || token == null
                || token.id() == null || token.salto() <= 0
                || (tokenId != null && !tokenId.equals(token.id()))) return false;

        if (nodo == primero() && tokenId == null) return false;
        long esperado = ultimoSalto < 0 ? indice : Math.addExact(ultimoSalto, anillo.size());
        if (token.salto() != esperado) return false;
        tokenId = token.id();
        ultimoSalto = token.salto();
        poseido = token;
        return true;
    }

    public synchronized void entrar(UUID operacionId) {
        if (poseido == null || operacionActiva != null || detenido || operacionId == null) {
            throw new IllegalStateException("Se necesita poseer el token para entrar");
        }
        operacionActiva = operacionId;
    }

    public synchronized void salir(UUID operacionId) {
        if (operacionId == null || !operacionId.equals(operacionActiva)) {
            throw new IllegalStateException("Solo la operacion titular puede salir");
        }
        operacionActiva = null;
    }

    /** Se renuncia al token local antes de publicar el siguiente salto. */
    public synchronized Token transferir() {
        if (poseido == null || operacionActiva != null || detenido) {
            throw new IllegalStateException("No se puede transferir token durante la seccion critica");
        }
        Token envio = new Token(poseido.id(), Math.addExact(poseido.salto(), 1));
        poseido = null;
        return envio;
    }

    /** Solo para finalizar un ensayo controlado desde el primer nodo. */
    public synchronized Token detener() {
        if (nodo != primero() || poseido == null || operacionActiva != null || detenido) {
            throw new IllegalStateException("Solo el primer nodo libre puede retirar el token");
        }
        Token retirado = poseido;
        poseido = null;
        detenido = true;
        return retirado;
    }

    public synchronized Optional<Token> tokenActual() { return Optional.ofNullable(poseido); }
    public synchronized UUID tokenId() { return tokenId; }
    public synchronized long ultimoSalto() { return ultimoSalto; }
    public synchronized boolean detenido() { return detenido; }
}
