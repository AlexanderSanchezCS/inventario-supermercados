package ec.edu.inventario.nodo.eleccion;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class DetectorFallosTest {
    @Test
    void sospechaAlCumplirseElLimiteYSeRecupera() {
        var reloj = new AtomicLong();
        var detector = new DetectorFallos(1, 3000, reloj::get);
        assertTrue(detector.vivo(1));
        assertFalse(detector.vivo(4));
        detector.registrar(4);
        reloj.set(2999);
        assertTrue(detector.vivo(4));
        reloj.set(3000);
        assertFalse(detector.vivo(4));
        detector.registrar(4);
        assertTrue(detector.vivo(4));
    }
}
