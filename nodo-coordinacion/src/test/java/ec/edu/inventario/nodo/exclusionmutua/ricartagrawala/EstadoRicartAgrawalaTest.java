package ec.edu.inventario.nodo.exclusionmutua.ricartagrawala;

import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static ec.edu.inventario.nodo.exclusionmutua.ricartagrawala.EstadoRicartAgrawala.*;

class EstadoRicartAgrawalaTest {
    @Test
    void esperaRespuestaDeTodosLosOtrosNodosSinContarDuplicados() {
        var motor = new EstadoRicartAgrawala(1, Set.of(2, 3, 4));
        UUID op = UUID.randomUUID();
        assertFalse(motor.solicitar(op, 5));
        assertEquals(AccionRespuesta.ACEPTAR, motor.recibirRespuesta(op, 2));
        assertEquals(AccionRespuesta.IGNORAR, motor.recibirRespuesta(op, 2));
        assertEquals(AccionRespuesta.IGNORAR, motor.recibirRespuesta(UUID.randomUUID(), 3));
        assertEquals(AccionRespuesta.ACEPTAR, motor.recibirRespuesta(op, 3));
        assertEquals(Estado.SOLICITANDO, motor.estado());
        assertEquals(AccionRespuesta.ENTRAR, motor.recibirRespuesta(op, 4));
        assertEquals(Estado.EN_SECCION, motor.estado());
        assertEquals(AccionRespuesta.IGNORAR, motor.recibirRespuesta(op, 4));
        assertTrue(motor.liberar(op).isEmpty());
        assertEquals(Estado.LIBRE, motor.estado());
    }

    @Test
    void prioridadLamportYDesempatePorNodo() {
        var motor = new EstadoRicartAgrawala(2, Set.of(1, 3, 4));
        motor.solicitar(UUID.randomUUID(), 10);
        assertEquals(AccionSolicitud.RESPONDER,
                motor.recibirSolicitud(new Peticion(UUID.randomUUID(), 4, 9)));
        assertEquals(AccionSolicitud.DIFERIR,
                motor.recibirSolicitud(new Peticion(UUID.randomUUID(), 1, 11)));
        assertEquals(AccionSolicitud.RESPONDER,
                motor.recibirSolicitud(new Peticion(UUID.randomUUID(), 1, 10)));
        assertEquals(AccionSolicitud.DIFERIR,
                motor.recibirSolicitud(new Peticion(UUID.randomUUID(), 3, 10)));
    }

    @Test
    void difiereMientrasPoseeElPermisoYRespondeAlSalir() {
        var motor = new EstadoRicartAgrawala(1, Set.of(2));
        UUID op = UUID.randomUUID();
        motor.solicitar(op, 8);
        motor.recibirRespuesta(op, 2);
        var p = new Peticion(UUID.randomUUID(), 2, 3);
        assertEquals(AccionSolicitud.DIFERIR, motor.recibirSolicitud(p));
        assertEquals(AccionSolicitud.IGNORAR, motor.recibirSolicitud(p));
        assertEquals(java.util.List.of(p), motor.liberar(op));
        assertEquals(AccionSolicitud.IGNORAR, motor.recibirSolicitud(p));
        assertEquals(Estado.LIBRE, motor.estado());
    }

    @Test
    void nodoLibreRespondeInmediatamente() {
        var motor = new EstadoRicartAgrawala(2, Set.of(1, 3, 4));
        var p = new Peticion(UUID.randomUUID(), 1, 7);
        assertEquals(AccionSolicitud.RESPONDER, motor.recibirSolicitud(p));
        assertEquals(AccionSolicitud.IGNORAR, motor.recibirSolicitud(p));
    }
}
