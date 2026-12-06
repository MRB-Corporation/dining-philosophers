package fr.cytech.philo.it;

import fr.cytech.philo.core.event.DiningStats;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Partie 3.4 : même scénario que TokenProtocolIT, avec des verrous distribués ZooKeeper. */
class ZooKeeperIT {

    @BeforeEach
    void reset() {
        Audit.reset();
    }

    // Avec un vrai ZooKeeper : sûreté, absence d'interblocage et équité
    @Test
    void zookeeperLocksGiveSafetyLivenessAndFairness() throws Exception {
        try (TestingServer zk = new TestingServer(true)) {
            Map<String, Object> p = new HashMap<>();
            p.put("philo.mode", "ZOOKEEPER");
            p.put("philo.zookeeper-connect", zk.getConnectString());
            p.put("philo.timing.think-min-ms", 0);
            p.put("philo.timing.think-max-ms", 30);
            p.put("philo.timing.eat-min-ms", 5);
            p.put("philo.timing.eat-max-ms", 20);
            try (Cluster c = new Cluster(5, p).startAll()) {
                c.startLoops();
                Thread.sleep(8_000);
                c.stopLoops();
                long[] meals = c.meals();
                System.out.println("ZooKeeperIT : repas = " + Arrays.toString(meals) + " stats = " + Audit.stats());
                assertThat(Audit.violations()).isEmpty();
                assertThat(Arrays.stream(meals).boxed().toList())
                        .as("tout le monde mange : " + Arrays.toString(meals)).allMatch(m -> m >= 10);
                assertThat(DiningStats.jainIndex(Audit.stats())).isGreaterThanOrEqualTo(0.85);

                // arrêt d'un philosophe : ses verrous éphémères disparaissent, ses voisins continuent
                Audit.reset();
                c.startLoops();
                c.stop(2);
                Thread.sleep(3_000);
                c.stopLoops();
                assertThat(Audit.meals(1)).isPositive();
                assertThat(Audit.meals(3)).isPositive();
            }
        }
    }
}
