package fr.cytech.philo.philosopher.dining;

import fr.cytech.philo.core.dining.ForkAcquirer;

import java.util.List;
import java.util.Random;

/**
 * Parties 3.1 et 3.2 : les deux fourchettes sont demandées en une seule requête. En cas de
 * refus (409), nouvelle tentative après un délai aléatoire (évite que deux voisins se
 * resynchronisent indéfiniment).
 */
public class PairSupervisorAcquirer implements ForkAcquirer {

    private final SupervisorClient supervisor;
    private final String impl;
    private final int id;
    private final int n;
    private final long backoffMaxMillis;
    private final Random random;
    private boolean holding;

    public PairSupervisorAcquirer(SupervisorClient supervisor, String impl, int id, int n, long backoffMaxMillis) {
        this.supervisor = supervisor;
        this.impl = impl;
        this.id = id;
        this.n = n;
        this.backoffMaxMillis = Math.max(1, backoffMaxMillis);
        this.random = new Random(id);
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        int a = id;
        int b = (id + 1) % n;
        // Demande tout-ou-rien ; si refus, on réessaie après une attente aléatoire (backoff)
        while (!supervisor.acquirePair(impl, id, a, b)) {
            Thread.sleep(1 + random.nextLong(backoffMaxMillis));
        }
        holding = true;
        return List.of(a, b);
    }

    @Override
    public void release() {
        if (holding) {
            supervisor.releasePair(impl, id, id, (id + 1) % n);
            holding = false;
        }
    }

    @Override
    public void abort() {
        release();
    }

    @Override
    public String mode() {
        return "unsafe".equals(impl) ? "SUPERVISED_UNSAFE" : "SUPERVISED_LOCKED";
    }
}
