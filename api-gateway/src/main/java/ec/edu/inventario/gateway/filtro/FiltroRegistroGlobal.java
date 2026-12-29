package ec.edu.inventario.gateway.filtro;

import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;

import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR;

@org.springframework.stereotype.Component
public class FiltroRegistroGlobal implements GlobalFilter, Ordered {
    private static final Logger registro = LoggerFactory.getLogger(FiltroRegistroGlobal.class);
    private static final String MENSAJE_ERROR =
            "{\"error\":\"Servicio no disponible\",\"detalle\":\"El servicio destino no respondió a tiempo.\"}";

    @Override
    public Mono<Void> filter(ServerWebExchange intercambio, GatewayFilterChain cadena) {
        // Chain of Responsibility: cada petición atraviesa este filtro antes de llegar al servicio destino.
        long inicio = System.nanoTime();
        String metodo = intercambio.getRequest().getMethod().name();
        String ruta = intercambio.getRequest().getURI().getRawPath();

        return cadena.filter(intercambio)
                .onErrorResume(error -> {
                    if (!esIndisponibilidad(error) || intercambio.getResponse().isCommitted()) {
                        return Mono.error(error);
                    }
                    intercambio.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
                    intercambio.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
                    byte[] cuerpo = MENSAJE_ERROR.getBytes(StandardCharsets.UTF_8);
                    return intercambio.getResponse().writeWith(Mono.just(
                            intercambio.getResponse().bufferFactory().wrap(cuerpo)));
                })
                .doFinally(resultado -> {
                    Object destino = intercambio.getAttribute(GATEWAY_REQUEST_URL_ATTR);
                    String codigo = intercambio.getResponse().getStatusCode() == null
                            ? "sin-respuesta"
                            : String.valueOf(intercambio.getResponse().getStatusCode().value());
                    long latenciaMs = (System.nanoTime() - inicio) / 1_000_000;
                    registro.info("{} {} destino={} codigo={} latenciaMs={}",
                            metodo, ruta, destino == null ? "sin-ruta" : destino, codigo, latenciaMs);
                });
    }

    private boolean esIndisponibilidad(Throwable error) {
        Throwable causa = error;
        while (causa != null) {
            if (causa instanceof WebClientRequestException
                    || causa instanceof ConnectException
                    || causa instanceof UnknownHostException
                    || causa instanceof SocketTimeoutException
                    || causa instanceof TimeoutException
                    || causa instanceof ReadTimeoutException
                    || causa instanceof ConnectTimeoutException
                    || causa instanceof IOException) {
                return true;
            }
            causa = causa.getCause();
        }
        return false;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
