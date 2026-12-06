package fr.cytech.philo.core.graph;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Banc de performance (partie 5.7) : fait varier le nombre de Workers et la taille du graphe.
 * Exécution : {@code java -cp philo-core.jar fr.cytech.philo.core.graph.GraphBenchmark [latenceMs]}.
 * La latence optionnelle simule le coût réseau d'un appel Master -&gt; Worker.
 */
public final class GraphBenchmark {

    public record Row(int vertices, int edges, int workers, long splitMillis, long degreeMillis,
                      long sequentialMillis, double speedupVsOneWorker) { }

    private GraphBenchmark() { }

    public static List<Row> run(int[] sizes, int[] workerCounts, long latencyMs, int repetitions) {
        List<Row> rows = new ArrayList<>();
        for (int n : sizes) {
            // Graphe aléatoire avec 5 arcs par sommet en moyenne
            Graph g = Graph.random(n, 5 * n, n);
            long seq = median(repetitions, () -> g.sequentialDegrees());
            long oneWorker = -1;
            for (int w : workerCounts) {
                List<LocalWorkerClient> ws = new ArrayList<>();
                for (int i = 0; i < w; i++) {
                    ws.add(new LocalWorkerClient("W" + i).delay(latencyMs));
                }
                GraphMaster master = new GraphMaster(new ArrayList<>(ws), Duration.ofMinutes(5), 1);
                long split = median(repetitions, () ->
                        GraphMaster.buildDegreeTasks(g, w, Partitioner.hash(w), "bench"));
                long[] total = new long[1];
                long dist = median(repetitions, () -> total[0] = master.degrees(g, w).stats().millis());
                ws.forEach(LocalWorkerClient::close);
                // Le temps avec 1 worker sert de référence pour calculer l'accélération (speedup)
                if (oneWorker < 0) {
                    oneWorker = dist;
                }
                rows.add(new Row(n, 5 * n, w, split, dist, seq, dist == 0 ? 1 : (double) oneWorker / dist));
            }
        }
        return rows;
    }

    private static long median(int reps, Runnable r) {
        r.run(); // échauffement JIT
        // On garde la médiane des mesures : moins sensible aux pics (GC, ordonnanceur) que la moyenne
        long[] t = new long[reps];
        for (int i = 0; i < reps; i++) {
            long t0 = System.nanoTime();
            r.run();
            t[i] = (System.nanoTime() - t0) / 1_000_000;
        }
        java.util.Arrays.sort(t);
        return t[reps / 2];
    }

    public static void main(String[] args) {
        long latency = args.length > 0 ? Long.parseLong(args[0]) : 0;
        System.out.printf("CPU disponibles : %d, latence simulée par appel : %d ms%n",
                Runtime.getRuntime().availableProcessors(), latency);
        System.out.println("| sommets | arcs | workers | découpage (ms) | distribué (ms) | séquentiel (ms) | accélération vs 1 worker |");
        System.out.println("|---|---|---|---|---|---|---|");
        for (Row r : run(new int[]{10_000, 100_000, 1_000_000}, new int[]{1, 2, 4, 8}, latency, 5)) {
            System.out.printf("| %,d | %,d | %d | %d | %d | %d | %.2f |%n", r.vertices(), r.edges(), r.workers(),
                    r.splitMillis(), r.degreeMillis(), r.sequentialMillis(), r.speedupVsOneWorker());
        }
    }
}
