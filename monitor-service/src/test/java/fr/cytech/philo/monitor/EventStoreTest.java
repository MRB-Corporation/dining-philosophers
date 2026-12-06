package fr.cytech.philo.monitor;

import fr.cytech.philo.core.event.EventType;
import fr.cytech.philo.core.event.PhilosopherEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EventStoreTest {

    private static PhilosopherEvent ev(int p, EventType t, long lamport, long wall, Integer... forks) {
        return new PhilosopherEvent(p, t, lamport, wall, List.of(forks), "TOKEN");
    }

    // Des événements reçus dans le désordre sont restitués triés selon l'horloge de Lamport
    @Test
    void historyIsReconstructedInLamportOrder() {
        EventStore store = new EventStore(100, 5_000, new SimpleMeterRegistry());
        store.add(ev(1, EventType.EATING, 7, 1, 1, 2));
        store.add(ev(0, EventType.HUNGRY, 1, 2));
        store.add(ev(0, EventType.EATING, 3, 3, 0, 1));
        store.add(ev(0, EventType.DONE, 5, 4, 0, 1));
        assertThat(store.history(10)).extracting(PhilosopherEvent::lamport).containsExactly(1L, 3L, 5L, 7L);
        assertThat(store.violations()).isEmpty();
        assertThat(store.philosophers()).hasSize(2);
        assertThat(store.philosophers().get(0).meals()).isEqualTo(1);
    }

    // Deux philosophes qui mangent avec la même fourchette => violation détectée
    @Test
    void violationIsReported() {
        EventStore store = new EventStore(100, 5_000, new SimpleMeterRegistry());
        store.add(ev(0, EventType.EATING, 1, 1, 0, 1));
        store.add(ev(1, EventType.EATING, 2, 2, 1, 2));
        assertThat(store.violations()).singleElement().satisfies(v -> {
            assertThat(v.fork()).isEqualTo(1);
            assertThat(v.intruder()).isEqualTo(1);
        });
        assertThat(store.summary().violations()).isEqualTo(1);
    }

    // Tout le monde a faim et personne ne mange depuis longtemps => suspicion d'interblocage
    @Test
    void deadlockSuspectedWhenEveryoneHungryAndNobodyEats() throws InterruptedException {
        EventStore store = new EventStore(100, 20, new SimpleMeterRegistry());
        long old = System.currentTimeMillis() - 1_000;
        for (int p = 0; p < 5; p++) {
            store.add(ev(p, EventType.HUNGRY, p + 1, old));
        }
        Thread.sleep(40);
        assertThat(store.deadlockSuspected()).isTrue();
        store.add(ev(0, EventType.EATING, 10, System.currentTimeMillis(), 0, 1));
        assertThat(store.deadlockSuspected()).isFalse();
    }

    // L'historique ne dépasse jamais la capacité maximale (les plus anciens sont supprimés)
    @Test
    void capacityIsBounded() {
        EventStore store = new EventStore(10, 5_000, new SimpleMeterRegistry());
        for (int i = 0; i < 25; i++) {
            store.add(ev(0, EventType.HUNGRY, i, i));
        }
        assertThat(store.history(100)).hasSize(10);
        assertThat(store.summary().events()).isEqualTo(25);
    }
}
