package ec.edu.inventario.nodo.relojes;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CalculoBerkeleyTest {
    @Test
    void promediaYAjustaATodosLosNodos() {
        // Desfases del compose con N4 como coordinador: N1=0, N2=300, N3=-200, N4=500.
        Map<Integer, Long> diferencias = Map.of(1, -500L, 2, -200L, 3, -700L, 4, 0L);
        CalculoBerkeley.Resultado r = CalculoBerkeley.calcular(diferencias, 1000L);

        assertEquals(Set.of(), r.descartados());
        assertEquals(-350L, r.promedio());
        assertEquals(Map.of(1, 150L, 2, -150L, 3, 350L, 4, -350L), r.ajustes());
    }

    @Test
    void descartaRelojAtipicoPeroTambienLoAjusta() {
        Map<Integer, Long> diferencias = Map.of(1, 100L, 2, -100L, 3, 5000L, 4, 0L);
        CalculoBerkeley.Resultado r = CalculoBerkeley.calcular(diferencias, 1000L);

        assertEquals(Set.of(3), r.descartados());
        assertEquals(0L, r.promedio());
        assertEquals(-5000L, r.ajustes().get(3));
        assertEquals(-100L, r.ajustes().get(1));
    }

    @Test
    void rechazaEntradasInvalidas() {
        assertThrows(IllegalArgumentException.class, () -> CalculoBerkeley.calcular(Map.of(), 1000L));
        assertThrows(IllegalArgumentException.class, () -> CalculoBerkeley.calcular(Map.of(1, 0L), -1L));
    }
}
