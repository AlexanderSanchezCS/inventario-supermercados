package ec.edu.inventario.ventas.service;

import ec.edu.inventario.ventas.api.SolicitudVenta;
import ec.edu.inventario.ventas.modelo.Venta;
import ec.edu.inventario.ventas.repositorio.VentaRepositorio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Service
public class VentasService {
    private static final Logger log = LoggerFactory.getLogger(VentasService.class);
    private static final long ESPERA_MAXIMA_NS = TimeUnit.SECONDS.toNanos(10);
    private static final long INTERVALO_CONSULTA_MS = 100;
    private static final int LOTE_PENDIENTES = 50;

    private final VentaRepositorio repositorio;
    private final ClienteNodos clientes;
    private final SelectorNodo selector;
    private final java.util.Set<UUID> procesando = ConcurrentHashMap.newKeySet();

    public VentasService(VentaRepositorio repositorio, ClienteNodos clientes, SelectorNodo selector) {
        this.repositorio = repositorio;
        this.clientes = clientes;
        this.selector = selector;
    }

    public Venta registrar(SolicitudVenta solicitud) {
        UUID ventaId = solicitud.ventaId() == null ? UUID.randomUUID() : solicitud.ventaId();
        var existente = repositorio.buscar(ventaId);
        if (existente.isPresent()) return existente.get();

        int nodo = solicitud.nodo() == null ? selector.seleccionar() : solicitud.nodo();
        if (!clientes.configurado(nodo)) throw new IllegalArgumentException("Nodo no configurado: " + nodo);

        Venta pendiente = new Venta(ventaId, solicitud.productoId(), solicitud.sucursalId(),
                solicitud.cantidad(), nodo, null, "PENDIENTE", null, OffsetDateTime.now(), null);
        if (!repositorio.registrarPendiente(pendiente)) {
            return repositorio.buscar(ventaId).orElseThrow(() ->
                    new IllegalStateException("No se pudo recuperar la venta registrada: " + ventaId));
        }

        if (!procesando.add(ventaId)) return consultar(ventaId);
        try {
            return procesar(repositorio.buscar(ventaId).orElse(pendiente), true);
        } finally {
            procesando.remove(ventaId);
        }
    }

    public List<Venta> listar(int limite) {
        return repositorio.listar(limite);
    }

    public Venta consultar(UUID ventaId) {
        return repositorio.buscar(ventaId).orElseThrow(() ->
                new VentaNoEncontradaException("Venta inexistente: " + ventaId));
    }

    @Scheduled(fixedDelay = 1000)
    public void resolverPendientes() {
        for (Venta venta : repositorio.pendientes(LOTE_PENDIENTES)) {
            if (!procesando.add(venta.ventaId())) continue;
            try {
                procesar(venta, false);
            } finally {
                procesando.remove(venta.ventaId());
            }
        }
    }

    private Venta procesar(Venta venta, boolean esperarResultado) {
        long limite = System.nanoTime() + ESPERA_MAXIMA_NS;
        UUID operacionId = venta.operacionId();
        try {
            if (operacionId == null) {
                EstadoOperacionNodo creada = clientes.solicitar(venta.nodoOrigen(), venta.ventaId(),
                        venta.productoId() + ":" + venta.sucursalId(), venta.cantidad());
                if (creada == null || creada.operacionId() == null) {
                    throw new IllegalStateException("El nodo no devolvio operacionId para la venta " + venta.ventaId());
                }
                operacionId = creada.operacionId();
                repositorio.guardarOperacion(venta.ventaId(), operacionId);
            }

            do {
                EstadoOperacionNodo estado;
                try {
                    estado = clientes.consultar(venta.nodoOrigen(), operacionId);
                } catch (HttpClientErrorException.NotFound e) {
                    repositorio.limpiarOperacion(venta.ventaId(), operacionId);
                    log.warn("Operacion {} no existe en N{}; se reenviara la venta {}",
                            operacionId, venta.nodoOrigen(), venta.ventaId());
                    break;
                }

                if (estado != null) {
                    var finalizada = MapeadorEstadoVenta.mapear(
                            estado.estado(),
                            estado.resultado() == null ? null : estado.resultado().estado(),
                            estado.resultado() == null ? null : estado.resultado().stockResultante());
                    if (finalizada.isPresent()) {
                        var resultado = finalizada.get();
                        repositorio.resolver(venta.ventaId(), resultado.estado(), resultado.stockResultante());
                        break;
                    }
                }
                if (!esperarResultado || System.nanoTime() >= limite) break;
                Thread.sleep(INTERVALO_CONSULTA_MS);
            } while (true);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().is4xxClientError()
                    && e.getStatusCode().value() != 409
                    && e.getStatusCode().value() != 429) {
                repositorio.resolver(venta.ventaId(), "ERROR", null);
                log.error("N{} rechazo la venta {} con HTTP {}", venta.nodoOrigen(), venta.ventaId(),
                        e.getStatusCode().value());
            } else {
                log.warn("Respuesta HTTP transitoria al procesar venta {} en N{}: HTTP {}",
                        venta.ventaId(), venta.nodoOrigen(), e.getStatusCode().value());
            }
        } catch (RestClientException e) {
            log.warn("No se pudo contactar N{} para la venta {}; queda PENDIENTE",
                    venta.nodoOrigen(), venta.ventaId(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Se interrumpio la espera de la venta {}; queda PENDIENTE", venta.ventaId());
        } catch (IllegalStateException e) {
            repositorio.resolver(venta.ventaId(), "ERROR", null);
            log.error("Respuesta invalida del nodo para la venta {}", venta.ventaId(), e);
        }
        return consultar(venta.ventaId());
    }
}
