package fr.cytech.philo.supervisor;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parties 3.1 / 3.2 de bout en bout : de vraies requêtes HTTP concurrentes, traitées par des
 * threads Tomcat différents. Fenêtre de course de 30 ms pour rendre le défaut reproductible.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"philo.forks=5", "philo.race-window-ms=30"})
class SupervisorConcurrencyIT {

    @Autowired
    TestRestTemplate http;

    /** P0 demande (0,1), P1 demande (1,2) : ils partagent F1. Renvoie le nombre d'accords. */
    private int race(String impl) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<ResponseEntity<Map>>> fs = new ArrayList<>();
        for (int p = 0; p < 2; p++) {
            final int id = p;
            fs.add(ex.submit(() -> {
                go.await();
                return http.postForEntity("/v2/" + impl + "/acquire",
                        Map.of("philosopher", id, "forks", List.of(id, id + 1)), Map.class);
            }));
        }
        go.countDown();
        int granted = 0;
        for (var f : fs) {
            if (f.get().getStatusCode().is2xxSuccessful()) {
                granted++;
            }
        }
        ex.shutdown();
        return granted;
    }

    // SANS verrou : requêtes simultanées => la même fourchette est accordée deux fois (faille)
    @Test
    void withoutLockSharedForkIsGrantedTwice() throws Exception {
        assertThat(race("unsafe")).as("3.1 : double attribution de F1").isEqualTo(2);
    }

    // AVEC verrou : une seule requête simultanée est accordée
    @Test
    void withLockOnlyOneRequestIsGranted() throws Exception {
        assertThat(race("locked")).as("3.2 : section critique atomique").isEqualTo(1);
    }
}
