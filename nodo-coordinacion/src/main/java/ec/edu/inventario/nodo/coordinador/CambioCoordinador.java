package ec.edu.inventario.nodo.coordinador;

/** Evento local: el nodo reconoció un coordinador o una época nuevos. */
public record CambioCoordinador(CoordinadorActual.Estado anterior, CoordinadorActual.Estado actual) {}
