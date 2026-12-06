package fr.cytech.philo.philosopher.events;

import fr.cytech.philo.core.event.EventSink;
import fr.cytech.philo.core.event.PhilosopherEvent;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Envoi asynchrone des événements au monitor-service par HTTP. Un seul thread d'envoi
 * (ordre FIFO conservé), file bornée : si le moniteur est lent ou absent, les plus anciens
 * événements sont abandonnés plutôt que de ralentir le philosophe.
 */
@Component
public class HttpMonitorSink implements EventSink {

    private static final Logger LOG = LoggerFactory.getLogger(HttpMonitorSink.class);

    private final RestClient http;
    private final String url;
    // 1 seul thread (ordre conservé), file de 10 000 max ; si pleine, on jette le plus ancien
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(10_000), new ThreadPoolExecutor.DiscardOldestPolicy());

    public HttpMonitorSink(RestClient http, PhilosopherProperties props) {
        this.http = http;
        this.url = props.getMonitorUrl() == null ? "" : props.getMonitorUrl().trim();
    }

    @Override
    public void publish(PhilosopherEvent event) {
        if (url.isEmpty()) {
            return;
        }
        // Envoi en arrière-plan : le philosophe n'attend jamais la réponse du moniteur
        sender.execute(() -> {
            try {
                http.post().uri(url + "/api/events").body(event).retrieve().toBodilessEntity();
            } catch (RuntimeException e) {
                LOG.debug("Moniteur injoignable : {}", e.getMessage());
            }
        });
    }

    @PreDestroy
    void close() {
        sender.shutdown();
    }
}
