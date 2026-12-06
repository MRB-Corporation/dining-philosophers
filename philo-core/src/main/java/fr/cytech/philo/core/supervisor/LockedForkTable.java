package fr.cytech.philo.core.supervisor;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Partie 3.2 : la section critique « vérifier F_i et F_j ; si les deux sont libres, réserver les
 * deux, sinon refuser » est exécutée de manière atomique sous un {@link ReentrantLock} équitable.
 *
 * <p>Propriétés :
 * <ul>
 *   <li>exclusion mutuelle : une fourchette n'a qu'un propriétaire ;</li>
 *   <li>pas d'interblocage : tout-ou-rien, un philosophe ne détient jamais une seule fourchette
 *       (la condition « hold and wait » de Coffman est cassée) ;</li>
 *   <li>libération contrôlée : seul le propriétaire peut rendre une fourchette.</li>
 * </ul>
 * La famine reste théoriquement possible (refus répétés si les voisins alternent) : le verrou
 * équitable ordonne l'accès à la section critique, pas l'accès aux fourchettes.
 */
public class LockedForkTable implements ForkTable {

    // owners[i] = id du philosophe qui tient la fourchette i (FREE si libre)
    private final int[] owners;
    // Verrou unique protégeant tout le tableau ; "true" = équitable (premier arrivé, premier servi)
    private final ReentrantLock lock = new ReentrantLock(true);
    private final long raceWindowMillis;

    public LockedForkTable(int forks) {
        this(forks, 0);
    }

    /** {@code raceWindowMillis} : même pause que la version naïve, mais DANS la section critique. */
    public LockedForkTable(int forks, long raceWindowMillis) {
        this.owners = new int[forks];
        Arrays.fill(owners, FREE);
        this.raceWindowMillis = raceWindowMillis;
    }

    @Override
    public int size() {
        return owners.length;
    }

    @Override
    public boolean isAvailable(int fork) {
        checkFork(fork);
        lock.lock();
        try {
            return owners[fork] == FREE;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean take(int fork, int philosopher) {
        checkFork(fork);
        lock.lock();
        try {
            if (owners[fork] != FREE) {
                return false;
            }
            pause();
            owners[fork] = philosopher;
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean release(int fork, int philosopher) {
        checkFork(fork);
        lock.lock();
        try {
            if (owners[fork] != philosopher) {
                return false;
            }
            owners[fork] = FREE;
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean takePair(int philosopher, int a, int b) {
        checkFork(a);
        checkFork(b);
        if (a == b) {
            throw new IllegalArgumentException("Deux fourchettes distinctes sont nécessaires");
        }
        // Début de la section critique : vérification ET réservation se font sans interruption possible
        lock.lock();
        try {
            // Tout-ou-rien : si une seule des deux est prise, on refuse (jamais une seule fourchette)
            if (owners[a] != FREE || owners[b] != FREE) {
                return false;                    // refuser
            }
            pause();
            owners[a] = philosopher;             // réserver les deux
            owners[b] = philosopher;
            return true;
        // finally : le verrou est toujours relâché, même en cas d'exception
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean releasePair(int philosopher, int a, int b) {
        checkFork(a);
        checkFork(b);
        lock.lock();
        try {
            // Seul le propriétaire peut rendre ses fourchettes
            if (owners[a] != philosopher || owners[b] != philosopher) {
                return false;
            }
            owners[a] = FREE;
            owners[b] = FREE;
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Map<Integer, Integer> snapshot() {
        lock.lock();
        try {
            Map<Integer, Integer> m = new LinkedHashMap<>();
            for (int i = 0; i < owners.length; i++) {
                m.put(i, owners[i]);
            }
            return m;
        } finally {
            lock.unlock();
        }
    }

    // Pause optionnelle pour la démo : ici elle est SOUS verrou, donc aucune course n'est possible
    private void pause() {
        if (raceWindowMillis > 0) {
            try {
                Thread.sleep(raceWindowMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
