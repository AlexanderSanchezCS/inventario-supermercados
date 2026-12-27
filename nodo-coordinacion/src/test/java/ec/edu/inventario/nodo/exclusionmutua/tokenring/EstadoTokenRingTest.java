package ec.edu.inventario.nodo.exclusionmutua.tokenring;

import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class EstadoTokenRingTest {
    private final Set<Integer> NODOS = Set.of(1, 2, 3, 4);

    @Test
    void unicoCreadorYUnicoToken() {
        var n1 = new EstadoTokenRing(1, NODOS);
        var n2 = new EstadoTokenRing(2, NODOS);
        UUID id = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> n2.crear(id));
        assertEquals(0L, n1.crear(id).salto());
        assertThrows(IllegalStateException.class, () -> n1.crear(UUID.randomUUID()));
    }

    @Test
    void circulaEnOrdenDelAnilloYRechazaDuplicados() {
        var n1 = new EstadoTokenRing(1, NODOS);
        var n2 = new EstadoTokenRing(2, NODOS);
        var n3 = new EstadoTokenRing(3, NODOS);
        var n4 = new EstadoTokenRing(4, NODOS);
        n1.crear(UUID.randomUUID());
        var salto1 = n1.transferir();
        assertTrue(n1.tokenActual().isEmpty());
        assertFalse(n2.recibir(4, salto1));
        assertTrue(n2.recibir(1, salto1));
        assertFalse(n2.recibir(1, salto1));
        var salto2 = n2.transferir();
        assertTrue(n3.recibir(2, salto2));
        assertFalse(n2.recibir(1, salto1));
        assertTrue(n4.recibir(3, n3.transferir()));
        assertTrue(n1.recibir(4, n4.transferir()));
        assertEquals(4L, n1.ultimoSalto());
        assertTrue(n1.tokenActual().isPresent());
    }

    @Test
    void noTransfiereMientrasEjecutaSeccionCritica() {
        var n1 = new EstadoTokenRing(1, NODOS);
        var n2 = new EstadoTokenRing(2, NODOS);
        UUID op = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> n2.entrar(op));
        n1.crear(UUID.randomUUID());
        n1.entrar(op);
        assertThrows(IllegalStateException.class, n1::transferir);
        assertThrows(IllegalStateException.class, n1::detener);
        assertThrows(IllegalStateException.class, () -> n1.salir(UUID.randomUUID()));
        n1.salir(op);
        assertEquals(1L, n1.transferir().salto());
    }

    @Test
    void retiroControladoImpideRecrearElToken() {
        var n1 = new EstadoTokenRing(1, NODOS);
        var id = UUID.randomUUID();
        n1.crear(id);
        assertEquals(id, n1.detener().id());
        assertTrue(n1.detenido());
        assertThrows(IllegalStateException.class, () -> n1.crear(UUID.randomUUID()));
    }
}
