package fr.cytech.philo.core.token;

import fr.cytech.philo.core.dining.PhilosopherLoop;
import fr.cytech.philo.core.dining.TokenAcquirer;
import fr.cytech.philo.core.event.DiningStats;
import fr.cytech.philo.core.event.MutualExclusionChecker;
import fr.cytech.philo.core.event.PhilosopherEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Banc de simulation : N TokenNode reliés par un {@link InMemoryNetwork}, chacun piloté par
 * une {@link PhilosopherLoop}. Tous les événements passent par un vérificateur d'exclusion
 * mutuelle en temps réel (ordre physique d'émission, même JVM).
 */
public class SimulatedTable implements AutoCloseable {

    public final InMemoryNetwork network;
    public final List<TokenNode> nodes = new ArrayList<>();
    public final List<PhilosopherLoop> loops = new ArrayList<>();
    public final MutualExclusionChecker checker = new MutualExclusionChecker();
    public final ConcurrentLinkedQueue<PhilosopherEvent> events = new ConcurrentLinkedQueue<>();
    private final List<Thread> threads = new ArrayList<>();

    public SimulatedTable(int n, InMemoryNetwork network, ForkAssignment assignment,
                          TokenNode.Config config, PhilosopherLoop.Timing timing) {
        this.network = network;
        for (int i = 0; i < n; i++) {
            TokenNode node = new TokenNode(i, n, network.transportFor(i), assignment, config);
            network.register(node);
            nodes.add(node);
        }
        for (TokenNode node : nodes) {
            loops.add(new PhilosopherLoop(node.id(), new TokenAcquirer(node), e -> {
                // le vérificateur est synchronisé : l'ordre d'appel est l'ordre réel
                checker.accept(e);
                events.add(e);
            }, node.clock(), timing, 1000 + node.id()));
        }
    }

    public SimulatedTable start() {
        for (PhilosopherLoop l : loops) {
            threads.add(Thread.ofPlatform().name("philosopher-" + l.id()).start(l));
        }
        return this;
    }

    public void runFor(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }

    public long[] meals() {
        return loops.stream().mapToLong(PhilosopherLoop::meals).toArray();
    }

    public Map<Integer, DiningStats.PhilosopherStats> stats() {
        return DiningStats.compute(events);
    }

    @Override
    public void close() throws InterruptedException {
        loops.forEach(PhilosopherLoop::stop);
        threads.forEach(Thread::interrupt);
        for (Thread t : threads) {
            t.join(2_000);
        }
        nodes.forEach(TokenNode::close);
    }
}
