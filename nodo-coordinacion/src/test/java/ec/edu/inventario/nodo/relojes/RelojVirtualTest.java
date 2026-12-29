package ec.edu.inventario.nodo.relojes;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RelojVirtualTest {
    @Test
    void ahoraSumaElDesfaseALaHoraFisica() {
        RelojVirtual reloj = new RelojVirtual(300L, () -> 1_000L);
        assertEquals(1_300L, reloj.ahora());
    }

    @Test
    void ajustarCambiaElDesfaseSinCambiarElInicial() {
        RelojVirtual reloj = new RelojVirtual(500L, () -> 1_000L);
        assertEquals(380L, reloj.ajustar(-120L));
        assertEquals(380L, reloj.desfase());
        assertEquals(500L, reloj.desfaseInicial());
        assertEquals(1_380L, reloj.ahora());
    }
}
