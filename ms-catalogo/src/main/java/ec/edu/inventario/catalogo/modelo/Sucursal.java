package ec.edu.inventario.catalogo.modelo;

/** Sucursal del supermercado. sucursalId es el mismo que usa ms-inventario (p. ej. S1). */
public record Sucursal(String sucursalId, String nombre, String ciudad, boolean activa) {}
