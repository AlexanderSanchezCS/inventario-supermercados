package ec.edu.inventario.nodo.consenso.om1;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Comandante N4, tenientes N1, N2 y N3. */
class EstadoOM1Test {

    private static EstadoOM1 teniente() {
        return new EstadoOM1(UUID.randomUUID(), "SKU-001:S1", 4, 3);
    }

    private static EstadoOM1 comandante() {
        EstadoOM1 ronda = new EstadoOM1(UUID.randomUUID(), "SKU-001:S1", 4, 3);
        ronda.proponer(-3);
        return ronda;
    }

    @Test
    void todosLealesDecidenElValorDelComandante() {
        EstadoOM1 n1 = teniente();
        n1.registrar(4, -3);   // ORDEN de N4
        n1.registrar(2, -3);   // REENVIO de N2
        assertNull(n1.vista().decision());
        n1.registrar(3, -3);   // REENVIO de N3
        assertEquals(-3, n1.vista().decision());
    }

    @Test
    void tenienteTraidorNoCambiaLaDecision() {
        EstadoOM1 n1 = teniente();
        n1.registrar(4, -3);
        n1.registrar(2, Comportamiento.TRAIDOR.valorPara(-3, 1));  // N2 miente
        n1.registrar(3, -3);
        assertEquals(-3, n1.vista().decision());
    }

    @Test
    void comandanteTraidorTodosLosLealesAcuerdanLoMismo() {
        int a1 = Comportamiento.TRAIDOR.valorPara(-3, 1);
        int a2 = Comportamiento.TRAIDOR.valorPara(-3, 2);
        int a3 = Comportamiento.TRAIDOR.valorPara(-3, 3);
        List<EstadoOM1> tenientes = List.of(teniente(), teniente(), teniente());
        for (EstadoOM1 t : tenientes) {
            t.registrar(1, a1);
            t.registrar(2, a2);
            t.registrar(3, a3);
        }
        assertEquals(EstadoOM1.SIN_AJUSTE, tenientes.get(0).vista().decision());
        assertTrue(tenientes.stream().allMatch(t ->
                t.vista().decision().equals(tenientes.get(0).vista().decision())));
    }

    @Test
    void ignoraReentregasDeRabbitMQ() {
        EstadoOM1 n1 = teniente();
        assertTrue(n1.registrar(4, -3));
        assertFalse(n1.registrar(4, 99));
        assertEquals(-3, n1.vista().valoresRecibidos().get(4));
    }

    @Test
    void dosDecisionesIgualesProducenAcuerdoAplicable() {
        EstadoOM1 ronda = comandante();
        assertTrue(ronda.registrarDecisionTeniente(1, -3).isEmpty());
        assertEquals(OptionalInt.of(-3), ronda.registrarDecisionTeniente(2, -3));
    }

    @Test
    void decisionesCeroNoProducenUnaMerma() {
        EstadoOM1 ronda = comandante();
        ronda.registrarDecisionTeniente(1, EstadoOM1.SIN_AJUSTE);
        assertEquals(OptionalInt.of(EstadoOM1.SIN_AJUSTE),
                ronda.registrarDecisionTeniente(2, EstadoOM1.SIN_AJUSTE));
    }

    @Test
    void decisionesRepetidasNoCuentanComoVotosAdicionalesNiAplicanDosVeces() {
        EstadoOM1 ronda = comandante();
        assertTrue(ronda.registrarDecisionTeniente(1, -3).isEmpty());
        assertTrue(ronda.registrarDecisionTeniente(1, -3).isEmpty());
        assertEquals(OptionalInt.of(-3), ronda.registrarDecisionTeniente(2, -3));
        assertTrue(ronda.registrarDecisionTeniente(3, -3).isEmpty());
    }
}