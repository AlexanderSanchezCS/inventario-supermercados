package ec.edu.inventario.ventas.service;

import java.util.List;
import java.util.function.IntPredicate;

/** Strategy: elige por turnos y omite nodos cuya API de identidad no responde. */
public class SelectorNodoPorTurnos implements SelectorNodo {
    private final List<Integer> nodos;
    private final IntPredicate disponible;
    private int turno;

    public SelectorNodoPorTurnos(List<Integer> nodos, IntPredicate disponible) {
        this.nodos = List.copyOf(nodos);
        this.disponible = disponible;
    }

    @Override
    public synchronized int seleccionar() {
        if (nodos.isEmpty()) throw new NoNodosDisponiblesException();
        int inicio = turno;
        for (int i = 0; i < nodos.size(); i++) {
            int indice = (inicio + i) % nodos.size();
            int nodo = nodos.get(indice);
            if (disponible.test(nodo)) {
                turno = (indice + 1) % nodos.size();
                return nodo;
            }
        }
        throw new NoNodosDisponiblesException();
    }
}
