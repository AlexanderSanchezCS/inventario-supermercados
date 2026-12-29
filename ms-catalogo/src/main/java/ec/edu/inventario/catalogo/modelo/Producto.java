package ec.edu.inventario.catalogo.modelo;

import java.math.BigDecimal;

/** Producto del catálogo. productoId es el mismo que usa ms-inventario (p. ej. SKU-001). */
public record Producto(String productoId, String nombre, String categoria, BigDecimal precio, boolean activo) {}
