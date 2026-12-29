package ec.edu.inventario.ventas.service;

public class VentaNoEncontradaException extends RuntimeException {
    public VentaNoEncontradaException(String mensaje) {
        super(mensaje);
    }
}
