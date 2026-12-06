package fr.cytech.philo.philosopher.dining;

import fr.cytech.philo.core.dining.ForkAcquirer;

import java.util.ArrayList;
import java.util.List;

/**
 * Partie 2 : protocole naïf. Le philosophe demande au superviseur si sa fourchette gauche est
 * libre, la prend, puis recommence pour la droite. Il garde la gauche pendant qu'il attend la
 * droite (« hold and wait ») : si tous démarrent ensemble, interblocage.
 */
public class NaiveSupervisorAcquirer implements ForkAcquirer {

    private final SupervisorClient supervisor;
    private final int id;
    private final int n;
    private final long pollMillis;
    private final List<Integer> held = new ArrayList<>();

    public NaiveSupervisorAcquirer(SupervisorClient supervisor, int id, int n, long pollMillis) {
        this.supervisor = supervisor;
        this.id = id;
        this.n = n;
        this.pollMillis = pollMillis;
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        int left = id;
        int right = (id + 1) % n;
        // Gauche PUIS droite, en gardant la gauche : si les 5 prennent leur gauche en même temps -> interblocage
        grab(left);
        grab(right);
        return List.of(left, right);
    }

    private void grab(int fork) throws InterruptedException {
        while (true) {
            if (supervisor.isAvailable(fork) && supervisor.take(fork, id)) {   // check puis act
                held.add(fork);
                return;
            }
            Thread.sleep(pollMillis);                                       // attente active
        }
    }

    @Override
    public void release() {
        // Rend les fourchettes dans l'ordre inverse de la prise
        for (int i = held.size() - 1; i >= 0; i--) {
            supervisor.release(held.get(i), id);
        }
        held.clear();
    }

    @Override
    public void abort() {
        release();
    }

    @Override
    public String mode() {
        return "SUPERVISED_NAIVE";
    }
}
