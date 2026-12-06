package fr.cytech.philo.core.graph;

import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Worker en mémoire (tests, benchmark) avec injection de pannes : latence, échec aléatoire,
 * indisponibilité totale. Chaque Worker a son propre pool d'un thread pour simuler une machine.
 */
public class LocalWorkerClient implements WorkerClient, AutoCloseable {

    private final GraphWorker worker;
    private final ExecutorService exec;
    private final Random random = new Random(42);
    private volatile long delayMillis;
    private volatile double failureRate;
    private volatile boolean down;

    public LocalWorkerClient(String id) {
        this(id, 1);
    }

    public LocalWorkerClient(String id, int threads) {
        this.worker = new GraphWorker(id);
        this.exec = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "worker-" + id);
            t.setDaemon(true);
            return t;
        });
    }

    // Réglages d'injection de pannes (style "builder" : renvoient this pour chaîner les appels)
    public LocalWorkerClient delay(long ms) {
        this.delayMillis = ms;
        return this;
    }

    public LocalWorkerClient failureRate(double rate) {
        this.failureRate = rate;
        return this;
    }

    public LocalWorkerClient down(boolean down) {
        this.down = down;
        return this;
    }

    @Override
    public String id() {
        return worker.id();
    }

    @Override
    public CompletableFuture<DegreeResult> degree(DegreeTask task) {
        return call(() -> worker.degree(task));
    }

    @Override
    public CompletableFuture<Void> load(PartitionData data) {
        return call(() -> {
            worker.load(data);
            return null;
        });
    }

    @Override
    public CompletableFuture<int[]> expand(String jobId, int partition, int[] frontier) {
        return call(() -> worker.expand(jobId, partition, frontier));
    }

    @Override
    public CompletableFuture<Void> unload(String jobId) {
        worker.unload(jobId);
        return CompletableFuture.completedFuture(null);
    }

    // Exécute le calcul sur le thread du Worker en simulant les pannes configurées
    // (Worker éteint, latence réseau, échec aléatoire)
    private <T> CompletableFuture<T> call(Supplier<T> s) {
        if (down) {
            return CompletableFuture.failedFuture(new IllegalStateException(id() + " indisponible"));
        }
        return CompletableFuture.supplyAsync(() -> {
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            boolean fail;
            synchronized (random) {
                fail = random.nextDouble() < failureRate;
            }
            if (fail) {
                throw new IllegalStateException(id() + " : panne simulée");
            }
            return s.get();
        }, exec);
    }

    @Override
    public void close() {
        exec.shutdownNow();
    }
}
