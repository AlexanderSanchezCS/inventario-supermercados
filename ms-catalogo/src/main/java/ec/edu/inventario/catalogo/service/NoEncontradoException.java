package ec.edu.inventario.catalogo.service;

/** El producto o la sucursal no existe (se traduce a HTTP 404). */
public class NoEncontradoException extends RuntimeException {
    public NoEncontradoException(String mensaje) {
        super(mensaje);
    }
}
