package fr.cytech.philo.monitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Partie 6 : réception asynchrone des événements via Kafka (topic {@code philo.kafka.topic}).
 * Activé par {@code philo.kafka.enabled=true}. La clé du message est l'id du philosophe :
 * tous les événements d'un philosophe vont dans la même partition &rarr; ordre FIFO conservé.
 */
@Component
@ConditionalOnProperty(name = "philo.kafka.enabled", havingValue = "true")
public class KafkaEventListener {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaEventListener.class);

    private final EventStore store;
    private final ObjectMapper mapper;

    public KafkaEventListener(EventStore store, ObjectMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    // Appelée automatiquement par Spring Kafka pour chaque message du topic : JSON -> événement -> store
    @KafkaListener(topics = "${philo.kafka.topic:philosopher-events}", groupId = "${spring.kafka.consumer.group-id:monitor}")
    public void onMessage(String json) {
        try {
            store.add(mapper.readValue(json, PhilosopherEvent.class));
        } catch (Exception e) {
            // message empoisonné : journalisé puis ignoré (ne bloque pas la partition)
            LOG.warn("Événement Kafka illisible ignoré : {}", json, e);
        }
    }
}
