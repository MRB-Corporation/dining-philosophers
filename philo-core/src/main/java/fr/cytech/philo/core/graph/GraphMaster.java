package fr.cytech.philo.core.graph;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

/**
 * Master de l'architecture Master–Worker (partie 5).
 *
 * <p><b>Tolérance aux pannes</b> : chaque partition est une tâche idempotente identifiée par
 * (jobId, partition). Si son Worker ne répond pas avant {@code timeout} ou échoue, la tâche est
 * relancée sur le Worker suivant (au plus {@code maxAttempts} fois). Le résultat retenu est le
 * PREMIER résultat valide reçu pour la partition ; un résultat tardif de l'ancien Worker est
 * ignoré &rarr; pas de double comptage même en cas de ré-exécution.
 */
public class GraphMaster {

    public record Stats(long millis, int partitions, int workers, int attempts, int reassignments,
                        List<String> events) { }

    public record DegreeReport(String jobId, int[] degrees, Stats stats) { }

    public record ReachReport(String jobId, int source, int target, boolean reachable, int levels,
                              int visited, Stats stats) { }

    private final List<WorkerClient> workers;
    private final Duration timeout;
    private final int maxAttempts;

    public GraphMaster(List<WorkerClient> workers, Duration timeout, int maxAttempts) {
        if (workers.isEmpty()) {
            throw new IllegalArgumentException("Au moins un Worker est nécessaire");
        }
        this.workers = List.copyOf(workers);
        this.timeout = timeout;
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    // ------------------------------------------------------------------ degrés

    public DegreeReport degrees(Graph g, int partitions) {
        long t0 = System.nanoTime();
        String jobId = "deg-" + UUID.randomUUID();
        Partitioner owner = Partitioner.hash(partitions);
        // 1) Découpage du graphe en une tâche par partition
        List<DegreeTask> tasks = buildDegreeTasks(g, partitions, owner, jobId);

        Run run = new Run();
        // 2) Envoi de toutes les tâches EN PARALLÈLE (un thread virtuel par tâche)
        Map<Integer, DegreeResult> results = new ConcurrentHashMap<>();
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<Void>> all = new ArrayList<>();
            for (DegreeTask task : tasks) {
                all.add(CompletableFuture.runAsync(() -> {
                    // withFailover : si le Worker échoue ou dépasse le timeout, on relance sur un autre
                    DegreeResult r = withFailover(task.partition(), run, (w, attempt) -> w.degree(task));
                    if (!jobId.equals(r.jobId()) || r.partition() != task.partition()) {
                        throw new IllegalStateException("Résultat incohérent pour la partition " + task.partition());
                    }
                    // putIfAbsent : seul le PREMIER résultat d'une partition est gardé (pas de double comptage)
                    results.putIfAbsent(task.partition(), r);   // dédoublonnage
                }, exec));
            }
            // Attend que toutes les partitions aient répondu
            CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).join();
        }

