package ec.edu.inventario.nodo.consenso.om1;

import ec.edu.inventario.nodo.coordinador.CoordinadorActual;
import ec.edu.inventario.nodo.exclusionmutua.centralizado.CentralizadoService;
import ec.edu.inventario.nodo.inventario.ResultadoVenta;
import ec.edu.inventario.nodo.inventario.SolicitudVenta;
import ec.edu.inventario.nodo.mensajeria.Mensaje;
import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Consenso bizantino OM(1) (Lamport, Shostak y Pease) para acordar un ajuste de inventario.
 *  1. El coordinador (comandante) envía ORDEN con el ajuste a cada teniente.
 *  2. Cada teniente reenvía (REENVIO) a los otros tenientes el valor que recibió.
 *  3. Cada teniente decide por mayoría entre los 3 valores que tiene.
 * Los mensajes llegan por MensajeriaService como @EventListener (algoritmo CONSENSO).
 */
@Service
public class OM1Service {
    private static final Logger log = LoggerFactory.getLogger(OM1Service.class);
    public static final String ALGORITMO = "CONSENSO";
    private static final Pattern RECURSO = Pattern.compile("[A-Za-z0-9_-]{1,64}:[A-Za-z0-9_-]{1,64}");

    private final MensajeriaService mensajes;
    private final CoordinadorActual coordinador;
    private final ObjectProvider<CentralizadoService> centralizadoProvider;
    private final Map<UUID, EstadoOM1> rondas = new ConcurrentHashMap<>();
    private volatile Comportamiento comportamiento = Comportamiento.LEAL;

    public OM1Service(MensajeriaService mensajes, CoordinadorActual coordinador,
                      ObjectProvider<CentralizadoService> centralizadoProvider) {
        this.mensajes = mensajes;
        this.coordinador = coordinador;
        this.centralizadoProvider = centralizadoProvider;
    }

    /** Lo llama el coordinador para proponer un ajuste (por ejemplo, -3 unidades por merma). */
    public EstadoOM1.Vista proponer(String recurso, int ajuste) {
        if (ajuste > -1 || ajuste < -1000) {
            throw new IllegalArgumentException("El ajuste debe ser una merma negativa entre -1 y -1000");
        }
        if (recurso == null || !RECURSO.matcher(recurso).matches()) {
            throw new IllegalArgumentException("Recurso invalido, use productoId:sucursalId");
        }
        if (!coordinador.disponible()) {
            throw new IllegalArgumentException("No hay coordinador elegido todavia; espere a que termine la eleccion");
        }
        CoordinadorActual.Estado actual = coordinador.actual();
        int yo = mensajes.nodoId();
        if (actual.nodoId() != yo) {
            throw new IllegalArgumentException("Solo el coordinador N" + actual.nodoId() + " propone ajustes");
        }
        UUID operacion = UUID.randomUUID();
        EstadoOM1 ronda = new EstadoOM1(operacion, recurso, yo, tenientes(yo).size());
        ronda.proponer(ajuste);
        rondas.put(operacion, ronda);
        for (int teniente : tenientes(yo)) {
            mensajes.enviar(ALGORITMO, "ORDEN", teniente, operacion, actual.epoca(), recurso,
                    Map.of("comandante", yo, "valor", comportamiento.valorPara(ajuste, teniente)));
        }
        log.info("OM1 N{} propone ajuste {} sobre {} op={} ({})", yo, ajuste, recurso, operacion, comportamiento);
        return ronda.vista();
    }

    @EventListener
    public synchronized void recibir(Mensaje m) {
        if (!ALGORITMO.equals(m.algoritmo()) || m.operacionId() == null
                || m.epoca() != coordinador.actual().epoca()
                || m.recurso() == null || !RECURSO.matcher(m.recurso()).matches()) {
            return;
        }
        int comandante = numero(m.datos().get("comandante"));
        int valor = numero(m.datos().get("valor"));
        int yo = mensajes.nodoId();
        if (!mensajes.nodos().contains(comandante)) {
            return;
        }

        if ("DECISION".equals(m.tipo())) {
            if (yo != comandante || !tenientes(comandante).contains(m.origen())) {
                return;
            }
            EstadoOM1 rondaComandante = rondas.get(m.operacionId());
            if (rondaComandante == null || !rondaComandante.vista().recurso().equals(m.recurso())) {
                return;
            }
            OptionalInt acuerdo = rondaComandante.registrarDecisionTeniente(m.origen(), valor);
            acuerdo.ifPresent(decision -> aplicarAcuerdo(rondaComandante, decision));
            return;
        }

        if (comandante == yo) {
            return;
        }
        EstadoOM1 ronda = rondas.computeIfAbsent(m.operacionId(),
                id -> new EstadoOM1(id, m.recurso(), comandante, tenientes(comandante).size()));
        Integer decisionAnterior = ronda.vista().decision();

        if ("ORDEN".equals(m.tipo()) && m.origen() == comandante) {
            if (ronda.registrar(m.origen(), valor)) {
                for (int otro : tenientes(comandante)) {
                    if (otro != yo) {
                        mensajes.enviar(ALGORITMO, "REENVIO", otro, m.operacionId(), m.epoca(), m.recurso(),
                                Map.of("comandante", comandante, "valor", comportamiento.valorPara(valor, otro)));
                    }
                }
            }
        } else if ("REENVIO".equals(m.tipo()) && m.origen() != comandante) {
            ronda.registrar(m.origen(), valor);
        }

        EstadoOM1.Vista vista = ronda.vista();
        if (vista.decision() != null) {
            if (decisionAnterior == null && ronda.marcarDecisionEnviada()) {
                try {
                    mensajes.enviar(ALGORITMO, "DECISION", comandante, m.operacionId(), m.epoca(), m.recurso(),
                            Map.of("comandante", comandante, "valor", vista.decision()));
                } catch (RuntimeException e) {
                    log.error("No se pudo enviar DECISION de N{} para la ronda {}", yo, m.operacionId(), e);
                }
            }
            log.info("OM1 N{} decide {} sobre {} op={} valores={}", yo, vista.decision(),
                    vista.recurso(), vista.operacionId(), vista.valoresRecibidos());
        }
    }

