package fr.cytech.philo.core.graph;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Logique d'un Worker, indépendante du transport (HTTP ou local). */
public class GraphWorker {

    private final String workerId;
    /** (jobId#partition) -&gt; (sommet -&gt; successeurs) */
    private final Map<String, Map<Integer, int[]>> partitions = new ConcurrentHashMap<>();

    public GraphWorker(String workerId) {
        this.workerId = workerId;
    }

    public String id() {
        return workerId;
    }

    public DegreeResult degree(DegreeTask t) {
        int[] vs = t.vertices();
        int[] deg = new int[vs.length];
        // index(v) = position de v dans la partition, ou -1 si ce Worker ne possède pas v
        java.util.function.IntUnaryOperator index = localIndex(vs);
        for (int e = 0; e < t.src().length; e++) {
            int a = index.applyAsInt(t.src()[e]);
            if (a >= 0) {
                deg[a]++;               // demi-arc sortant d'un sommet possédé
            }
            int b = index.applyAsInt(t.dst()[e]);
            if (b >= 0) {
                deg[b]++;               // demi-arc entrant d'un sommet possédé
            }
        }
        return new DegreeResult(t.jobId(), t.partition(), vs, deg, workerId);
    }

    /**
     * Sommet -&gt; indice local, ou -1 s'il n'est pas possédé. Si les sommets forment une
     * progression arithmétique (cas du partitionnement v mod k ou par blocs), l'indice se calcule
     * en O(1) sans structure ; sinon recherche dichotomique dans le tableau trié.
     */
    static java.util.function.IntUnaryOperator localIndex(int[] vs) {
        if (vs.length == 0) {
            return v -> -1;
        }
        int first = vs[0];
        int stride = vs.length > 1 ? vs[1] - vs[0] : 1;
        boolean arithmetic = stride > 0;
        for (int i = 1; i < vs.length && arithmetic; i++) {
            arithmetic = vs[i] - vs[i - 1] == stride;
        }
        // Sommets régulièrement espacés : indice calculé directement, sans table
        if (arithmetic) {
            int last = vs[vs.length - 1];
            return v -> (v < first || v > last || (v - first) % stride != 0) ? -1 : (v - first) / stride;
        }
        // Cas général : recherche dichotomique pour savoir si v est possédé, puis map pour son indice
        int[] sorted = vs.clone();
        java.util.Arrays.sort(sorted);
        java.util.Map<Integer, Integer> pos = new HashMap<>(vs.length * 2);
        for (int i = 0; i < vs.length; i++) {
            pos.put(vs[i], i);
        }
        return v -> java.util.Arrays.binarySearch(sorted, v) >= 0 ? pos.get(v) : -1;
    }

    /** Charge (de façon idempotente) une partition pour un calcul d'accessibilité. */
    public void load(PartitionData p) {
        Map<Integer, int[]> adj = new HashMap<>(p.vertices().length * 2);
        for (int i = 0; i < p.vertices().length; i++) {
            adj.put(p.vertices()[i], p.adjacency()[i]);
        }
        partitions.put(key(p.jobId(), p.partition()), adj);
    }

    /**
     * Expansion d'un niveau de BFS : successeurs des sommets de la frontière possédés par la
     * partition. Sans état autre que la partition chargée &rarr; idempotent, rejouable.
     */
    public int[] expand(String jobId, int partition, int[] frontier) {
        Map<Integer, int[]> adj = partitions.get(key(jobId, partition));
        if (adj == null) {
            throw new IllegalStateException("Partition non chargée : " + key(jobId, partition));
        }
        // Successeurs de tous les sommets de la frontière, sans doublons
        return Arrays.stream(frontier)
                .flatMap(v -> Arrays.stream(adj.getOrDefault(v, new int[0])))
                .distinct()
                .toArray();
    }

    public void unload(String jobId) {
        partitions.keySet().removeIf(k -> k.startsWith(jobId + "#"));
    }

    private static String key(String jobId, int partition) {
        return jobId + "#" + partition;
    }
}
