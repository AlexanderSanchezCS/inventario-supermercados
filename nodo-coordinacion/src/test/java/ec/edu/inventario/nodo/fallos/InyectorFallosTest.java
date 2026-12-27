package ec.edu.inventario.nodo.fallos;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.UUID;
import static ec.edu.inventario.nodo.fallos.InyectorFallos.Accion.*;
import static ec.edu.inventario.nodo.fallos.InyectorFallos.Sentido.*;
import static org.junit.jupiter.api.Assertions.*;

class InyectorFallosTest {
    private Mensaje mensaje(String tipo, int origen, int destino) {
        return new Mensaje(UUID.randomUUID(), UUID.randomUUID(), "ELECCION", tipo, origen, destino, 1, 1, "", Map.of());
    }

    @Test
    void descartaSoloLoQueCoincide() {
        var fallos = new InyectorFallos();
        var regla = fallos.agregar(DESCARTAR, SALIDA, null, 1, null, "HEARTBEAT", null, null);
        assertTrue(fallos.evaluar(SALIDA, mensaje("HEARTBEAT", 4, 1)).descartar());
        assertFalse(fallos.evaluar(SALIDA, mensaje("HEARTBEAT", 4, 2)).descartar());
        assertFalse(fallos.evaluar(SALIDA, mensaje("ELECTION", 4, 1)).descartar());
        assertFalse(fallos.evaluar(ENTRADA, mensaje("HEARTBEAT", 4, 1)).descartar());
        assertTrue(fallos.quitar(regla.id()));
        assertFalse(fallos.evaluar(SALIDA, mensaje("HEARTBEAT", 4, 1)).descartar());
    }

    @Test
    void aislarCortaAmbosSentidosPeroNoElMensajePropio() {
        var fallos = new InyectorFallos();
        fallos.aislar();
        assertTrue(fallos.evaluar(SALIDA, mensaje("GRANT", 4, 1)).descartar());
        assertTrue(fallos.evaluar(ENTRADA, mensaje("REQUEST", 1, 4)).descartar());
        assertFalse(fallos.evaluar(SALIDA, mensaje("REQUEST", 4, 4)).descartar());
    }

    @Test
    void elRetrasoSeAplicaUnaVezYRespetaLaProbabilidad() {
        var valores = new double[]{0.9, 0.1};
        var i = new int[1];
        var fallos = new InyectorFallos(() -> valores[i[0]++]);
        fallos.agregar(RETRASAR, AMBOS, null, null, null, null, 0.5, 800);
        assertEquals(0, fallos.evaluar(SALIDA, mensaje("OK", 3, 1)).retrasoMs());
        assertEquals(800, fallos.evaluar(SALIDA, mensaje("OK", 3, 1)).retrasoMs());
        assertEquals(0, fallos.evaluar(ENTRADA, mensaje("OK", 3, 1)).retrasoMs());
    }

    @Test
    void rechazaReglasInvalidas() {
        var fallos = new InyectorFallos();
        assertThrows(IllegalArgumentException.class, () -> fallos.agregar(null, SALIDA, null, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> fallos.agregar(RETRASAR, SALIDA, null, null, null, null, null, 0));
        assertThrows(IllegalArgumentException.class, () -> fallos.agregar(DESCARTAR, SALIDA, null, null, null, null, 1.5, null));
    }
}
