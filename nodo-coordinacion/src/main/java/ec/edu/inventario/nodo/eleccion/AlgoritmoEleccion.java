package ec.edu.inventario.nodo.eleccion;

import ec.edu.inventario.nodo.mensajeria.Mensaje;
import java.util.UUID;

/**
 * Algoritmo de elección. Todas las llamadas llegan desde un único hilo,
 * por lo que las implementaciones no necesitan bloqueos.
 */
public interface AlgoritmoEleccion {
    String ELECTION = "ELECTION";
    String OK = "OK";
    String COORDINATOR = "COORDINATOR";

    /** Comienza una elección. No hace nada si este nodo ya participa en una. */
    void iniciar();
    /** Procesa ELECTION u OK. */
    void recibir(Mensaje mensaje);
    /** Reenvía el anuncio si la topología lo necesita. */
    void reenviarAnuncio(Mensaje anuncio);
    /** Difunde que este nodo es el coordinador de la época indicada. */
    void anunciar(UUID eleccionId, long epoca);
    /** Revisa los tiempos de espera. */
    void revisar();
    /** Termina la participación: ya hay coordinador o el cambio falló. */
    void terminar();
    boolean enCurso();
    String fase();
}
