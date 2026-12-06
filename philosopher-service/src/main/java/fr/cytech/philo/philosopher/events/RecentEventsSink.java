package fr.cytech.philo.philosopher.events;

import fr.cytech.philo.core.event.EventSink;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Les 500 derniers événements locaux, consultables via GET /api/events (débogage). */
@Component
public class RecentEventsSink implements EventSink {

    private final Deque<PhilosopherEvent> recent = new ArrayDeque<>();

    @Override
    public synchronized void publish(PhilosopherEvent event) {
        recent.addLast(event);
        // On ne garde que les 500 derniers (le plus ancien est supprimé)
        if (recent.size() > 500) {
            recent.removeFirst();
        }
    }

    public synchronized List<PhilosopherEvent> recent() {
        return new ArrayList<>(recent);
    }
}
