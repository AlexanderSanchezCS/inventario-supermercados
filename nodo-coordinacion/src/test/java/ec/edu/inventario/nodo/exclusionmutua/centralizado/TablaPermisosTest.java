package ec.edu.inventario.nodo.exclusionmutua.centralizado;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class TablaPermisosTest {
    private TablaPermisos.Solicitud solicitud(int nodo, String recurso) {
        return new TablaPermisos.Solicitud(UUID.randomUUID(), nodo, recurso, 1);
    }

    @Test
    void colaFifoYUnSoloTitular() {
        var tabla = new TablaPermisos();
        var a = solicitud(1, "SKU-001:S1");
        var b = solicitud(2, "SKU-001:S1");
        var c = solicitud(3, "SKU-001:S1");
        assertEquals(a, tabla.solicitar(a).orElseThrow());
        assertTrue(tabla.solicitar(b).isEmpty());
        assertTrue(tabla.solicitar(c).isEmpty());
        assertEquals(b, tabla.liberar(a).orElseThrow());
        assertEquals(c, tabla.liberar(b).orElseThrow());
        assertTrue(tabla.liberar(c).isEmpty());
        assertEquals(9, tabla.auditoria("SKU-001:S1").size());
    }

    @Test
    void rechazaDuplicadosYReleaseDeOtroNodo() {
        var tabla = new TablaPermisos();
        var a = solicitud(1, "SKU-001:S1");
        var b = solicitud(2, "SKU-001:S1");
        tabla.solicitar(a);
        assertTrue(tabla.solicitar(a).isEmpty());
        tabla.solicitar(b);
        var falso = new TablaPermisos.Solicitud(a.operacionId(), 3, a.recurso(), a.epoca());
        assertTrue(tabla.liberar(falso).isEmpty());
        assertEquals(b, tabla.liberar(a).orElseThrow());
        assertTrue(tabla.liberar(a).isEmpty());
        assertTrue(tabla.solicitar(a).isEmpty());
    }

    @Test
    void recursosDistintosNoSeBloquean() {
        var tabla = new TablaPermisos();
        var a = solicitud(1, "SKU-001:S1");
        var b = solicitud(2, "SKU-001:S2");
        assertEquals(a, tabla.solicitar(a).orElseThrow());
        assertEquals(b, tabla.solicitar(b).orElseThrow());
    }

    @Test
    void unaEpocaNuevaDescartaTitularesYColasAnteriores() {
        var tabla = new TablaPermisos();
        var a = solicitud(1, "SKU-001:S1");
        var b = solicitud(2, "SKU-001:S1");
        tabla.solicitar(a);
        assertTrue(tabla.solicitar(b).isEmpty());
        // La misma operación pendiente vuelve a pedir permiso con la época 2.
        var b2 = new TablaPermisos.Solicitud(b.operacionId(), 2, b.recurso(), 2);
        assertEquals(b2, tabla.solicitar(b2).orElseThrow());
        assertTrue(tabla.liberar(a).isEmpty());
        assertTrue(tabla.solicitar(solicitud(3, "SKU-001:S1")).isEmpty());
        assertTrue(tabla.liberar(b2).isEmpty());
    }
}
