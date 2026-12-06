package fr.cytech.philo.philosopher.events;

import fr.cytech.philo.core.event.EventSink;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/** Diffuse chaque événement vers toutes les destinations configurées (HTTP, Kafka, mémoire...). */
@Component
public class EventBus {

    private static final Logger LOG = LoggerFactory.getLogger(EventBus.class);

    private final List<EventSink> sinks;

    // Spring injecte automatiquement TOUS les beans EventSink existants (HTTP, Kafka si activé, mémoire)
    public EventBus(List<EventSink> sinks) {
        this.sinks = sinks;
    }

    public void publish(PhilosopherEvent e) {
        LOG.info("P{} {} L={} forks={}", e.philosopherId(), e.type(), e.lamport(), e.forks());
        for (EventSink s : sinks) {
            try {
                s.publish(e);
            } catch (RuntimeException ex) {
                // la supervision ne doit jamais bloquer ni faire échouer le philosophe
                LOG.warn("Destination {} en échec : {}", s.getClass().getSimpleName(), ex.getMessage());
            }
        }
    }
}
