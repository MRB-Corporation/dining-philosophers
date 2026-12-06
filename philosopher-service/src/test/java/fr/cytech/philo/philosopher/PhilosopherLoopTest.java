package fr.cytech.philo.philosopher;

import fr.cytech.philo.core.clock.LamportClock;
import fr.cytech.philo.core.dining.ForkAcquirer;
import fr.cytech.philo.core.dining.PhilosopherLoop;
import fr.cytech.philo.core.event.EventSink;
import fr.cytech.philo.core.event.EventType;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Cycle Penser -> Avoir faim -> Manger -> Penser, avec stratégie et destination mockées. */
class PhilosopherLoopTest {

    // Vérifie l'ordre HUNGRY -> acquire -> EATING -> DONE -> release, et que l'horloge de Lamport est strictement croissante
    @Test
    void eventsAndCallsFollowTheLifecycle() throws Exception {
        ForkAcquirer acquirer = mock(ForkAcquirer.class);
        EventSink sink = mock(EventSink.class);
        when(acquirer.acquire()).thenReturn(List.of(1, 2));
        when(acquirer.mode()).thenReturn("MOCK");
        PhilosopherLoop loop = new PhilosopherLoop(1, acquirer, sink, new LamportClock(),
                new PhilosopherLoop.Timing(0, 0, 1, 1), 1);
        Thread t = Thread.ofPlatform().start(loop);
        Thread.sleep(100);
        loop.stop();
        t.join(1_000);

        InOrder o = inOrder(acquirer, sink);
        o.verify(sink).publish(argThat(e -> e.type() == EventType.HUNGRY));
        o.verify(acquirer).acquire();
        o.verify(sink).publish(argThat(e -> e.type() == EventType.EATING && e.forks().equals(List.of(1, 2))));
        o.verify(sink).publish(argThat(e -> e.type() == EventType.DONE));
        o.verify(acquirer).release();                 // DONE est émis AVANT de rendre les fourchettes

        ArgumentCaptor<PhilosopherEvent> all = ArgumentCaptor.forClass(PhilosopherEvent.class);
        verify(sink, atLeast(3)).publish(all.capture());
        List<Long> clocks = all.getAllValues().stream().map(PhilosopherEvent::lamport).toList();
        assertThat(clocks).isSorted().doesNotHaveDuplicates();   // horloge locale strictement croissante
        assertThat(loop.meals()).isPositive();
    }

    // Arrêt pendant l'attente : la demande de fourchettes est annulée (abort)
    @Test
    void interruptedWhileHungryAbortsTheRequest() throws Exception {
        ForkAcquirer acquirer = mock(ForkAcquirer.class);
        when(acquirer.acquire()).thenAnswer(inv -> {
            Thread.sleep(10_000);                     // ne reçoit jamais ses fourchettes
            return List.of();
        });
        when(acquirer.mode()).thenReturn("MOCK");
        PhilosopherLoop loop = new PhilosopherLoop(0, acquirer, e -> { }, new LamportClock(),
                new PhilosopherLoop.Timing(0, 0, 0, 0), 1);
        Thread t = Thread.ofPlatform().start(loop);
        Thread.sleep(50);
        loop.stop();
        t.interrupt();
        t.join(1_000);
        verify(acquirer).abort();
        assertThat(loop.phase()).isEqualTo("STOPPED");
    }

    // Arrêt pendant le repas : DONE est émis AVANT de rendre les fourchettes
    @Test
    void interruptedWhileEatingEmitsDoneBeforeGivingBackTheForks() throws Exception {
        ForkAcquirer acquirer = mock(ForkAcquirer.class);
        EventSink sink = mock(EventSink.class);
        when(acquirer.acquire()).thenReturn(List.of(0, 1));
        when(acquirer.mode()).thenReturn("MOCK");
        PhilosopherLoop loop = new PhilosopherLoop(0, acquirer, sink, new LamportClock(),
                new PhilosopherLoop.Timing(0, 0, 10_000, 10_000), 1);   // repas très long
        Thread t = Thread.ofPlatform().start(loop);
        Thread.sleep(100);                            // il est en train de manger
        loop.stop();
        t.interrupt();
        t.join(1_000);

        InOrder o = inOrder(acquirer, sink);
        o.verify(sink).publish(argThat(e -> e.type() == EventType.EATING));
        o.verify(sink).publish(argThat(e -> e.type() == EventType.DONE && e.forks().equals(List.of(0, 1))));
        o.verify(acquirer).abort();                   // DONE avant de céder les fourchettes, comme release()
        assertThat(loop.phase()).isEqualTo("STOPPED");
    }
}
