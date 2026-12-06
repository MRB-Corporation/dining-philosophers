package fr.cytech.philo.core.token;

import java.util.List;
import java.util.Random;

/**
 * Règle d'attribution automatique des deux fourchettes d'une demande.
 * Le protocole accepte n'importe quelle paire (pas de contrainte de voisinage).
 */
@FunctionalInterface
public interface ForkAssignment {

    List<Integer> forksFor(int philosopher, int forkCount, long requestSeq);

    /** Règle par défaut : F_i et F_(i+1) mod N (table ronde classique). */
    static ForkAssignment neighbours() {
        return (p, n, seq) -> List.of(p, (p + 1) % n);
    }

    /**
     * Paire quelconque, tirée de façon déterministe à partir de (philosophe, seq, graine) :
     * deux nœuds qui rejouent la même demande obtiennent la même paire.
     */
    static ForkAssignment randomPair(long seed) {
        return (p, n, seq) -> {
            Random r = new Random(seed * 31 + p * 1_000_003L + seq);
            int a = r.nextInt(n);
            // Astuce : on tire b parmi n-1 valeurs puis on "saute" a, donc b est toujours différent de a
            int b = r.nextInt(n - 1);
            if (b >= a) {
                b++;
            }
            return List.of(Math.min(a, b), Math.max(a, b));
        };
    }

    static ForkAssignment byName(String name, long seed) {
        return switch (name.toLowerCase()) {
            case "neighbours", "neighbors", "voisins" -> neighbours();
            case "random", "aleatoire" -> randomPair(seed);
            default -> throw new IllegalArgumentException("Règle inconnue : " + name);
        };
    }
}
