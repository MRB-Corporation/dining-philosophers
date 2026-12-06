package fr.cytech.philo.core.event;

/** Destination des événements (HTTP vers le moniteur, Kafka, mémoire pour les tests...). */
@FunctionalInterface
public interface EventSink {

    void publish(PhilosopherEvent event);

    // Sink "poubelle" : ignore les événements (pratique quand aucun moniteur n'est branché)
    EventSink NONE = e -> { };
}
