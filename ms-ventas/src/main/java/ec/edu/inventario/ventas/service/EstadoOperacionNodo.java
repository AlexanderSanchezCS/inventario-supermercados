package ec.edu.inventario.ventas.service;

import java.util.UUID;

public record EstadoOperacionNodo(UUID operacionId, String estado, Resultado resultado) {
    public record Resultado(String estado, Integer stockResultante) {}
}
