package ec.edu.inventario.nodo.mensajeria;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/** Propiedades de Lamport que usan la mensajería y Ricart y Agrawala. */
class RelojLogicoCausalidadTest {

    /** Marca de un evento con el nodo que lo generó, para el orden total. */
    private record Marca(long lamport, int nodoId) {}

    /** Mismo criterio que EstadoRicartAgrawala: primero la marca, luego el nodo menor. */
    private static final Comparator<Marca> ORDEN_TOTAL =
            Comparator.comparingLong(Marca::lamport).thenComparingInt(Marca::nodoId);

    @Test
    void cadenaCausalEntreTresNodosRespetaLaCondicionDeReloj() {
        RelojLogico n1 = new RelojLogico();
        RelojLogico n2 = new RelojLogico();
        RelojLogico n3 = new RelojLogico();

        // N2 y N3 tienen eventos locales previos para que los relojes no vayan iguales.
        for (int i = 0; i < 5; i++) n2.envio();
        n3.envio();

        long envioN1 = n1.envio();              // a: N1 envía a N2
        long recepcionN2 = n2.recepcion(envioN1); // b: N2 recibe
        long envioN2 = n2.envio();              // c: N2 envía a N3
        long recepcionN3 = n3.recepcion(envioN2); // d: N3 recibe

        // Cada recepción es posterior a su envío.
        assertTrue(recepcionN2 > envioN1);
        assertTrue(recepcionN3 > envioN2);
        // a → b → c → d, por transitividad L(a) < L(d).
        assertTrue(envioN1 < recepcionN2 && recepcionN2 < envioN2 && envioN2 < recepcionN3);
        assertTrue(recepcionN3 > envioN1);
        assertEquals(List.of(1L, 6L, 7L, 8L), List.of(envioN1, recepcionN2, envioN2, recepcionN3));
    }

    @Test
    void eventosConcurrentesSeOrdenanDesempatandoPorNodo() {
        RelojLogico n1 = new RelojLogico();
        RelojLogico n2 = new RelojLogico();

        // N1 y N2 envían sin haberse comunicado: eventos concurrentes con la misma marca.
        Marca a = new Marca(n1.envio(), 1);
        Marca b = new Marca(n2.envio(), 2);
        assertEquals(a.lamport(), b.lamport());

        // La marca sola no decide el orden; el par (marca, nodoId) sí, y es igual en todos los nodos.
        List<Marca> vistaN2 = new ArrayList<>(List.of(b, a));
        List<Marca> vistaN1 = new ArrayList<>(List.of(a, b));
        vistaN2.sort(ORDEN_TOTAL);
        vistaN1.sort(ORDEN_TOTAL);
        assertEquals(List.of(a, b), vistaN2);
        assertEquals(vistaN1, vistaN2);

        // Si hay relación causal (N2 recibió a), la marca ya decide el orden sin desempate.
        Marca c = new Marca(n2.recepcion(a.lamport()), 2);
        assertTrue(ORDEN_TOTAL.compare(a, c) < 0);
        assertTrue(c.lamport() > a.lamport());
    }

    @Test
    void enviosConcurrentesProducenMarcasUnicas() throws Exception {
        final int hilos = 8, envios = 1000;
        RelojLogico reloj = new RelojLogico();
        Set<Long> marcas = ConcurrentHashMap.newKeySet();
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            List<Future<?>> tareas = new ArrayList<>();
            for (int h = 0; h < hilos; h++) {
                tareas.add(pool.submit(() -> {
                    salida.await(); // todos los hilos arrancan a la vez
                    for (int i = 0; i < envios; i++) {
                        assertTrue(marcas.add(reloj.envio()), "Marca repetida");
                    }
                    return null;
                }));
            }
            salida.countDown();
            for (Future<?> t : tareas) t.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(hilos * envios, marcas.size());
        assertEquals(hilos * envios, reloj.actual());
        assertEquals(1L, Collections.min(marcas));
        assertEquals((long) hilos * envios, Collections.max(marcas));
    }

    @Test
    void recepcionConMarcaRemotaMenorNoRetrocede() {
        RelojLogico reloj = new RelojLogico();
        for (int i = 0; i < 10; i++) reloj.envio();
        assertEquals(10L, reloj.actual());

        assertEquals(11L, reloj.recepcion(3L));  // remota menor: avanza en 1
        assertEquals(12L, reloj.recepcion(11L)); // remota igual a la local (11): avanza en 1
        assertEquals(13L, reloj.recepcion(0L));
        assertEquals(13L, reloj.actual());
    }
}
