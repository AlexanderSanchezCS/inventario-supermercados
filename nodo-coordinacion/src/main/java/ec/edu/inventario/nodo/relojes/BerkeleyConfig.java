package ec.edu.inventario.nodo.relojes;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Habilita @Scheduled para las rondas automáticas de Berkeley sin modificar NodoApplication. */
@Configuration
@EnableScheduling
public class BerkeleyConfig {
}
