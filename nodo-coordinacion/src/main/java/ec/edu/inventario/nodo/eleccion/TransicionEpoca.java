package ec.edu.inventario.nodo.eleccion;

/**
 * Paso previo a ejercer como coordinador: suspender escrituras y activar
 * una época nueva. Si ms-inventario no responde, el nodo no asume el cargo.
 */
public final class TransicionEpoca {
    private static final int INTENTOS = 5;
    private final ControlEscrituraClient control;
    private final int nodoId;
    private final String modo;

    public TransicionEpoca(ControlEscrituraClient control, int nodoId, String modo) {
        this.control = control;
        this.nodoId = nodoId;
        this.modo = modo;
    }

    /** Devuelve la época con la que este nodo puede ejercer. */
    public long ejecutar() {
        for (int i = 0; i < INTENTOS; i++) {
            ControlEscrituraClient.Estado actual = control.consultar().estado();
            if (!"CENTRALIZADO".equals(modo)) {
                // Ricart y Agrawala y el anillo de token no dependen del líder.
                // Cambiarles la época con trabajo activo los bloquearía.
                return actual.epoca();
            }
            if (!control.suspender(actual.epoca()).ok()) continue;
            ControlEscrituraClient.Respuesta activada = control.activar(actual.epoca(), nodoId, modo);
            if (activada.ok()) return activada.estado().epoca();
            // Otro nodo completó el cambio con la misma época esperada.
            if (activada.estado().coordinadorId() > nodoId) {
                throw new IllegalStateException("N" + activada.estado().coordinadorId()
                        + " ya activo la epoca " + activada.estado().epoca());
            }
        }
        throw new IllegalStateException("No se pudo activar una epoca nueva");
    }
}
