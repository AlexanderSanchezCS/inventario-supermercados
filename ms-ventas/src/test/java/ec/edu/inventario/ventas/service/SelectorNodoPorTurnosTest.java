package ec.edu.inventario.ventas.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SelectorNodoPorTurnosTest {
    @Test
    void recorreLosNodosDisponiblesPorTurnos() {
        SelectorNodoPorTurnos selector = new SelectorNodoPorTurnos(List.of(1, 2, 3), nodo -> true);

        assertEquals(1, selector.seleccionar());
        assertEquals(2, selector.seleccionar());
        assertEquals(3, selector.seleccionar());
        assertEquals(1, selector.seleccionar());
    }

    @Test
    void omiteNodosQueNoResponden() {
        Set<Integer> vivos = Set.of(1, 3);
        SelectorNodoPorTurnos selector = new SelectorNodoPorTurnos(List.of(1, 2, 3), vivos::contains);

        assertEquals(1, selector.seleccionar());
        assertEquals(3, selector.seleccionar());
        assertEquals(1, selector.seleccionar());
    }

    @Test
    void informaCuandoNoHayNodosVivos() {
        SelectorNodoPorTurnos selector = new SelectorNodoPorTurnos(List.of(1, 2), nodo -> false);

        assertThrows(NoNodosDisponiblesException.class, selector::seleccionar);
    }
}
