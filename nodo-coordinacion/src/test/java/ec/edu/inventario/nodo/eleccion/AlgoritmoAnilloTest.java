package ec.edu.inventario.nodo.eleccion;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AlgoritmoAnilloTest {
    private RedSimulada red() {
        return new RedSimulada(4, ctx -> new AlgoritmoAnillo(ctx, 5000));
    }

    @Test
    void circulaElCandidatoMayorSaltandoAlNodoCaido() {
        var red = red();
        red.nodo(4).caido = true;
        red.nodo(1).algoritmo.iniciar();
        red.entregar();
        for (int n = 1; n <= 3; n++) assertEquals(3, red.nodo(n).coordinador);
        assertEquals(5, red.contar("ELECTION"));
        assertEquals(3, red.contar("COORDINATOR"));
        assertTrue(red.enviados.stream().noneMatch(m -> m.destino() == 4));
    }

    @Test
    void eleccionesSimultaneasTienenUnSoloGanador() {
        var red = red();
        red.nodo(4).caido = true;
        for (int n = 1; n <= 3; n++) red.nodo(n).algoritmo.iniciar();
        red.entregar();
        assertEquals(1, red.red.values().stream().mapToInt(n -> n.victorias).sum());
        assertEquals(3, red.nodo(1).coordinador);
    }

    @Test
    void repiteLaVueltaSiSePierdeElMensaje() {
        var red = red();
        red.nodo(1).algoritmo.iniciar();
        red.cola.clear();
        red.avanzar(5000);
        assertEquals(4, red.nodo(1).coordinador);
    }

    @Test
    void unNodoSoloSeEligeASiMismo() {
        var red = red();
        for (int n = 2; n <= 4; n++) red.nodo(n).caido = true;
        red.nodo(1).algoritmo.iniciar();
        assertEquals(1, red.nodo(1).coordinador);
    }
}
