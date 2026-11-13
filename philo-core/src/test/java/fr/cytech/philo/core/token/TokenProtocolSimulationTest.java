package fr.cytech.philo.core.token;

import fr.cytech.philo.core.dining.PhilosopherLoop;
import fr.cytech.philo.core.event.DiningStats;
import fr.cytech.philo.core.event.MutualExclusionChecker;
import fr.cytech.philo.core.event.PhilosopherEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests de concurrence et de résilience du protocole complet (N nœuds, réseau simulé).
 * Propriétés vérifiées sur chaque exécution :
 * <ul>
 *   <li>sûreté : aucune fourchette utilisée par deux mangeurs (vérification en temps réel) ;</li>
 *   <li>vivacité : tous les philosophes mangent (pas d'interblocage ni de famine observée) ;</li>
 *   <li>équité : indice de Jain sur le nombre de repas proche de 1.</li>
 * </ul>
 */
class TokenProtocolSimulationTest {

    private static final PhilosopherLoop.Timing FAST = new PhilosopherLoop.Timing(0, 5, 1, 4);
    private static final TokenNode.Config CFG = new TokenNode.Config(200, 10, 5);

    static void report(String name, SimulatedTable t) {
        var stats = t.stats();
        System.out.printf("    [%s] repas=%s jain=%.3f attenteMax=%sms msgs=%d perdus=%d ackPerdus=%d%n",
                name, Arrays.toString(t.meals()), DiningStats.jainIndex(stats),
                stats.values().stream().map(s -> String.valueOf(s.maxWaitMs())).toList(),
                t.network.messages.get(), t.network.dropped.get(), t.network.lostAcks.get());
    }

    static void assertHealthy(SimulatedTable t, long minMeals, double minJain) {
        assertTrue(t.checker.violations().isEmpty(), "violations : " + t.checker.violations());
        // re-vérification a posteriori dans l'ordre de Lamport (ce que fait le moniteur)
        List<PhilosopherEvent> all = new ArrayList<>(t.events);
        assertTrue(MutualExclusionChecker.replay(all, PhilosopherEvent.LAMPORT_ORDER).isEmpty(),
                "l'ordre de Lamport doit aussi être sans violation");
        for (long m : t.meals()) {
            assertTrue(m >= minMeals, "un philosophe a trop peu mangé : " + Arrays.toString(t.meals()));
        }
        double jain = DiningStats.jainIndex(t.stats());
        assertTrue(jain >= minJain, "équité insuffisante : jain=" + jain);
    }

    @Test
    @DisplayName("5 philosophes, voisins, latence 0-3 ms")
    void fivePhilosophersNeighbours() throws Exception {
        try (SimulatedTable t = new SimulatedTable(5, new InMemoryNetwork(1).latency(0, 3),
                ForkAssignment.neighbours(), CFG, FAST).start()) {
            t.runFor(3_000);
            report("5-voisins", t);
            assertHealthy(t, 20, 0.9);
        }
    }

    @Test
    @DisplayName("8 philosophes, paires quelconques (aléatoires), latence 0-5 ms")
    void eightPhilosophersRandomPairs() throws Exception {
        try (SimulatedTable t = new SimulatedTable(8, new InMemoryNetwork(2).latency(0, 5),
                ForkAssignment.randomPair(7), CFG, FAST).start()) {
            t.runFor(3_000);
            report("8-aleatoire", t);
            assertHealthy(t, 10, 0.85);
        }
    }

    @Test
    @DisplayName("Concurrence : tous les philosophes demandent EXACTEMENT en même temps, 200 tours")
    void simultaneousRequests() throws Exception {
        int n = 5;
        InMemoryNetwork net = new InMemoryNetwork(3).latency(0, 2);
        List<TokenNode> nodes = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            TokenNode node = new TokenNode(i, n, net.transportFor(i), ForkAssignment.neighbours(), CFG);
            net.register(node);
            nodes.add(node);
        }
        MutualExclusionChecker checker = new MutualExclusionChecker();
        CyclicBarrier barrier = new CyclicBarrier(n);
        List<CompletableFuture<Void>> runs = new ArrayList<>();
        for (TokenNode node : nodes) {
            runs.add(CompletableFuture.runAsync(() -> {
                try {
                    for (int round = 0; round < 200; round++) {
                        barrier.await(10, TimeUnit.SECONDS);       // départ simultané
                        Request r = node.requestForks().get(10, TimeUnit.SECONDS);
                        checker.accept(new PhilosopherEvent(node.id(), fr.cytech.philo.core.event.EventType.EATING,
                                node.clock().tick(), System.nanoTime(), r.forks(), "TOKEN"));
                        checker.accept(new PhilosopherEvent(node.id(), fr.cytech.philo.core.event.EventType.DONE,
                                node.clock().tick(), System.nanoTime(), r.forks(), "TOKEN"));
                        node.release();
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        CompletableFuture.allOf(runs.toArray(CompletableFuture[]::new)).get(120, TimeUnit.SECONDS);
        nodes.forEach(TokenNode::close);
        assertEquals(0, checker.violations().size());
        assertEquals(n * 200L, checker.eatingCount(), "chaque philosophe a mangé 200 fois : pas d'interblocage");
    }

    @Test
    @DisplayName("Résilience : 10 % de messages perdus + 10 % d'accusés perdus (doublons)")
    void lossyNetwork() throws Exception {
        InMemoryNetwork net = new InMemoryNetwork(4).latency(0, 3).dropRate(0.10).lostAckRate(0.10);
        try (SimulatedTable t = new SimulatedTable(5, net, ForkAssignment.neighbours(),
                new TokenNode.Config(100, 10, 1_000), FAST).start()) {
            t.runFor(4_000);
            report("pertes", t);
            assertTrue(net.dropped.get() > 0 && net.lostAcks.get() > 0, "des pannes ont bien été injectées");
            assertTrue(t.nodes.stream().mapToLong(nd -> nd.snapshot().duplicatesIgnored()).sum() > 0,
                    "des doublons ont été reçus et ignorés");
            assertHealthy(t, 5, 0.8);
        }
    }

    @Test
    @DisplayName("Résilience : latences élevées et hétérogènes (5-40 ms)")
    void slowNetwork() throws Exception {
        try (SimulatedTable t = new SimulatedTable(5, new InMemoryNetwork(5).latency(5, 40),
                ForkAssignment.neighbours(), CFG, FAST).start()) {
            t.runFor(4_000);
            report("lent", t);
            assertHealthy(t, 5, 0.85);
        }
    }

    @Test
    @DisplayName("Résilience : partition temporaire d'un philosophe puis rétablissement")
    void temporaryPartition() throws Exception {
        InMemoryNetwork net = new InMemoryNetwork(6).latency(0, 3);
        try (SimulatedTable t = new SimulatedTable(5, net, ForkAssignment.neighbours(),
                new TokenNode.Config(100, 10, 1_000), FAST).start()) {
            t.runFor(1_000);
            net.isolate(2);
            long[] during0 = t.meals();
            t.runFor(1_500);
            long[] during1 = t.meals();
            net.heal(2);
            t.runFor(2_000);
            report("partition", t);
            // sûreté toujours garantie ; après rétablissement tout le monde remange
            assertTrue(t.checker.violations().isEmpty());
            long[] end = t.meals();
            for (int i = 0; i < 5; i++) {
                assertTrue(end[i] > during1[i], "P" + i + " doit remanger après rétablissement");
            }
            // NB : pendant la partition, aucune progression n'est garantie : un philosophe qui attend
            // un jeton détenu par P2 garde (s'il est prioritaire) son autre fourchette, et le blocage
            // peut se propager de proche en proche. C'est la limite documentée du protocole.
            System.out.printf("    repas pendant la partition : %s%n", Arrays.toString(
                    java.util.stream.IntStream.range(0, 5).mapToLong(i -> during1[i] - during0[i]).toArray()));
        }
    }
}
