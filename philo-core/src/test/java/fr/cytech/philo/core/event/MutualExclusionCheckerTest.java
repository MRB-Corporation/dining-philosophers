package fr.cytech.philo.core.event;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MutualExclusionCheckerTest {

    private static PhilosopherEvent ev(int p, EventType t, long l, List<Integer> forks) {
        return new PhilosopherEvent(p, t, l, l, forks, "TEST");
    }

    // Une fourchette utilisée l'un APRÈS l'autre : aucune violation
    @Test
    void sequentialUseIsValid() {
        List<PhilosopherEvent> h = List.of(
                ev(0, EventType.EATING, 1, List.of(0, 1)),
                ev(0, EventType.DONE, 2, List.of(0, 1)),
                ev(1, EventType.EATING, 3, List.of(1, 2)),
                ev(1, EventType.DONE, 4, List.of(1, 2)));
        assertTrue(MutualExclusionChecker.replay(h, PhilosopherEvent.LAMPORT_ORDER).isEmpty());
    }

    // Une fourchette utilisée par deux philosophes EN MÊME TEMPS : violation détectée
    @Test
    void overlappingUseIsDetected() {
        List<PhilosopherEvent> h = List.of(
                ev(0, EventType.EATING, 1, List.of(0, 1)),
                ev(1, EventType.EATING, 2, List.of(1, 2)),
                ev(0, EventType.DONE, 3, List.of(0, 1)));
        var v = MutualExclusionChecker.replay(h, PhilosopherEvent.LAMPORT_ORDER);
        assertEquals(1, v.size());
        assertEquals(1, v.get(0).fork());
        assertEquals(0, v.get(0).holder());
        assertEquals(1, v.get(0).intruder());
    }

    // Arrivées dans le désordre : le tri par Lamport remet les événements dans l'ordre causal
    @Test
    void lamportOrderReordersOutOfOrderArrivals() {
        // le moniteur reçoit les événements dans le désordre (réseau) : l'ordre de Lamport les remet en ordre
        List<PhilosopherEvent> arrival = List.of(
                ev(1, EventType.EATING, 5, List.of(1, 2)),
                ev(0, EventType.DONE, 3, List.of(0, 1)),
                ev(0, EventType.EATING, 1, List.of(0, 1)));
        assertTrue(MutualExclusionChecker.replay(arrival, PhilosopherEvent.LAMPORT_ORDER).isEmpty());
    }

    // Vérifie le calcul du nombre de repas, des temps d'attente et de l'indice de Jain
    @Test
    void statsComputeMealsAndJain() {
        List<PhilosopherEvent> h = List.of(
                ev(0, EventType.HUNGRY, 1, List.of()), ev(0, EventType.EATING, 3, List.of(0)),
                ev(1, EventType.HUNGRY, 2, List.of()), ev(1, EventType.EATING, 6, List.of(1)));
        var s = DiningStats.compute(h);
        assertEquals(1, s.get(0).meals());
        assertEquals(4, s.get(1).maxWaitMs());
        assertEquals(1.0, DiningStats.jainIndex(s));
    }
}
