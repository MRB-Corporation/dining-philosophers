package fr.cytech.philo.core.dining;

import java.util.List;

/**
 * Stratégie d'obtention des fourchettes. Une implémentation par partie du projet :
 * gâtés (1), superviseur naïf (2), superviseur paire non verrouillée (3.1) / verrouillée (3.2),
 * jetons distribués (3.3), ZooKeeper (3.4).
 */
// Patron "Stratégie" : PhilosopherLoop ne sait pas COMMENT on obtient les fourchettes,
// on change d'algorithme (partie du projet) simplement en changeant d'implémentation
public interface ForkAcquirer {

    /** Bloque jusqu'à obtention des fourchettes ; renvoie les fourchettes obtenues. */
    List<Integer> acquire() throws InterruptedException;

    /** Rend les fourchettes obtenues par le dernier {@link #acquire()}. */
    void release();

    /** Appelé si le philosophe s'arrête pendant {@link #acquire()}. */
    default void abort() { }

    String mode();
}
