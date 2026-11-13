package fr.cytech.philo.core.supervisor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Partie 3.2 : la section critique verrouillée corrige les failles 1 et 2. */
class LockedForkTableTest {

    @Test
    @DisplayName("Même course que la version naïve : une seule attribution de F0")
    void noDoubleAllocation() throws Exception {
        LockedForkTable table = new LockedForkTable(5, 20);
        assertEquals(1, NaiveForkTableFlawsTest.race(10, p -> table.take(0, p)));
    }

    @Test
    @DisplayName("Paires concurrentes partageant F1 : une seule accordée")
    void pairAllOrNothing() throws Exception {
        LockedForkTable table = new LockedForkTable(5, 20);
        assertEquals(1, NaiveForkTableFlawsTest.race(2, p -> table.takePair(p, p, p + 1)));
    }

    @Test
    @DisplayName("Seul le propriétaire peut libérer")
    void onlyOwnerReleases() {
        LockedForkTable table = new LockedForkTable(5);
        assertTrue(table.takePair(0, 0, 1));
        assertFalse(table.releasePair(2, 0, 1));
        assertFalse(table.isAvailable(0));
        assertTrue(table.releasePair(0, 0, 1));
        assertTrue(table.isAvailable(0));
    }

    @Test
    @DisplayName("Fourchettes identiques ou inconnues refusées")
    void invalidArguments() {
        LockedForkTable table = new LockedForkTable(5);
        assertThrows(IllegalArgumentException.class, () -> table.takePair(0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> table.takePair(0, 1, 9));
    }

    @Test
    @DisplayName("Concurrence : 16 threads x 2 000 cycles, jamais deux occupants sur une fourchette")
    void stress() throws Exception {
        int n = 5;
        LockedForkTable table = new LockedForkTable(n);
        AtomicIntegerArray occupancy = new AtomicIntegerArray(n);
        AtomicInteger violations = new AtomicInteger();
        AtomicInteger meals = new AtomicInteger();
        ExecutorService ex = Executors.newFixedThreadPool(16);
        List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < 16; t++) {
            final int p = t % n;
            fs.add(ex.submit(() -> {
                for (int k = 0; k < 2_000; k++) {
                    int a = p, b = (p + 1) % n;
                    if (table.takePair(100 + (int) Thread.currentThread().threadId(), a, b)) {
                        if (occupancy.incrementAndGet(a) > 1 | occupancy.incrementAndGet(b) > 1) {
                            violations.incrementAndGet();
                        }
                        meals.incrementAndGet();
                        occupancy.decrementAndGet(a);
                        occupancy.decrementAndGet(b);
                        table.releasePair(100 + (int) Thread.currentThread().threadId(), a, b);
                    }
                }
            }));
        }
        for (var f : fs) {
            f.get(60, TimeUnit.SECONDS);
        }
        ex.shutdownNow();
        assertEquals(0, violations.get(), "violations d'exclusion mutuelle");
        assertTrue(meals.get() > 0);
    }
}
