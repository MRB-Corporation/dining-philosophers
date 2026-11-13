package fr.cytech.philo.core.supervisor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Partie 2 / 3.1 : jeu de tests qui RECENSE LES FAILLES de la solution naïve.
 * Ces tests passent quand la faille est bien présente (ils documentent le défaut).
 */
class NaiveForkTableFlawsTest {

    @Test
    @DisplayName("Faille 1 : check-then-act — deux philosophes obtiennent la même fourchette")
    void doubleAllocationOfSingleFork() throws Exception {
        NaiveForkTable table = new NaiveForkTable(5, 20);     // fenêtre de course de 20 ms
        int successes = race(10, p -> table.take(0, p));
        assertTrue(successes > 1, "attendu : plusieurs attributions de F0, obtenu " + successes);
    }

    @Test
    @DisplayName("Faille 1 bis (3.1) : demande de paire sans verrou — double attribution")
    void doubleAllocationOfPair() throws Exception {
        NaiveForkTable table = new NaiveForkTable(5, 20);
        // P0 veut (0,1), P1 veut (1,2) : ils partagent F1
        int successes = race(2, p -> table.takePair(p, p, p + 1));
        assertEquals(2, successes, "les deux paires qui partagent F1 ont été accordées");
    }

    @Test
    @DisplayName("Faille 2 : un philosophe peut libérer la fourchette d'un autre")
    void releaseByNonOwnerAccepted() {
        NaiveForkTable table = new NaiveForkTable(5);
        assertTrue(table.take(3, 3));
        assertTrue(table.release(3, 1));                     // P1 libère F3 tenue par P3
        assertTrue(table.isAvailable(3));
        assertTrue(table.take(3, 2));                        // P2 la prend alors que P3 mange
    }

    @Test
    @DisplayName("Faille 3 : interblocage — chacun tient sa fourchette gauche")
    void deadlockWhenEveryoneHoldsLeft() {
        int n = 5;
        NaiveForkTable table = new NaiveForkTable(n);
        for (int p = 0; p < n; p++) {
            assertTrue(table.take(p, p));                    // tous prennent F_p
        }
        for (int p = 0; p < n; p++) {
            assertFalse(table.isAvailable((p + 1) % n));    // personne n'obtient F_(p+1)
        }
        // attente circulaire : P0 attend P1 qui attend P2 ... qui attend P0 : aucune issue
    }

    @Test
    @DisplayName("Faille 4 : pas de bail — un philosophe en panne garde ses fourchettes")
    void crashedPhilosopherKeepsForks() {
        NaiveForkTable table = new NaiveForkTable(5);
        assertTrue(table.take(0, 0));
        // P0 « meurt » sans release : rien ne libère F0
        assertFalse(table.isAvailable(0));
        assertEquals(0, (int) table.snapshot().get(0));
    }

    /** Lance {@code threads} appels simultanés ; renvoie le nombre de succès. */
    static int race(int threads, java.util.function.IntPredicate call) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int p = i;
            fs.add(ex.submit(() -> {
                start.await();
                return call.test(p);
            }));
        }
        start.countDown();
        int ok = 0;
        for (Future<Boolean> f : fs) {
            if (f.get(5, TimeUnit.SECONDS)) {
                ok++;
            }
        }
        ex.shutdownNow();
        return ok;
    }
}
