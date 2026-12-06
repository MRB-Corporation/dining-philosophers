package fr.cytech.philo.monitor;

import fr.cytech.philo.core.event.DiningStats;
import fr.cytech.philo.core.event.EventType;
import fr.cytech.philo.core.event.MutualExclusionChecker;
import fr.cytech.philo.core.event.PhilosopherEvent;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Historique des événements reçus des philosophes (HTTP ou Kafka).
 * <ul>
 *   <li>Les événements arrivent dans le désordre (réseau, threads) : l'historique est restitué
 *       dans l'ordre total de Lamport (horloge, id).</li>
 *   <li>Exclusion mutuelle vérifiée en rejouant l'historique dans cet ordre.</li>
 *   <li>Suspicion d'interblocage : tous les philosophes connus ont faim depuis plus de
 *       {@code deadlockSuspicionMs} et personne n'a mangé pendant ce temps.</li>
 * </ul>
 */
@Component
public class EventStore {

    private static final Logger LOG = LoggerFactory.getLogger(EventStore.class);

    public record PhilosopherView(int id, String state, long lamport, long since, List<Integer> forks, String mode,
                                  long meals) { }

    public record Summary(int philosophers, long events, long violations, boolean deadlockSuspected,
                          double jainIndex, Map<Integer, DiningStats.PhilosopherStats> stats) { }

    private final int capacity;
    private final long deadlockSuspicionMs;
    private final Deque<PhilosopherEvent> events = new ArrayDeque<>();
    private final Map<Integer, PhilosopherView> views = new ConcurrentHashMap<>();
    private final MeterRegistry metrics;
    private volatile long lastEatingWallClock = System.currentTimeMillis();
    private long total;

    public EventStore(@Value("${philo.monitor.capacity:50000}") int capacity,
                      @Value("${philo.monitor.deadlock-suspicion-ms:5000}") long deadlockSuspicionMs,
                      MeterRegistry metrics) {
        this.capacity = capacity;
        this.deadlockSuspicionMs = deadlockSuspicionMs;
        this.metrics = metrics;
    }

    public void add(PhilosopherEvent e) {
        // Tampon circulaire borné : au-delà de "capacity", on supprime le plus ancien événement
        synchronized (events) {
            events.addLast(e);
            total++;
            if (events.size() > capacity) {
                events.removeFirst();
            }
        }
        views.compute(e.philosopherId(), (id, old) -> {
            long meals = old == null ? 0 : old.meals();
            if (e.type() == EventType.EATING) {
                meals++;
            }
            // Les événements peuvent arriver dans le désordre : on ne met à jour l'état affiché
            // que si l'événement est plus récent selon l'horloge de Lamport
            boolean newer = old == null || e.lamport() >= old.lamport();
            return newer
                    ? new PhilosopherView(id, e.type().name(), e.lamport(), e.wallClock(), e.forks(), e.mode(), meals)
                    : new PhilosopherView(id, old.state(), old.lamport(), old.since(), old.forks(), old.mode(), meals);
        });
        if (e.type() == EventType.EATING) {
            lastEatingWallClock = Math.max(lastEatingWallClock, e.wallClock());
        }
        metrics.counter("philo.events", "type", e.type().name(), "philosopher", String.valueOf(e.philosopherId()))
                .increment();
    }

    /** Historique dans l'ordre de Lamport (les {@code limit} derniers). */
    public List<PhilosopherEvent> history(int limit) {
        List<PhilosopherEvent> copy = snapshot();
        // Tri selon l'ordre de Lamport : historique cohérent avec la causalité
        copy.sort(PhilosopherEvent.LAMPORT_ORDER);
        return copy.subList(Math.max(0, copy.size() - limit), copy.size());
    }

    public List<PhilosopherView> philosophers() {
        return new TreeMap<>(views).values().stream().toList();
    }

    public List<MutualExclusionChecker.Violation> violations() {
        return MutualExclusionChecker.replay(snapshot(), PhilosopherEvent.LAMPORT_ORDER);
    }

    public boolean deadlockSuspected() {
        if (views.isEmpty()) {
            return false;
        }
        // Heuristique : tout le monde a faim depuis longtemps ET personne n'a mangé récemment => interblocage probable
        long now = System.currentTimeMillis();
        boolean allHungry = views.values().stream()
                .allMatch(v -> "HUNGRY".equals(v.state()) && now - v.since() > deadlockSuspicionMs);
        return allHungry && now - lastEatingWallClock > deadlockSuspicionMs;
    }

    public Summary summary() {
        List<PhilosopherEvent> all = snapshot();
        var stats = DiningStats.compute(all);
        long v = MutualExclusionChecker.replay(all, PhilosopherEvent.LAMPORT_ORDER).size();
        long count;
        synchronized (events) {
            count = total;
        }
        return new Summary(views.size(), count, v, deadlockSuspected(), DiningStats.jainIndex(stats), stats);
    }

    public void clear() {
        synchronized (events) {
            events.clear();
            total = 0;
        }
        views.clear();
        lastEatingWallClock = System.currentTimeMillis();
        LOG.info("Historique réinitialisé");
    }

    // Copie de l'historique sous verrou : les calculs se font ensuite sans bloquer les ajouts
    private List<PhilosopherEvent> snapshot() {
        synchronized (events) {
            return new ArrayList<>(events);
        }
    }
}