    private void aplicarAcuerdo(EstadoOM1 ronda, int valor) {
        if (valor == EstadoOM1.SIN_AJUSTE) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.NO_APLICA, null, null);
            log.info("OM1 op={} no aplica: los tenientes acordaron SIN_AJUSTE", ronda.vista().operacionId());
            return;
        }
        if (valor > -1 || valor < -1000) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.ERROR, null, null);
            log.error("OM1 op={} rechazó una decisión fuera del rango de mermas: {}",
                    ronda.vista().operacionId(), valor);
            return;
        }

        CentralizadoService servicio = centralizadoProvider.getIfAvailable();
        if (servicio == null) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.NO_APLICA, null, null);
            log.warn("OM1 op={} no aplica: CentralizadoService no está disponible", ronda.vista().operacionId());
            return;
        }

        EstadoOM1.Vista vista = ronda.vista();
        try {
            CentralizadoService.EstadoOperacion operacion = servicio.solicitarVenta(
                    new SolicitudVenta(vista.recurso(), vista.operacionId(), -valor, false));
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.PENDIENTE, operacion.operacionId(), null);
            log.info("OM1 op={} aplica merma {} por exclusión mutua op={}",
                    vista.operacionId(), valor, operacion.operacionId());
        } catch (RuntimeException e) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.ERROR, null, null);
            log.error("OM1 op={} no pudo solicitar la merma al inventario", vista.operacionId(), e);
        }
    }

    @Scheduled(fixedDelay = 250)
    public void actualizarAplicacionesPendientes() {
        CentralizadoService servicio = centralizadoProvider.getIfAvailable();
        if (servicio == null) {
            return;
        }
        for (EstadoOM1 ronda : rondas.values()) {
            EstadoOM1.Aplicacion aplicacion = ronda.vista().aplicacion();
            if (aplicacion.estado() != EstadoOM1.EstadoAplicacion.PENDIENTE
                    || aplicacion.operacionMutex() == null) {
                continue;
            }
            servicio.estado(aplicacion.operacionMutex()).ifPresent(operacion -> actualizarAplicacion(ronda, operacion));
        }
    }

    private void actualizarAplicacion(EstadoOM1 ronda, CentralizadoService.EstadoOperacion operacion) {
        if ("ERROR".equals(operacion.estado())) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.ERROR, operacion.operacionId(), null);
            return;
        }
        if (!"LIBERADO".equals(operacion.estado())) {
            return;
        }

        ResultadoVenta resultado = operacion.resultado();
        if (resultado == null) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.ERROR, operacion.operacionId(), null);
        } else if ("CONFIRMADA".equals(resultado.estado())) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.CONFIRMADA,
                    operacion.operacionId(), resultado.stockResultante());
        } else if ("SIN_STOCK".equals(resultado.estado())) {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.SIN_STOCK,
                    operacion.operacionId(), resultado.stockResultante());
        } else {
            ronda.actualizarAplicacion(EstadoOM1.EstadoAplicacion.ERROR,
                    operacion.operacionId(), resultado.stockResultante());
        }
    }

    public Optional<EstadoOM1.Vista> ronda(UUID operacion) {
        return Optional.ofNullable(rondas.get(operacion)).map(EstadoOM1::vista);
    }

    /** Simulación de fallo bizantino: este nodo empieza a mentir (o deja de hacerlo). */
    public Comportamiento cambiarComportamiento(boolean traidor) {
        comportamiento = traidor ? Comportamiento.TRAIDOR : Comportamiento.LEAL;
        log.warn("OM1 N{} ahora es {}", mensajes.nodoId(), comportamiento);
        return comportamiento;
    }

    public Comportamiento comportamiento() {
        return comportamiento;
    }

    private List<Integer> tenientes(int comandante) {
        return mensajes.nodos().stream().filter(n -> n != comandante).sorted().toList();
    }

    private static int numero(Object valor) {
        if (!(valor instanceof Number n)) {
            throw new IllegalArgumentException("Dato numerico ausente en mensaje de consenso");
        }
        return n.intValue();
    }
}