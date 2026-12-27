package ec.edu.inventario.stock.outbox;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OutboxPublisher implements ApplicationRunner {
    private final OutboxService outbox;

    public OutboxPublisher(OutboxService outbox) {
        this.outbox = outbox;
    }

    @Override
    public void run(ApplicationArguments args) {
        outbox.snapshotsExistentes();
    }

    @Scheduled(initialDelay = 1500, fixedDelay = 500)
    public void publicar() {
        outbox.publicarLote();
    }
}
