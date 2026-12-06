package fr.cytech.philo.it;

import fr.cytech.philo.core.token.TokenNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Partie 4.4 : délais, indisponibilités et coupures de communication. */
class TokenResilienceIT {

    private static Map<String, Object> props() {
        Map<String, Object> p = new HashMap<>();
        p.put("philo.mode", "TOKEN");
        p.put("philo.timing.think-min-ms", 0);
        p.put("philo.timing.think-max-ms", 30);
        p.put("philo.timing.eat-min-ms", 5);
        p.put("philo.timing.eat-max-ms", 20);
        p.put("philo.token.retransmit-ms", 200);
        p.put("philo.token.token-retry-ms", 50);
        p.put("philo.token.suspect-after", 1_000);     // on ne veut pas de récupération ici
        p.put("philo.http.read-timeout-ms", 250);
        return p;
    }

    @BeforeEach
    void reset() {
        Audit.reset();
    }

    // Un pair démarre en retard : seuls ses voisins attendent, puis tout le monde repart
    @Test
    void lateStartingPeerBlocksOnlyItsNeighboursThenEveryoneRecovers() throws Exception {
        try (Cluster c = new Cluster(5, props())) {
            for (int i = 0; i < 4; i++) {
                c.start(i);
            }
            for (int i = 0; i < 4; i++) {
                c.startLoop(i);
            }
            Thread.sleep(2_000);
            // P3 a besoin de F4, dont le jeton est chez P4 (pas encore démarré) : P3 ne peut pas manger.
            // (Ses voisins peuvent aussi finir bloqués par propagation : limite documentée du protocole.)
            assertThat(Audit.meals(3)).isZero();
            assertThat(Audit.violations()).isEmpty();
            c.start(4);
            c.startLoop(4);
            Thread.sleep(4_000);
            c.stopLoops();
            System.out.println("Démarrage tardif : repas = " + Arrays.toString(c.meals()));
            assertThat(Audit.meals(3)).as("la demande retransmise a atteint P4").isPositive();
            assertThat(Audit.meals(4)).isPositive();
            assertThat(Audit.violations()).isEmpty();
        }
    }

    // Pair lent + coupure temporaire : l'exclusion mutuelle n'est jamais violée
    @Test
    void slowPeerAndTemporaryOutageKeepSafety() throws Exception {
        try (Cluster c = new Cluster(5, props()).startAll()) {
            c.startLoops();
            Thread.sleep(1_000);
            // P2 répond en 400 ms > timeout de lecture (250 ms) : accusés perdus -> retransmissions
            c.http.post().uri(c.url(2) + "/protocol/faults?delayMs=400").retrieve().toBodilessEntity();
            Thread.sleep(2_500);
            c.http.post().uri(c.url(2) + "/protocol/faults?delayMs=0").retrieve().toBodilessEntity();
            // P1 coupé du réseau (503) pendant 1,5 s
            c.http.post().uri(c.url(1) + "/protocol/faults?unavailable=true").retrieve().toBodilessEntity();
            Thread.sleep(1_500);
            c.http.post().uri(c.url(1) + "/protocol/faults?unavailable=false").retrieve().toBodilessEntity();
            long[] before = c.meals();
            Thread.sleep(3_000);
            c.stopLoops();
            long[] after = c.meals();
            System.out.println("Pannes : avant=" + Arrays.toString(before) + " après=" + Arrays.toString(after));

            assertThat(Audit.violations()).as("aucune violation malgré timeouts et doublons").isEmpty();
            assertThat(Audit.lamportViolations()).isEmpty();
            long duplicates = c.bean(2, TokenNode.class).snapshot().duplicatesIgnored();
            System.out.println("Doublons ignorés par P2 : " + duplicates);
            for (int i = 0; i < 5; i++) {
                assertThat(after[i]).as("P" + i + " remange après le rétablissement").isGreaterThan(before[i]);
            }
        }
    }
}
