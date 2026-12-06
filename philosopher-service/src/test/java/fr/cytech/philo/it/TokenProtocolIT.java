package fr.cytech.philo.it;

import fr.cytech.philo.core.event.DiningStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Partie 3.3 / 4.2-4.3 : N microservices philosophes réels, protocole à jetons en HTTP.
 * Vérifie sûreté (exclusion mutuelle, en ordre réel ET en ordre de Lamport), vivacité et équité.
 */
class TokenProtocolIT {

    private static final Map<String, Object> FAST = Map.of(
            "philo.mode", "TOKEN",
            "philo.timing.think-min-ms", 0, "philo.timing.think-max-ms", 30,
            "philo.timing.eat-min-ms", 5, "philo.timing.eat-max-ms", 20,
            "philo.token.retransmit-ms", 300,
            "philo.token.token-retry-ms", 50);

    @BeforeEach
    void reset() {
        Audit.reset();
    }

    private static void assertSafeLiveFair(long[] meals, long minMeals, double minJain) {
        assertThat(Audit.violations()).as("exclusion mutuelle (ordre réel)").isEmpty();
        assertThat(Audit.lamportViolations()).as("exclusion mutuelle (ordre de Lamport)").isEmpty();
        assertThat(Arrays.stream(meals).boxed().toList())
                .as("tout le monde mange : " + Arrays.toString(meals)).allMatch(m -> m >= minMeals);
        assertThat(DiningStats.jainIndex(Audit.stats())).as("équité").isGreaterThanOrEqualTo(minJain);
    }

    // 5 vrais microservices, fourchettes voisines : sûreté (aucune violation), vivacité et équité
    @Test
    void fivePhilosophersNeighbourForks() throws Exception {
        try (Cluster c = new Cluster(5, FAST).startAll()) {
            c.startLoops();
            Thread.sleep(8_000);
            c.stopLoops();
            long[] meals = c.meals();
            System.out.println("TokenProtocolIT voisins : repas = " + Arrays.toString(meals) + " stats = " + Audit.stats());
            assertSafeLiveFair(meals, 10, 0.85);
            Map<?, ?> state = c.http.get().uri(c.url(0) + "/protocol/state").retrieve().body(Map.class);
            assertThat(state.get("id")).isEqualTo(0);
        }
    }

    // 6 microservices, paires de fourchettes aléatoires (forte contention) : mêmes garanties
    @Test
    void sixPhilosophersRandomPairsMaximumContention() throws Exception {
        var props = new java.util.HashMap<String, Object>(FAST);
        props.put("philo.assignment", "random");
        props.put("philo.timing.think-max-ms", 0);       // toujours affamés : contention maximale
        try (Cluster c = new Cluster(6, props).startAll()) {
            c.startLoops();
            Thread.sleep(8_000);
            c.stopLoops();
            long[] meals = c.meals();
            System.out.println("TokenProtocolIT aléatoire : repas = " + Arrays.toString(meals));
            assertSafeLiveFair(meals, 5, 0.8);
        }
    }
}
