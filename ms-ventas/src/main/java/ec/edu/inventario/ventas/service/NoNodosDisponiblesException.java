package ec.edu.inventario.ventas.service;

public class NoNodosDisponiblesException extends RuntimeException {
    public NoNodosDisponiblesException() {
        super("No hay nodos de coordinacion disponibles");
    }
}
