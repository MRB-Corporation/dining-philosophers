package fr.cytech.philo.core.supervisor;

import java.util.Map;

/**
 * État des fourchettes tenu par le supervisor-service.
 * <p>Deux implémentations :
 * <ul>
 *   <li>{@link NaiveForkTable} : parties 2 et 3.1 — aucune section critique ;</li>
 *   <li>{@link LockedForkTable} : partie 3.2 — sections critiques protégées par un verrou.</li>
 * </ul>
 */
public interface ForkTable {

    // Valeur sentinelle : la fourchette n'appartient à personne
    int FREE = -1;

    int size();

    boolean isAvailable(int fork);

    /** Partie 2 : attribue une fourchette si elle est disponible. */
    boolean take(int fork, int philosopher);

    /** Partie 2 : restitution d'une fourchette. */
    boolean release(int fork, int philosopher);

    /** Partie 3 : demande des deux fourchettes en une seule fois. */
    boolean takePair(int philosopher, int a, int b);

    boolean releasePair(int philosopher, int a, int b);

    /** fourchette -&gt; propriétaire ({@link #FREE} si libre). */
    Map<Integer, Integer> snapshot();

    default void checkFork(int fork) {
        if (fork < 0 || fork >= size()) {
            throw new IllegalArgumentException("Fourchette inconnue : " + fork);
        }
    }
}
