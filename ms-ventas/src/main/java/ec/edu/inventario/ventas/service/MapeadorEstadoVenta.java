package ec.edu.inventario.ventas.service;

import java.util.Optional;
import java.util.Set;

public final class MapeadorEstadoVenta {
    private static final Set<String> ESTADOS_INVENTARIO = Set.of(
            "CONFIRMADA", "SIN_STOCK", "NO_EXISTE", "PERMISO_INVALIDO");

    public record ResultadoFinal(String estado, Integer stockResultante) {}

    private MapeadorEstadoVenta() {}

    public static Optional<ResultadoFinal> mapear(String estadoOperacion, String estadoResultado,
                                                   Integer stockResultante) {
        if ("ERROR".equals(estadoOperacion)) {
            return Optional.of(new ResultadoFinal("ERROR", null));
        }
        if (!"LIBERADO".equals(estadoOperacion)) return Optional.empty();
        String estado = ESTADOS_INVENTARIO.contains(estadoResultado) ? estadoResultado : "ERROR";
        return Optional.of(new ResultadoFinal(estado, stockResultante));
    }
}
