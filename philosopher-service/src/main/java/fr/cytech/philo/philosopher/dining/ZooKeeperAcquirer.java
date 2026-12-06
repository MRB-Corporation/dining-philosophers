package fr.cytech.philo.philosopher.dining;

import fr.cytech.philo.core.dining.ForkAcquirer;
import fr.cytech.philo.core.token.ForkAssignment;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.recipes.locks.InterProcessMutex;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Partie 3.4 : une fourchette = un verrou distribué ZooKeeper (recette Curator
 * {@link InterProcessMutex} : nœuds éphémères séquentiels sous /philo/forks/F).
 * <ul>
 *   <li>Exclusion mutuelle et équité FIFO par fourchette : garanties par ZooKeeper (ordre des
 *       nœuds séquentiels, consensus ZAB).</li>
 *   <li>Pas d'interblocage : les verrous sont pris dans l'ordre CROISSANT des numéros de
 *       fourchette (ordre global des ressources &rarr; pas d'attente circulaire).</li>
 *   <li>Panne d'un philosophe : sa session expire, ses nœuds éphémères disparaissent, les
 *       fourchettes sont libérées automatiquement (ce que le protocole à jetons ne sait pas faire).</li>
 * </ul>
 */
public class ZooKeeperAcquirer implements ForkAcquirer {

    private final CuratorFramework zk;
    private final int id;
    private final int n;
    private final ForkAssignment assignment;
    private final Map<Integer, InterProcessMutex> mutexes = new HashMap<>();
    private final Deque<InterProcessMutex> held = new ArrayDeque<>();
    private long seq;

    public ZooKeeperAcquirer(CuratorFramework zk, int id, int n, ForkAssignment assignment) {
        this.zk = zk;
        this.id = id;
        this.n = n;
        this.assignment = assignment;
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        List<Integer> forks = new ArrayList<>(assignment.forksFor(id, n, ++seq));
        forks.sort(Integer::compareTo);                       // ordre global des ressources
        for (int f : forks) {
            // Un verrou distribué par fourchette (nœud ZooKeeper /philo/forks/F), créé une seule fois
            InterProcessMutex m = mutexes.computeIfAbsent(f, k -> new InterProcessMutex(zk, "/philo/forks/" + k));
            try {
                // Bloque jusqu'à obtenir le verrou (file d'attente FIFO gérée par ZooKeeper)
                m.acquire();
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                abort();
                throw new IllegalStateException("ZooKeeper indisponible", e);
            }
            held.push(m);
        }
        return forks;
    }

    @Override
    public void release() {
        // Pile : on relâche les verrous dans l'ordre inverse de leur prise
        while (!held.isEmpty()) {
            try {
                held.pop().release();
            } catch (Exception e) {
                // session perdue : ZooKeeper a déjà supprimé le nœud éphémère
            }
        }
    }

    @Override
    public void abort() {
        release();
    }

    @Override
    public String mode() {
        return "ZOOKEEPER";
    }
}
