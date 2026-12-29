package ec.edu.inventario.nodo.fallos;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * Descarta o retrasa mensajes entre nodos para los ensayos.
 * No crea mensajes ni interviene en las llamadas a ms-inventario, así que no
 * puede conceder permisos ni saltarse la validación de época.
 */
@Component
public class InyectorFallos {
    public enum Sentido { SALIDA, ENTRADA, AMBOS }
    public enum Accion { DESCARTAR, RETRASAR }

    /** Un campo null (origen, destino, algoritmo o tipo) coincide con cualquier valor. */
    public record Regla(UUID id, Accion accion, Sentido sentido, Integer origen, Integer destino,
                        String algoritmo, String tipo, double probabilidad, int retrasoMs) {
        boolean coincide(Sentido actual, Mensaje m) {
            return (sentido == Sentido.AMBOS || sentido == actual)
                    && (origen == null || origen == m.origen())
                    && (destino == null || destino == m.destino())
                    && (algoritmo == null || algoritmo.equals(m.algoritmo()))
                    && (tipo == null || tipo.equals(m.tipo()));
        }
    }

    public record Decision(boolean descartar, int retrasoMs) {
        static final Decision NINGUNA = new Decision(false, 0);
    }

    private final List<Regla> reglas = new CopyOnWriteArrayList<>();
    private final DoubleSupplier azar;

    public InyectorFallos() {
        this(() -> ThreadLocalRandom.current().nextDouble());
    }

    InyectorFallos(DoubleSupplier azar) {
        this.azar = azar;
    }

    public Regla agregar(Accion accion, Sentido sentido, Integer origen, Integer destino,
                         String algoritmo, String tipo, Double probabilidad, Integer retrasoMs) {
        if (accion == null) throw new IllegalArgumentException("Accion requerida: DESCARTAR o RETRASAR");
        double p = probabilidad == null ? 1 : probabilidad;
        if (!(p > 0 && p <= 1)) throw new IllegalArgumentException("Probabilidad mayor que 0 y hasta 1");
        int retraso = retrasoMs == null ? 0 : retrasoMs;
        if (accion == Accion.RETRASAR && (retraso < 1 || retraso > 60_000)) {
            throw new IllegalArgumentException("retrasoMs entre 1 y 60000");
        }
        // Un retraso se aplica una sola vez, al salir del nodo emisor.
        Sentido s = accion == Accion.RETRASAR ? Sentido.SALIDA : sentido == null ? Sentido.SALIDA : sentido;
        Regla regla = new Regla(UUID.randomUUID(), accion, s, origen, destino,
                vacioANull(algoritmo), vacioANull(tipo), p, accion == Accion.RETRASAR ? retraso : 0);
        reglas.add(regla);
        return regla;
    }

    /** Corta toda la comunicación del nodo con los demás; el proceso sigue activo. */
    public Regla aislar() {
        return agregar(Accion.DESCARTAR, Sentido.AMBOS, null, null, null, null, 1.0, 0);
    }

    private static String vacioANull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    public List<Regla> reglas() { return List.copyOf(reglas); }
    public boolean quitar(UUID id) { return reglas.removeIf(r -> r.id().equals(id)); }
    public void limpiar() { reglas.clear(); }

    public Decision evaluar(Sentido sentido, Mensaje m) {
        // El mensaje de un nodo a sí mismo no atraviesa ningún enlace.
        if (m.origen() == m.destino()) return Decision.NINGUNA;
        int retraso = 0;
        for (Regla r : reglas) {
            if (!r.coincide(sentido, m) || (r.probabilidad() < 1 && azar.getAsDouble() >= r.probabilidad())) continue;
            if (r.accion() == Accion.DESCARTAR) return new Decision(true, 0);
            retraso = Math.max(retraso, r.retrasoMs());
        }
        return retraso == 0 ? Decision.NINGUNA : new Decision(false, retraso);
    }
}