        // 3) Fusion : on recopie les degrés partiels dans le tableau global
        int[] degrees = new int[g.n()];
        for (DegreeResult r : results.values()) {
            for (int i = 0; i < r.vertices().length; i++) {
                degrees[r.vertices()[i]] = r.degrees()[i];   // chaque sommet a UN seul propriétaire
            }
        }
        return new DegreeReport(jobId, degrees, run.stats(t0, partitions));
    }

    static List<DegreeTask> buildDegreeTasks(Graph g, int k, Partitioner owner, String jobId) {
        IntList[] vertices = IntList.array(k);
        IntList[] src = IntList.array(k);
        IntList[] dst = IntList.array(k);
        for (int v = 0; v < g.n(); v++) {
            vertices[owner.ownerOf(v)].add(v);
        }
        // Chaque arc (u,v) est envoyé au propriétaire de u, et aussi à celui de v s'il est différent
        for (int e = 0; e < g.edgeCount(); e++) {
            int u = g.src()[e];
            int v = g.dst()[e];
            int pu = owner.ownerOf(u);
            int pv = owner.ownerOf(v);
            src[pu].add(u);
            dst[pu].add(v);
            if (pv != pu) {                  // arc coupé : répliqué chez l'autre propriétaire
                src[pv].add(u);
                dst[pv].add(v);
            }
        }
        List<DegreeTask> tasks = new ArrayList<>(k);
        for (int p = 0; p < k; p++) {
            tasks.add(new DegreeTask(jobId, p, k, vertices[p].toArray(), src[p].toArray(), dst[p].toArray()));
        }
        return tasks;
    }

    // ------------------------------------------------------------------ accessibilité

    /**
     * BFS parallèle synchronisé par niveaux. Le Master garde l'ensemble des sommets visités
     * (évite de ré-explorer) ; à chaque niveau, la frontière est découpée par propriétaire et
     * chaque Worker renvoie les successeurs des sommets qu'il possède.
     */
    public ReachReport reach(Graph g, int s, int t, int partitions) {
        long t0 = System.nanoTime();
        String jobId = "reach-" + UUID.randomUUID();
        Run run = new Run();
        if (s == t) {
            return new ReachReport(jobId, s, t, true, 0, 1, run.stats(t0, partitions));
        }
        Partitioner owner = Partitioner.hash(partitions);
        // Préparation : pour chaque partition, ses sommets et leurs listes de successeurs
        int[][] csr = g.csr();
        List<PartitionData> data = new ArrayList<>(partitions);
        IntList[] verts = IntList.array(partitions);
        for (int v = 0; v < g.n(); v++) {
            verts[owner.ownerOf(v)].add(v);
        }
        for (int p = 0; p < partitions; p++) {
            int[] vs = verts[p].toArray();
            int[][] adj = new int[vs.length][];
            for (int i = 0; i < vs.length; i++) {
                adj[i] = Arrays.copyOfRange(csr[1], csr[0][vs[i]], csr[0][vs[i] + 1]);
            }
            data.add(new PartitionData(jobId, p, vs, adj));
        }

        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor()) {
            // chargement des partitions
            List<CompletableFuture<Void>> loads = new ArrayList<>();
            for (PartitionData d : data) {
                loads.add(CompletableFuture.runAsync(
                        () -> withFailover(d.partition(), run, (w, a) -> w.load(d).thenApply(x -> Boolean.TRUE)), exec));
            }
            CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).join();

            // BFS niveau par niveau : "visited" est gardé côté Master, "frontier" = sommets du niveau courant
            BitSet visited = new BitSet(g.n());
            visited.set(s);
            int[] frontier = {s};
            int levels = 0;
            while (frontier.length > 0) {
                levels++;
                // On répartit la frontière selon le propriétaire de chaque sommet
                IntList[] byOwner = IntList.array(partitions);
                for (int v : frontier) {
                    byOwner[owner.ownerOf(v)].add(v);
                }
                List<CompletableFuture<int[]>> parts = new ArrayList<>();
                for (int p = 0; p < partitions; p++) {
                    if (byOwner[p].size() == 0) {
                        continue;
                    }
                    final int part = p;
                    final int[] f = byOwner[p].toArray();
                    // Si la partition a changé de Worker (panne), le nouveau doit d'abord la charger (load)
                    parts.add(CompletableFuture.supplyAsync(() -> withFailover(part, run, (w, attempt) ->
                            attempt == 0 && !run.moved(part)
                                    ? w.expand(jobId, part, f)
                                    : w.load(data.get(part)).thenCompose(x -> w.expand(jobId, part, f))), exec));
                }
                IntList next = new IntList();
                for (CompletableFuture<int[]> cf : parts) {
                    for (int v : cf.join()) {
                        // Cible atteinte : on arrête tout de suite
                        if (v == t) {
                            unloadAll(jobId);
                            return new ReachReport(jobId, s, t, true, levels, visited.cardinality() + 1,
                                    run.stats(t0, partitions));
                        }
                        if (!visited.get(v)) {
                            visited.set(v);
                            next.add(v);
                        }
                    }
                }
                frontier = next.toArray();
            }
            unloadAll(jobId);
            return new ReachReport(jobId, s, t, false, levels, visited.cardinality(), run.stats(t0, partitions));
        }
    }

    private void unloadAll(String jobId) {
        for (WorkerClient w : workers) {
            try {
                w.unload(jobId).orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS).exceptionally(e -> null);
            } catch (RuntimeException ignored) {
                // nettoyage best-effort
            }
        }
    }

    // ------------------------------------------------------------------ relance des tâches

    /** Suivi d'une exécution : affectation partition -&gt; worker, compteurs, journal. */
    private final class Run {
        final Map<Integer, Integer> assignment = new ConcurrentHashMap<>();
        final Map<Integer, Boolean> movedPartitions = new ConcurrentHashMap<>();
        final AtomicInteger attempts = new AtomicInteger();
        final AtomicInteger reassignments = new AtomicInteger();
        final List<String> events = Collections.synchronizedList(new ArrayList<>());

        boolean moved(int p) {
            return movedPartitions.getOrDefault(p, false);
        }

        Stats stats(long t0, int partitions) {
            return new Stats((System.nanoTime() - t0) / 1_000_000, partitions, workers.size(),
                    attempts.get(), reassignments.get(), List.copyOf(events));
        }
    }

    private <T> T withFailover(int partition, Run run,
                               BiFunction<WorkerClient, Integer, CompletableFuture<T>> call) {
        // Worker initial : partition p -> worker p mod (nb workers) ; puis on essaie le suivant en cas d'échec
        int start = run.assignment.computeIfAbsent(partition, p -> p % workers.size());
        Throwable last = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            int w = (start + attempt) % workers.size();
            WorkerClient worker = workers.get(w);
            run.attempts.incrementAndGet();
            try {
                // Appel au Worker avec un délai max : au-delà, on le considère en panne
                T r = call.apply(worker, attempt)
                        .orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)
                        .join();
                if (w != start) {
                    run.assignment.put(partition, w);
                    run.movedPartitions.put(partition, false);   // désormais chargée sur w
                }
                return r;
            // Échec ou timeout : on note l'incident et on passe au Worker suivant
            } catch (CompletionException | IllegalStateException e) {
                last = e.getCause() != null ? e.getCause() : e;
                run.reassignments.incrementAndGet();
                run.movedPartitions.put(partition, true);
                String cause = last instanceof java.util.concurrent.TimeoutException
                        ? "timeout" : String.valueOf(last.getMessage());
                run.events.add("partition " + partition + " : échec sur " + worker.id()
                        + " (" + cause + "), relance sur " + workers.get((start + attempt + 1) % workers.size()).id());
            }
        }
        throw new IllegalStateException("Partition " + partition + " : échec après " + maxAttempts
                + " tentatives", last);
    }

    // ------------------------------------------------------------------ utilitaire

    // Petite liste d'int primitifs (évite le coût des Integer d'une ArrayList), doublée quand elle est pleine
    static final class IntList {
        private int[] a = new int[16];
        private int size;

        static IntList[] array(int k) {
            IntList[] r = new IntList[k];
            for (int i = 0; i < k; i++) {
                r[i] = new IntList();
            }
            return r;
        }

        void add(int v) {
            if (size == a.length) {
                a = Arrays.copyOf(a, size * 2);
            }
            a[size++] = v;
        }

        int size() {
            return size;
        }

        int[] toArray() {
            return Arrays.copyOf(a, size);
        }
    }
}
