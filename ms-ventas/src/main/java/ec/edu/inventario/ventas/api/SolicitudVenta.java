package ec.edu.inventario.ventas.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

public record SolicitudVenta(
        @NotBlank(message = "productoId es obligatorio")
        @Pattern(regexp = "[A-Za-z0-9_-]{1,64}", message = "productoId invalido")
        String productoId,
        @NotBlank(message = "sucursalId es obligatorio")
        @Pattern(regexp = "[A-Za-z0-9_-]{1,64}", message = "sucursalId invalida")
        String sucursalId,
        @Min(value = 1, message = "cantidad debe ser mayor que cero")
        @Max(value = 1_000_000, message = "cantidad supera el maximo permitido")
        int cantidad,
        Integer nodo,
        UUID ventaId) {}
