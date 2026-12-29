package ec.edu.inventario.ventas.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MapeadorEstadoVentaTest {
    @Test
    void traduceResultadosFinalesDeInventario() {
        var resultado = MapeadorEstadoVenta.mapear("LIBERADO", "CONFIRMADA", 4).orElseThrow();

        assertEquals("CONFIRMADA", resultado.estado());
        assertEquals(4, resultado.stockResultante());
        assertEquals("SIN_STOCK", MapeadorEstadoVenta.mapear("LIBERADO", "SIN_STOCK", 0)
                .orElseThrow().estado());
        assertEquals("NO_EXISTE", MapeadorEstadoVenta.mapear("LIBERADO", "NO_EXISTE", null)
                .orElseThrow().estado());
        assertEquals("PERMISO_INVALIDO", MapeadorEstadoVenta.mapear("LIBERADO", "PERMISO_INVALIDO", null)
                .orElseThrow().estado());
    }

    @Test
    void soloConsideraFinalesLosEstadosConocidos() {
        assertTrue(MapeadorEstadoVenta.mapear("PENDIENTE", "CONFIRMADA", 2).isEmpty());
        assertEquals("ERROR", MapeadorEstadoVenta.mapear("ERROR", null, null).orElseThrow().estado());
        assertEquals("ERROR", MapeadorEstadoVenta.mapear("LIBERADO", "ID_REUTILIZADO", null)
                .orElseThrow().estado());
    }
}
