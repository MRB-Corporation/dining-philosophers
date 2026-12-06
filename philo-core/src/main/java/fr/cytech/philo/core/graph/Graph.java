package fr.cytech.philo.core.graph;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Random;

/**
 * Graphe orienté G = (V, E), V = {0..n-1}, stocké en liste d'arcs (src[i] -&gt; dst[i]).
 * Le degré d'un nœud est deg(v) = deg+(v) + deg-(v) (une boucle (v,v) compte pour 2,
 * comme en théorie des graphes non orientés).
 */
public record Graph(int n, int[] src, int[] dst) {

    public Graph {
        if (src.length != dst.length) {
            throw new IllegalArgumentException("src et dst de tailles différentes");
        }
        for (int i = 0; i < src.length; i++) {
            if (src[i] < 0 || src[i] >= n || dst[i] < 0 || dst[i] >= n) {
                throw new IllegalArgumentException("Arc hors bornes : " + src[i] + "->" + dst[i]);
            }
        }
    }

    public int edgeCount() {
        return src.length;
    }

    /** Graphe aléatoire (modèle G(n, m)) reproductible. */
    public static Graph random(int n, int m, long seed) {
        Random r = new Random(seed);
        int[] s = new int[m];
        int[] d = new int[m];
        for (int i = 0; i < m; i++) {
            s[i] = r.nextInt(n);
            d[i] = r.nextInt(n);
        }
        return new Graph(n, s, d);
    }

    /** Référence séquentielle (oracle pour les tests). */
    // Version non distribuée : sert de référence pour vérifier le résultat du Master/Workers
    public int[] sequentialDegrees() {
        int[] deg = new int[n];
        for (int i = 0; i < src.length; i++) {
            deg[src[i]]++;
            deg[dst[i]]++;
        }
        return deg;
    }

    /** Liste d'adjacence sortante au format CSR : offsets (n+1) et cibles. */
    public int[][] csr() {
        // CSR : les successeurs de u sont targets[offsets[u] .. offsets[u+1]-1]
        // 1) compter les arcs sortants de chaque sommet, 2) somme cumulée, 3) ranger les cibles
        int[] offsets = new int[n + 1];
        for (int s : src) {
            offsets[s + 1]++;
        }
        for (int i = 0; i < n; i++) {
            offsets[i + 1] += offsets[i];
        }
        int[] targets = new int[src.length];
        int[] pos = Arrays.copyOf(offsets, n);
        for (int i = 0; i < src.length; i++) {
            targets[pos[src[i]]++] = dst[i];
        }
        return new int[][]{offsets, targets};
    }

    /** BFS séquentiel : existe-t-il un chemin s -&gt; t ? (oracle) */
    public boolean sequentialReach(int s, int t) {
        if (s == t) {
            return true;
        }
        int[][] csr = csr();
        BitSet seen = new BitSet(n);
        // Parcours en largeur classique : file + ensemble des sommets déjà vus
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(s);
        seen.set(s);
        while (!q.isEmpty()) {
            int u = q.poll();
            for (int i = csr[0][u]; i < csr[0][u + 1]; i++) {
                int v = csr[1][i];
                if (v == t) {
                    return true;
                }
                if (!seen.get(v)) {
                    seen.set(v);
                    q.add(v);
                }
            }
        }
        return false;
    }
}
