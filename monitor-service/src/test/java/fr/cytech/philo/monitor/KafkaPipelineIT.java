package fr.cytech.philo.monitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cytech.philo.core.event.EventType;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Partie 6 : chaîne Kafka réelle (Testcontainers). Ignoré automatiquement sans Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "philo.kafka.enabled=true")
class KafkaPipelineIT {

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.1"));

    @Autowired
    KafkaTemplate<String, String> template;
    @Autowired
    EventStore store;
    @Autowired
    ObjectMapper mapper;

    // Test d'intégration avec un vrai Kafka (Docker) : un message publié arrive dans l'EventStore
    @Test
    void eventsFlowFromKafkaToStore() throws Exception {
        store.clear();
        PhilosopherEvent e = new PhilosopherEvent(3, EventType.EATING, 9, 1, List.of(3, 4), "TOKEN");
        template.send("philosopher-events", "3", mapper.writeValueAsString(e));
        template.send("philosopher-events", "3", "{pas du json");   // message empoisonné ignoré
        await().atMost(java.time.Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(store.history(10)).contains(e));
    }
}
