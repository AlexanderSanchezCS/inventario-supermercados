package ec.edu.inventario.nodo.relojes;

import java.util.*;

/**
 * Cálculo puro del algoritmo de Berkeley, sin Spring ni mensajería.
 * Recibe la diferencia de cada nodo respecto al coordinador (el coordinador con 0),
 * descarta los relojes atípicos y calcula el ajuste de cada nodo.
 */
public final class CalculoBerkeley {

    /** Resultado de una ronda: diferencias usadas, descartados, promedio y ajuste por nodo. */
    public record Resultado(Map<Integer, Long> diferencias, Set<Integer> descartados,
                            long promedio, Map<Integer, Long> ajustes) {}

    private CalculoBerkeley() {}

    public static Resultado calcular(Map<Integer, Long> diferencias, long toleranciaMs) {
        if (diferencias == null || diferencias.isEmpty()) {
            throw new IllegalArgumentException("Se requiere al menos una diferencia");
        }
        if (toleranciaMs < 0) {
            throw new IllegalArgumentException("La tolerancia no puede ser negativa");
        }

        // Mediana inferior: siempre es un valor real de la lista, así que al menos
        // un reloj (el de la mediana) queda dentro de la tolerancia.
        List<Long> ordenadas = new ArrayList<>(diferencias.values());
        Collections.sort(ordenadas);
        long mediana = ordenadas.get((ordenadas.size() - 1) / 2);

        Set<Integer> descartados = new TreeSet<>();
        long suma = 0;
        int validos = 0;
        for (Map.Entry<Integer, Long> e : diferencias.entrySet()) {
            if (Math.abs(e.getValue() - mediana) > toleranciaMs) {
                descartados.add(e.getKey());
            } else {
                suma += e.getValue();
                validos++;
            }
        }
        long promedio = Math.round((double) suma / validos);

        // Todos reciben ajuste, incluso los descartados: así también se corrigen.
        Map<Integer, Long> ajustes = new TreeMap<>();
        diferencias.forEach((nodo, diferencia) -> ajustes.put(nodo, promedio - diferencia));

        return new Resultado(Collections.unmodifiableMap(new TreeMap<>(diferencias)),
                Collections.unmodifiableSet(descartados), promedio,
                Collections.unmodifiableMap(ajustes));
    }
}
