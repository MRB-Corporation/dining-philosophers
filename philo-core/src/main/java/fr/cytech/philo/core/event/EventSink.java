package fr.cytech.philo.core.event;

/** Destination des événements (HTTP vers le moniteur, Kafka, mémoire pour les tests...). */
@FunctionalInterface
public interface EventSink {

    void publish(PhilosopherEvent event);

    EventSink NONE = e -> { };
}
