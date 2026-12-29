package ec.edu.inventario.nodo.eleccion;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AlgoritmoBullyTest {
    private RedSimulada red() {
        return new RedSimulada(4, ctx -> new AlgoritmoBully(ctx, 1000, 5000));
    }

    @Test
    void peorCasoConCuatroNodosUsaOnceMensajes() {
        var red = red();
        red.nodo(4).caido = true;
        red.nodo(1).algoritmo.iniciar();
        red.entregar();
        red.avanzar(1000);
        for (int n = 1; n <= 3; n++) assertEquals(3, red.nodo(n).coordinador);
        assertEquals(6, red.contar("ELECTION"));
        assertEquals(3, red.contar("OK"));
        assertEquals(2, red.contar("COORDINATOR"));
    }

    @Test
    void mejorCasoUsaTresMensajes() {
        var red = red();
        red.nodo(4).caido = true;
        red.nodo(3).algoritmo.iniciar();
        red.entregar();
        red.avanzar(1000);
        assertEquals(3, red.enviados.size());
        assertEquals(3, red.nodo(1).coordinador);
    }

    @Test
    void eleccionesSimultaneasTienenUnSoloGanador() {
        var red = red();
        red.nodo(4).caido = true;
        for (int n = 1; n <= 3; n++) red.nodo(n).algoritmo.iniciar();
        red.entregar();
        red.avanzar(1000);
        assertEquals(1, red.red.values().stream().mapToInt(n -> n.victorias).sum());
        assertEquals(3, red.nodo(2).coordinador);
    }

    @Test
    void siElMayorCaeAntesDeAnunciarseSeRepiteLaEleccion() {
        var red = red();
        red.nodo(4).caido = true;
        red.nodo(2).algoritmo.iniciar();
        red.entregar(); // N3 ya respondió OK.
        red.nodo(3).caido = true;
        red.avanzar(1000);
        assertEquals(0, red.nodo(2).coordinador);
        red.avanzar(4000);
        red.avanzar(1000);
        assertEquals(2, red.nodo(2).coordinador);
        assertEquals(2, red.nodo(1).coordinador);
    }

    @Test
    void ignoraUnOkDeOtraEleccion() {
        var red = red();
        red.nodo(4).caido = true;
        red.nodo(3).algoritmo.iniciar();
        red.entregar();
        red.nodo(3).algoritmo.recibir(new ec.edu.inventario.nodo.mensajeria.Mensaje(java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), "ELECCION", "OK", 4, 3, 0, 0, "", java.util.Map.of()));
        red.avanzar(1000);
        assertEquals(3, red.nodo(3).coordinador);
    }
}
