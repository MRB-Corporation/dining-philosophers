package fr.cytech.philo.philosopher.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cytech.philo.core.event.EventSink;
import fr.cytech.philo.core.event.PhilosopherEvent;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Partie 6 : publication asynchrone des événements dans Kafka. Clé = id du philosophe, donc
 * même partition pour un philosophe donné (ordre conservé par philosophe).
 */
@Component
@ConditionalOnProperty(name = "philo.kafka.enabled", havingValue = "true")
public class KafkaEventSink implements EventSink {

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;

    public KafkaEventSink(KafkaTemplate<String, String> kafka, ObjectMapper mapper, PhilosopherProperties props) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.topic = props.getKafka().getTopic();
    }

    @Override
    public void publish(PhilosopherEvent event) {
        try {
            // send(topic, clé = id du philosophe, valeur = événement en JSON)
            kafka.send(topic, String.valueOf(event.philosopherId()), mapper.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
