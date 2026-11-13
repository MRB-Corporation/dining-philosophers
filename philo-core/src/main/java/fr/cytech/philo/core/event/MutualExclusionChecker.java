package fr.cytech.philo.core.event;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Vérifie l'exclusion mutuelle sur un historique d'événements : une fourchette ne doit jamais
 * être utilisée par deux philosophes qui mangent en même temps.
 *
 * <p>Utilisé de deux façons :
 * <ul>
 *   <li>en ligne ({@link #accept}) par les tests, dans l'ordre réel d'émission ;</li>
 *   <li>a posteriori ({@link #replay}) par le moniteur, dans l'ordre de Lamport. Si le protocole
 *       est correct, deux utilisations d'une même fourchette sont causalement ordonnées
 *       (DONE &rarr; envoi du jeton &rarr; réception &rarr; EATING), donc l'ordre de Lamport
 *       les présente dans le bon ordre.</li>
 * </ul>
 */
public final class MutualExclusionChecker {

    /** Violation détectée : {@code fork} utilisée par {@code holder} quand {@code intruder} commence à manger. */
    public record Violation(int fork, int holder, int intruder, long lamport, long wallClock) { }

    private final Map<Integer, Integer> holders = new HashMap<>();
    private final List<Violation> violations = new ArrayList<>();
    private long eatingCount;

    public synchronized void accept(PhilosopherEvent e) {
        switch (e.type()) {
            case EATING -> {
                eatingCount++;
                for (int f : e.forks()) {
                    Integer h = holders.get(f);
                    if (h != null && h != e.philosopherId()) {
                        violations.add(new Violation(f, h, e.philosopherId(), e.lamport(), e.wallClock()));
                    }
                    holders.put(f, e.philosopherId());
                }
            }
            case DONE -> {
                for (int f : e.forks()) {
                    holders.remove(f, e.philosopherId());
                }
            }
            case HUNGRY -> { /* rien */ }
        }
    }

    public synchronized List<Violation> violations() {
        return List.copyOf(violations);
    }

    public synchronized long eatingCount() {
        return eatingCount;
    }

    public synchronized Map<Integer, Integer> currentHolders() {
        return Map.copyOf(holders);
    }

    public static List<Violation> replay(Collection<PhilosopherEvent> events,
                                         Comparator<PhilosopherEvent> order) {
        MutualExclusionChecker c = new MutualExclusionChecker();
        events.stream().sorted(order).forEach(c::accept);
        return c.violations();
    }
}
