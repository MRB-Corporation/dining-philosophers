package fr.cytech.philo.monitor;

import fr.cytech.philo.core.event.EventType;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MonitorApplicationIT {

    @Autowired
    TestRestTemplate http;

    // Bout en bout : envoi HTTP d'un lot d'événements, puis vérification du résumé (0 violation), du health check et de la page web
    @Test
    void endToEndHttpPipeline() {
        http.delete("/api/events");
        http.postForEntity("/api/events/batch", List.of(
                new PhilosopherEvent(0, EventType.HUNGRY, 1, 1, List.of(), "TOKEN"),
                new PhilosopherEvent(0, EventType.EATING, 4, 2, List.of(0, 1), "TOKEN"),
                new PhilosopherEvent(1, EventType.HUNGRY, 2, 2, List.of(), "TOKEN")), Void.class);
        EventStore.Summary s = http.getForObject("/api/summary", EventStore.Summary.class);
        assertThat(s.events()).isEqualTo(3);
        assertThat(s.philosophers()).isEqualTo(2);
        assertThat(s.violations()).isZero();
        assertThat(http.getForObject("/actuator/health", String.class)).contains("UP");
        assertThat(http.getForObject("/", String.class)).contains("Dîner des philosophes");
    }
}
