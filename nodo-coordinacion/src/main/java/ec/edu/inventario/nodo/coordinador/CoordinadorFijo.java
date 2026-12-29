package ec.edu.inventario.nodo.coordinador;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Coordinador provisional de la prueba. No realiza elección ni fencing.
 * La configuración debe ser idéntica en todos los nodos.
 * Solo se activa con ELECTION_ALGORITHM=FIJO.
 */
@Component
@ConditionalOnProperty(name = "cluster.election-algorithm", havingValue = "FIJO")
public class CoordinadorFijo implements CoordinadorActual {
    private final Estado estado;
    public CoordinadorFijo(@Value("${cluster.coordinator-id}") int nodoId,
                           @Value("${cluster.epoch}") long epoca) {
        if (nodoId <= 0 || epoca <= 0) {
            throw new IllegalArgumentException("Coordinador o epoca invalida");
        }
        estado = new Estado(nodoId, epoca);
    }

    @Override
    public Estado actual() {
        return estado;
    }
}
