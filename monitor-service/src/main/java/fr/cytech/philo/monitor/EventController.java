package fr.cytech.philo.monitor;

import fr.cytech.philo.core.event.MutualExclusionChecker;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

// API REST du moniteur : reçoit les événements des philosophes et expose l'historique / les contrôles
@RestController
@RequestMapping("/api")
public class EventController {

    private final EventStore store;

    public EventController(EventStore store) {
        this.store = store;
    }

    // Réception d'un événement (JSON -> PhilosopherEvent) ; 202 Accepted = reçu, traité sans réponse
    @PostMapping("/events")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void receive(@RequestBody PhilosopherEvent event) {
        store.add(event);
    }

    @PostMapping("/events/batch")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void receiveBatch(@RequestBody List<PhilosopherEvent> events) {
        events.forEach(store::add);
    }

    /** Historique reconstruit dans l'ordre de Lamport. */
    @GetMapping("/events")
    public List<PhilosopherEvent> history(@RequestParam(defaultValue = "200") int limit) {
        return store.history(limit);
    }

    @GetMapping("/philosophers")
    public List<EventStore.PhilosopherView> philosophers() {
        return store.philosophers();
    }

    // Violations d'exclusion mutuelle détectées en rejouant l'historique
    @GetMapping("/violations")
    public List<MutualExclusionChecker.Violation> violations() {
        return store.violations();
    }

    @GetMapping("/summary")
    public EventStore.Summary summary() {
        return store.summary();
    }

    @DeleteMapping("/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear() {
        store.clear();
    }
}
