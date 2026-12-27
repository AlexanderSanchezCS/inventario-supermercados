package ec.edu.inventario.nodo.mensajeria;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RelojLogicoTest {
    @Test
    void incrementaEnEnvioYRespetaElRelojRemoto() {
        RelojLogico reloj = new RelojLogico();
        assertEquals(0L, reloj.actual());
        assertEquals(1L, reloj.envio());
        assertEquals(8L, reloj.recepcion(7L));
        assertEquals(9L, reloj.recepcion(2L));
        assertEquals(10L, reloj.envio());
    }
}
