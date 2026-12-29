package ec.edu.inventario.nodo.consenso.om1;

/**
 * Patrón Strategy: decide qué valor envía este nodo a cada destino.
 * Se cambia en caliente desde la API para simular un nodo bizantino.
 */
public enum Comportamiento {

    /** Nodo leal: envía siempre el valor real. */
    LEAL {
        @Override
        public int valorPara(int valorReal, int destino) {
            return valorReal;
        }
    },

    /** Nodo traidor: envía un valor distinto a cada destino. */
    TRAIDOR {
        @Override
        public int valorPara(int valorReal, int destino) {
            return valorReal + destino;
        }
    };

    public abstract int valorPara(int valorReal, int destino);
}