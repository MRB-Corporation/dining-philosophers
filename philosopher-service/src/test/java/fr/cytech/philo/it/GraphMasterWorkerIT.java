package fr.cytech.philo.it;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** Partie 5 : Master et Workers sont de vrais microservices philosophes reliés en HTTP. */
class GraphMasterWorkerIT {

    private static final Map<String, Object> PROPS = Map.of(
            "philo.mode", "SPOILED",
            "philo.graph.timeout-ms", 3_000,
            "philo.graph.max-attempts", 3);

    // Vrais microservices : degrés et accessibilité corrects même si un Worker est en panne
    @Test
    @SuppressWarnings("unchecked")
    void degreesAndReachabilityAreCorrectEvenWithAWorkerDown() {
        try (Cluster c = new Cluster(4, PROPS).startAll()) {
            String master = c.url(0);

            Map<String, Object> r = c.http.post()
                    .uri(master + "/graph/master/degree/random?vertices=20000&edges=100000&seed=3")
                    .retrieve().body(Map.class);
            assertThat(r.get("verified")).isEqualTo(true);
            assertThat(((Number) r.get("degreeSum")).longValue()).isEqualTo(200_000L);   // 2|E|

            // P2 tombe : ses partitions sont relancées sur un autre Worker
            c.http.post().uri(c.url(2) + "/graph/worker/faults?down=true").retrieve().toBodilessEntity();
            Map<String, Object> r2 = c.http.post()
                    .uri(master + "/graph/master/degree/random?vertices=20000&edges=100000&seed=4")
                    .retrieve().body(Map.class);
            assertThat(r2.get("verified")).isEqualTo(true);
            Map<String, Object> stats = (Map<String, Object>) r2.get("stats");
            assertThat(((Number) stats.get("reassignments")).intValue()).isPositive();
            System.out.println("Relances : " + stats.get("events"));

            // Worker lent (timeout) : résultat tardif ignoré, résultat final exact
            c.http.post().uri(c.url(2) + "/graph/worker/faults?down=false").retrieve().toBodilessEntity();
            c.http.post().uri(c.url(3) + "/graph/worker/faults?delayMs=5000").retrieve().toBodilessEntity();
            Map<String, Object> r3 = c.http.post()
                    .uri(master + "/graph/master/degree/random?vertices=5000&edges=20000&seed=5")
                    .retrieve().body(Map.class);
            assertThat(r3.get("verified")).isEqualTo(true);
            c.http.post().uri(c.url(3) + "/graph/worker/faults?delayMs=0").retrieve().toBodilessEntity();

            // accessibilité
            Random rnd = new Random(2);
            for (int i = 0; i < 15; i++) {
                Map<String, Object> reach = c.http.post().uri(master + "/graph/master/reach/random?vertices=5000&edges=6000&seed=7&s="
                        + rnd.nextInt(5000) + "&t=" + rnd.nextInt(5000)).retrieve().body(Map.class);
                assertThat(reach.get("verified")).isEqualTo(true);
            }

            List<Map<String, Object>> bench = c.http.get()
                    .uri(master + "/graph/master/benchmark?sizes=10000,50000&workers=1,2,3")
                    .retrieve().body(List.class);
            System.out.println("Benchmark HTTP : " + bench);
            assertThat(bench).hasSize(6).allMatch(row -> Boolean.TRUE.equals(row.get("verified")));
        }
    }
}
