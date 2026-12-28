package ec.edu.inventario.nodo.coordinador;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** Coordinador reconocido por este nodo. Solo lo modifica el servicio de elección. */
@Component
@ConditionalOnExpression("'${cluster.election-algorithm}' != 'FIJO'")
public class CoordinadorDinamico implements CoordinadorActual {
    private record Vista(Estado estado, boolean disponible) {}
    private volatile Vista vista;

    public CoordinadorDinamico(@Value("${cluster.coordinator-id}") int inicial) {
        // La época 0 no coincide con ningún permiso: nada se atiende antes de elegir.
        vista = new Vista(new Estado(inicial, 0), false);
    }

    @Override public Estado actual() { return vista.estado(); }
    @Override public boolean disponible() { return vista.disponible(); }

    public void establecer(int nodoId, long epoca) {
        vista = new Vista(new Estado(nodoId, epoca), true);
    }

    /** Se perdió el coordinador; se conserva su época para rechazar anuncios viejos. */
    public void suspender() {
        vista = new Vista(vista.estado(), false);
    }
}
