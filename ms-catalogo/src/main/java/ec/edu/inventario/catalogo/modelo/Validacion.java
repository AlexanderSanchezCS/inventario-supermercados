package ec.edu.inventario.catalogo.modelo;

/**
 * Respuesta de /validar: indica si un par producto-sucursal puede venderse.
 * recurso es la clave productoId:sucursalId que usan los nodos de coordinación (solo si es válido).
 */
public record Validacion(String productoId, String sucursalId,
                         boolean productoExiste, boolean productoActivo,
                         boolean sucursalExiste, boolean sucursalActiva,
                         boolean valido, String recurso, String motivo) {}
