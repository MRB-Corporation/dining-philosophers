package fr.cytech.philo.core.graph;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GraphMasterTest {

    private final List<LocalWorkerClient> workers = new ArrayList<>();

    private List<WorkerClient> workers(int k) {
        for (int i = 0; i < k; i++) {
            workers.add(new LocalWorkerClient("W" + i));
        }
        return new ArrayList<>(workers);
    }

    @AfterEach
    void close() {
        workers.forEach(LocalWorkerClient::close);
    }

    @Test
    @DisplayName("Degrés distribués = degrés séquentiels (plusieurs tailles, partitions, workers)")
    void degreesMatchSequential() {
        GraphMaster master = new GraphMaster(workers(4), Duration.ofSeconds(5), 3);
        for (int k : new int[]{1, 3, 4, 7}) {
            Graph g = Graph.random(2_000, 10_000, k);
            assertArrayEquals(g.sequentialDegrees(), master.degrees(g, k).degrees(), "k=" + k);
        }
    }

    @Test
    @DisplayName("Arcs entre partitions et boucles : aucun double comptage")
    void crossPartitionEdgesCountedOnce() {
        // 0->1 traverse les partitions (k=2, v mod 2), 2->2 est une boucle, 1->3 interne à P1
        Graph g = new Graph(4, new int[]{0, 2, 1}, new int[]{1, 2, 3});
        int[] deg = new GraphMaster(workers(2), Duration.ofSeconds(5), 2).degrees(g, 2).degrees();
        assertArrayEquals(new int[]{1, 2, 2, 1}, deg);
        int sum = 0;
        for (int d : deg) {
            sum += d;
        }
        assertEquals(2 * g.edgeCount(), sum, "lemme des poignées de main : somme des degrés = 2|E|");
    }

    @Test
    @DisplayName("Worker indisponible : ses tâches sont relancées ailleurs, résultat exact")
    void downWorkerTasksAreReassigned() {
        List<WorkerClient> ws = workers(3);
        workers.get(1).down(true);
        Graph g = Graph.random(1_000, 5_000, 11);
        GraphMaster.DegreeReport r = new GraphMaster(ws, Duration.ofSeconds(2), 3).degrees(g, 6);
        assertArrayEquals(g.sequentialDegrees(), r.degrees());
        assertEquals(2, r.stats().reassignments(), "partitions 1 et 4 relancées");
    }

    @Test
    @DisplayName("Worker lent : timeout, relance, et le résultat tardif est ignoré")
    void slowWorkerLateResultIgnored() {
        List<WorkerClient> ws = workers(2);
        workers.get(0).delay(1_500);
        Graph g = Graph.random(500, 2_000, 5);
        GraphMaster.DegreeReport r = new GraphMaster(ws, Duration.ofMillis(300), 3).degrees(g, 2);
        assertArrayEquals(g.sequentialDegrees(), r.degrees());
        assertTrue(r.stats().reassignments() >= 1);
        assertTrue(r.stats().events().get(0).contains("timeout"));
    }

    @Test
    @DisplayName("Tous les workers en panne : échec explicite (pas de résultat faux)")
    void allWorkersDown() {
        List<WorkerClient> ws = workers(2);
        workers.forEach(w -> w.down(true));
        GraphMaster m = new GraphMaster(ws, Duration.ofMillis(200), 2);
        assertThrows(RuntimeException.class, () -> m.degrees(Graph.random(100, 300, 1), 2));
    }

    @Test
    @DisplayName("Pannes aléatoires (30 %) : toujours le bon résultat grâce aux relances")
    void randomFailures() {
        List<WorkerClient> ws = workers(4);
        workers.forEach(w -> w.failureRate(0.3));
        Graph g = Graph.random(3_000, 15_000, 3);
        GraphMaster.DegreeReport r = new GraphMaster(ws, Duration.ofSeconds(2), 8).degrees(g, 8);
        assertArrayEquals(g.sequentialDegrees(), r.degrees());
    }

    @Test
    @DisplayName("Accessibilité distribuée = BFS séquentiel (200 couples s,t)")
    void reachMatchesSequential() {
        Graph g = Graph.random(3_000, 4_000, 9);          // peu dense : réponses mixtes
        GraphMaster m = new GraphMaster(workers(3), Duration.ofSeconds(5), 3);
        Random r = new Random(1);
        int yes = 0;
        for (int i = 0; i < 200; i++) {
            int s = r.nextInt(g.n());
            int t = r.nextInt(g.n());
            boolean expected = g.sequentialReach(s, t);
            assertEquals(expected, m.reach(g, s, t, 4).reachable(), "s=" + s + " t=" + t);
            if (expected) {
                yes++;
            }
        }
        assertTrue(yes > 0 && yes < 200, "le jeu de test contient des cas positifs et négatifs : " + yes);
    }

    @Test
    @DisplayName("Accessibilité avec un worker en panne : partition rechargée ailleurs")
    void reachWithDownWorker() {
        List<WorkerClient> ws = workers(3);
        workers.get(2).down(true);
        Graph g = Graph.random(2_000, 8_000, 4);
        GraphMaster m = new GraphMaster(ws, Duration.ofSeconds(2), 3);
        for (int t = 1; t < 40; t++) {
            assertEquals(g.sequentialReach(0, t), m.reach(g, 0, t, 3).reachable());
        }
    }

    @Test
    @DisplayName("Chemin explicite et absence de chemin")
    void reachSmallGraph() {
        // 0 -> 1 -> 2 -> 3 ; 4 isolé ; 3 -> 0 (cycle)
        Graph g = new Graph(5, new int[]{0, 1, 2, 3}, new int[]{1, 2, 3, 0});
        GraphMaster m = new GraphMaster(workers(2), Duration.ofSeconds(2), 2);
        GraphMaster.ReachReport r = m.reach(g, 0, 3, 2);
        assertTrue(r.reachable());
        assertEquals(3, r.levels());
        assertTrue(!m.reach(g, 0, 4, 2).reachable());
        assertTrue(m.reach(g, 2, 2, 2).reachable(), "k = 0 : tout sommet est accessible depuis lui-même");
    }
}
