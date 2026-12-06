package fr.cytech.philo.core.graph;

/**
 * Partitionnement des SOMMETS en k parties. Chaque sommet a exactement un propriétaire.
 * <ul>
 *   <li>{@link #hash(int)} : v mod k — équilibré pour des identifiants aléatoires ;</li>
 *   <li>{@link #range(int, int)} : blocs contigus — préserve la localité si les ids sont ordonnés.</li>
 * </ul>
 */
@FunctionalInterface
public interface Partitioner {

    int ownerOf(int vertex);

    static Partitioner hash(int k) {
        return v -> v % k;
    }

    static Partitioner range(int n, int k) {
        // Taille d'un bloc arrondie au supérieur (division entière avec plafond)
        int block = (n + k - 1) / k;
        return v -> Math.min(v / block, k - 1);
    }
}
