package fr.cytech.philo.core.event;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Statistiques d'équité calculées à partir des traces : nombre de repas et temps d'attente
 * (HUNGRY &rarr; EATING) par philosophe.
 */
public final class DiningStats {

    public record PhilosopherStats(int id, long meals, double avgWaitMs, long maxWaitMs) { }

    private DiningStats() { }

    public static Map<Integer, PhilosopherStats> compute(Collection<PhilosopherEvent> events) {
        Map<Integer, Long> hungrySince = new HashMap<>();
        Map<Integer, long[]> acc = new TreeMap<>(); // meals, totalWait, maxWait
        // On rejoue les événements dans l'ordre chronologique : temps d'attente = EATING - HUNGRY
        events.stream().sorted(PhilosopherEvent.WALL_CLOCK_ORDER).forEach(e -> {
            long[] a = acc.computeIfAbsent(e.philosopherId(), k -> new long[3]);
            switch (e.type()) {
                case HUNGRY -> hungrySince.put(e.philosopherId(), e.wallClock());
                case EATING -> {
                    a[0]++;
                    Long since = hungrySince.remove(e.philosopherId());
                    if (since != null) {
                        long w = e.wallClock() - since;
                        a[1] += w;
                        a[2] = Math.max(a[2], w);
                    }
                }
                case DONE -> { }
            }
        });
        Map<Integer, PhilosopherStats> out = new TreeMap<>();
        acc.forEach((id, a) -> out.put(id,
                new PhilosopherStats(id, a[0], a[0] == 0 ? 0 : (double) a[1] / a[0], a[2])));
        return out;
    }

    /** Indice d'équité de Jain sur le nombre de repas : 1 = parfaitement équitable, 1/n = pire cas. */
    public static double jainIndex(Map<Integer, PhilosopherStats> stats) {
        double sum = 0, sumSq = 0;
        for (PhilosopherStats s : stats.values()) {
            sum += s.meals();
            sumSq += (double) s.meals() * s.meals();
        }
        // Formule de Jain : (Σx)² / (n·Σx²) ; vaut 1 si tout le monde a mangé autant
        return sumSq == 0 ? 1.0 : (sum * sum) / (stats.size() * sumSq);
    }
}
