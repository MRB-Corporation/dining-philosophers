package fr.cytech.philo.core.clock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LamportClockTest {

    @Test
    @DisplayName("tick incrémente l'horloge locale")
    void tickIncrements() {
        LamportClock c = new LamportClock();
        assertEquals(1, c.tick());
        assertEquals(2, c.tick());
    }

    @Test
    @DisplayName("réception : max(local, distant) + 1")
    void receiveTakesMaxPlusOne() {
        LamportClock c = new LamportClock(3);
        assertEquals(11, c.onReceive(10));
        assertEquals(12, c.onReceive(5));
    }

    @Test
    @DisplayName("condition d'horloge : envoi -> réception est strictement croissant")
    void clockCondition() {
        LamportClock a = new LamportClock();
        LamportClock b = new LamportClock(100);
        long send = a.tick();
        long recv = b.onReceive(send);
        assertTrue(recv > send);
        long reply = b.tick();
        assertTrue(a.onReceive(reply) > reply);
    }

    @Test
    @DisplayName("thread-safe : 8 threads x 10 000 ticks donnent 80 000")
    void threadSafe() throws InterruptedException {
        LamportClock c = new LamportClock();
        List<Thread> ts = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            ts.add(Thread.ofPlatform().start(() -> {
                for (int k = 0; k < 10_000; k++) {
                    c.tick();
                }
            }));
        }
        for (Thread t : ts) {
            t.join();
        }
        assertEquals(80_000, c.current());
    }
}
