package ec.edu.inventario.nodo.eleccion;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import java.util.*;
import java.util.function.Function;

/** Cuatro nodos en memoria con reloj manual, para probar solo el algoritmo. */
final class RedSimulada {
    final class Nodo implements ContextoEleccion {
        final int id;
        AlgoritmoEleccion algoritmo;
        boolean caido;
        int coordinador;
        int victorias;

        Nodo(int id) { this.id = id; }
        @Override public int nodoId() { return id; }
        @Override public SortedSet<Integer> nodos() { return new TreeSet<>(red.keySet()); }
        @Override public boolean vivo(int n) { return !red.get(n).caido; }
        @Override public long ahora() { return reloj; }
        @Override public void enviar(String tipo, int destino, UUID op, long epoca, Map<String, Object> datos) {
            Mensaje m = new Mensaje(UUID.randomUUID(), op, "ELECCION", tipo, id, destino, 0, epoca, "", datos);
            enviados.add(m);
            cola.add(m);
        }
        @Override public void gane(UUID op) {
            victorias++;
            coordinador = id;
            algoritmo.anunciar(op, 2);
            algoritmo.terminar();
        }
    }

    final SortedMap<Integer, Nodo> red = new TreeMap<>();
    final Deque<Mensaje> cola = new ArrayDeque<>();
    final List<Mensaje> enviados = new ArrayList<>();
    long reloj;

    RedSimulada(int cantidad, Function<ContextoEleccion, AlgoritmoEleccion> fabrica) {
        for (int i = 1; i <= cantidad; i++) red.put(i, new Nodo(i));
        red.values().forEach(n -> n.algoritmo = fabrica.apply(n));
    }

    Nodo nodo(int id) { return red.get(id); }

    void entregar() {
        for (int pasos = 0; !cola.isEmpty(); pasos++) {
            if (pasos > 10_000) throw new AssertionError("Los mensajes no terminan");
            Mensaje m = cola.poll();
            Nodo n = red.get(m.destino());
            if (n.caido) continue;
            if (AlgoritmoEleccion.COORDINATOR.equals(m.tipo())) {
                n.coordinador = ((Number) m.datos().get("coordinador")).intValue();
                if (n.coordinador != n.id) {
                    n.algoritmo.terminar();
                    n.algoritmo.reenviarAnuncio(m);
                }
            } else {
                n.algoritmo.recibir(m);
            }
        }
    }

    void avanzar(long ms) {
        reloj += ms;
        red.values().stream().filter(n -> !n.caido).forEach(n -> n.algoritmo.revisar());
        entregar();
    }

    long contar(String tipo) {
        return enviados.stream().filter(m -> m.tipo().equals(tipo)).count();
    }
}
