package fr.cytech.philo.core.supervisor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Implémentation volontairement NAÏVE (parties 2 et 3.1).
 *
 * <p>Failles assumées (mises en évidence par {@code NaiveForkTableFlawsTest}) :
 * <ol>
 *   <li><b>Check-then-act non atomique</b> : « est-elle libre ? » puis « je la prends » sont deux
 *       étapes séparées ; deux threads HTTP peuvent tous deux voir la fourchette libre et se
 *       l'attribuer (double attribution).</li>
 *   <li><b>Aucun contrôle du propriétaire à la libération</b> : n'importe qui peut libérer la
 *       fourchette d'un autre.</li>
 *   <li><b>Aucune vision globale</b> : le superviseur attribue une fourchette sans savoir si le
 *       philosophe pourra obtenir la seconde &rarr; interblocage possible (chacun tient sa gauche).</li>
 *   <li><b>Pas de bail (lease)</b> : un philosophe qui tombe en panne garde ses fourchettes à vie.</li>
 *   <li><b>Pas de file d'attente</b> : aucune garantie d'équité, famine possible.</li>
 * </ol>
 * Le tableau n'est pas protégé (pas de volatile, pas de verrou) : c'est exactement l'état
 * partagé non protégé d'un contrôleur Spring singleton servi par plusieurs threads Tomcat.
 *
 * <p>{@code raceWindowMillis} élargit artificiellement la fenêtre entre le test et l'écriture
 * pour rendre la course reproductible en test et en démonstration.
 */
public class NaiveForkTable implements ForkTable {

    // Tableau partagé entre threads SANS aucune protection (c'est voulu, pour montrer les failles)
    private final int[] owners;
    private final long raceWindowMillis;

    public NaiveForkTable(int forks) {
        this(forks, 0);
    }

    public NaiveForkTable(int forks, long raceWindowMillis) {
        this.owners = new int[forks];
        java.util.Arrays.fill(owners, FREE);
        this.raceWindowMillis = raceWindowMillis;
    }

    @Override
    public int size() {
        return owners.length;
    }

    @Override
    public boolean isAvailable(int fork) {
        checkFork(fork);
        return owners[fork] == FREE;
    }

    @Override
    public boolean take(int fork, int philosopher) {
        checkFork(fork);
        if (owners[fork] == FREE) {          // (1) test
            pause();                         //     ... un autre thread peut passer ici
            owners[fork] = philosopher;      // (2) action
            return true;
        }
        return false;
    }

    @Override
    public boolean release(int fork, int philosopher) {
        checkFork(fork);
        owners[fork] = FREE;                 // aucune vérification du propriétaire
        return true;
    }

    @Override
    public boolean takePair(int philosopher, int a, int b) {
        checkFork(a);
        checkFork(b);
        // Même faille check-then-act que take() : deux philosophes voisins peuvent réserver en même temps
        if (owners[a] == FREE && owners[b] == FREE) {   // section critique NON protégée
            pause();
            owners[a] = philosopher;
            owners[b] = philosopher;
            return true;
        }
        return false;
    }

    @Override
    public boolean releasePair(int philosopher, int a, int b) {
        release(a, philosopher);
        release(b, philosopher);
        return true;
    }

    @Override
    public Map<Integer, Integer> snapshot() {
        Map<Integer, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < owners.length; i++) {
            m.put(i, owners[i]);
        }
        return m;
    }

    // Élargit la fenêtre entre le test et l'écriture pour rendre la course facile à reproduire
    private void pause() {
        if (raceWindowMillis > 0) {
            try {
                Thread.sleep(raceWindowMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } else {
            Thread.onSpinWait();
        }
    }
}
