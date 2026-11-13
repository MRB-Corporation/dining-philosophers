package fr.cytech.philo.it;

import fr.cytech.philo.core.event.DiningStats;
import fr.cytech.philo.core.event.MutualExclusionChecker;
import fr.cytech.philo.core.event.PhilosopherEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Observateur global partagé par tous les microservices démarrés dans la JVM de test.
 * Le vérificateur est synchronisé : l'ordre des appels est l'ordre RÉEL des événements, ce qui
 * permet une vérification d'exclusion mutuelle plus forte que celle du moniteur (Lamport).
 */
public final class Audit {

    private static volatile MutualExclusionChecker checker = new MutualExclusionChecker();
    private static final ConcurrentLinkedQueue<PhilosopherEvent> EVENTS = new ConcurrentLinkedQueue<>();

    private Audit() { }

    public static void reset() {
        checker = new MutualExclusionChecker();
        EVENTS.clear();
    }

    public static void record(PhilosopherEvent e) {
        checker.accept(e);
        EVENTS.add(e);
    }

    public static List<MutualExclusionChecker.Violation> violations() {
        return checker.violations();
    }

    public static List<MutualExclusionChecker.Violation> lamportViolations() {
        return MutualExclusionChecker.replay(new ArrayList<>(EVENTS), PhilosopherEvent.LAMPORT_ORDER);
    }

    public static Map<Integer, DiningStats.PhilosopherStats> stats() {
        return DiningStats.compute(new ArrayList<>(EVENTS));
    }

    public static long meals(int id) {
        return EVENTS.stream().filter(e -> e.philosopherId() == id
                && e.type() == fr.cytech.philo.core.event.EventType.EATING).count();
    }
}
