package fr.cytech.philo.core.token;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests unitaires d'un nœud isolé : le transport est un faux qui enregistre les envois
 * (équivalent d'un mock Mockito, sans dépendance — voir HttpTokenTransportTest pour Mockito).
 */
class TokenNodeTest {

    /** Faux transport : enregistre tout, statut de livraison configurable. */
    static final class RecordingTransport implements TokenTransport {
        final List<Object[]> requests = new CopyOnWriteArrayList<>();
        final List<TokenMessage> tokens = new CopyOnWriteArrayList<>();
        final List<ReleaseMessage> releases = new CopyOnWriteArrayList<>();
        volatile DeliveryStatus status = DeliveryStatus.DELIVERED;

        @Override
        public void sendRequest(int to, Request r) {
            requests.add(new Object[]{to, r});
        }

        @Override
        public DeliveryStatus sendToken(int to, TokenMessage m) {
            tokens.add(m);
            return status;
        }

        @Override
        public void sendRelease(int to, ReleaseMessage m) {
            releases.add(m);
        }
    }

    private final RecordingTransport tx = new RecordingTransport();
    private TokenNode node;

    private TokenNode node(int id, int n) {
        node = new TokenNode(id, n, tx, ForkAssignment.neighbours(), new TokenNode.Config(60_000, 20, 3));
        return node;
    }

    @AfterEach
    void close() {
        if (node != null) {
            node.close();
        }
    }

    private static void await(java.util.function.BooleanSupplier c) throws InterruptedException {
        long end = System.currentTimeMillis() + 3_000;
        while (!c.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(5);
        }
        assertTrue(c.getAsBoolean(), "condition non atteinte");
    }

    private static TokenMessage token(int fork, long seq, int from, int to, long ts) {
        return new TokenMessage(fork, seq, from, to, ts, "x", Map.of());
    }

    @Test
    @DisplayName("Initialement P_i détient le jeton de F_i et pense")
    void initialState() {
        TokenNode p = node(2, 5);
        assertEquals(Set.of(2), p.heldForks());
        assertEquals(TokenNode.State.THINKING, p.state());
    }

    @Test
    @DisplayName("Une demande est horodatée et diffusée aux N-1 autres")
    void requestIsBroadcast() throws Exception {
        TokenNode p = node(0, 5);
        CompletableFuture<Request> g = p.requestForks();
        await(() -> tx.requests.size() == 4);
        Request r = (Request) tx.requests.get(0)[1];
        assertEquals(List.of(0, 1), r.forks());
        assertTrue(r.timestamp() > 0);
        assertFalse(g.isDone(), "P0 n'a que F0, il ne peut pas manger");
        assertEquals(TokenNode.State.HUNGRY, p.state());
    }

    @Test
    @DisplayName("Réception du jeton manquant -> mange")
    void eatsWhenBothTokensHeld() throws Exception {
        TokenNode p = node(0, 5);
        CompletableFuture<Request> g = p.requestForks();
        p.onToken(token(1, 1, 1, 0, 50));
        assertEquals(List.of(0, 1), g.get(1, TimeUnit.SECONDS).forks());
        assertEquals(TokenNode.State.EATING, p.state());
        assertTrue(p.clock().current() > 50, "horloge de Lamport mise à jour à la réception");
    }

    @Test
    @DisplayName("Au repos, cède immédiatement son jeton à un demandeur")
    void idleNodeGivesToken() throws Exception {
        TokenNode p = node(1, 5);
        p.onRequest(new Request(0, 1, 3, List.of(0, 1)));
        await(() -> tx.tokens.size() == 1);
        TokenMessage t = tx.tokens.get(0);
        assertEquals(1, t.fork());
        assertEquals(0, t.to());
        assertEquals(1, t.seq());
        assertEquals(Set.of(), p.heldForks());
    }

    @Test
    @DisplayName("Affamé mais moins prioritaire : cède (casse l'attente circulaire)")
    void hungryLowerPriorityYields() throws Exception {
        TokenNode p = node(1, 5);                          // veut F1,F2 ; détient F1
        p.requestForks();                                  // estampille 1
        p.onRequest(new Request(0, 1, 1, List.of(0, 1)));  // même estampille, id 0 < 1 : P0 prioritaire
        await(() -> tx.tokens.size() == 1);
        assertEquals(0, tx.tokens.get(0).to());
        assertEquals(1, tx.tokens.get(0).fork());
        assertEquals(TokenNode.State.HUNGRY, p.state(), "P1 reste affamé, sans fourchette");
    }

    @Test
    @DisplayName("Affamé et plus prioritaire : garde son jeton")
    void hungryHigherPriorityKeeps() throws Exception {
        TokenNode p = node(1, 5);
        p.requestForks();                                   // ts = 1
        p.onRequest(new Request(0, 1, 50, List.of(0, 1))); // ts=50 : moins prioritaire
        Thread.sleep(100);
        assertTrue(tx.tokens.isEmpty());
        assertEquals(Set.of(1), p.heldForks());
    }

    @Test
    @DisplayName("Ne cède jamais en mangeant ; transmet au plus prioritaire en fin de repas")
    void keepsWhileEatingThenHandsOver() throws Exception {
        TokenNode p = node(0, 5);
        CompletableFuture<Request> g = p.requestForks();
        p.onToken(token(1, 1, 1, 0, 5));
        g.get(1, TimeUnit.SECONDS);
        p.onRequest(new Request(4, 1, 1, List.of(4, 0)));   // très prioritaire mais P0 mange
        p.onRequest(new Request(1, 1, 2, List.of(1, 2)));
        Thread.sleep(100);
        assertTrue(tx.tokens.isEmpty(), "aucun transfert pendant le repas");
        p.release();
        await(() -> tx.tokens.size() == 2);
        assertEquals(4, tx.tokens.stream().filter(t -> t.fork() == 0).findFirst().orElseThrow().to());
        assertEquals(1, tx.tokens.stream().filter(t -> t.fork() == 1).findFirst().orElseThrow().to());
        await(() -> tx.releases.size() == 4);
    }

    @Test
    @DisplayName("Jeton dupliqué (retransmission) ignoré grâce au numéro de séquence")
    void duplicateTokenIgnored() throws Exception {
        TokenNode p = node(0, 5);
        p.requestForks();
        assertTrue(p.onToken(token(1, 1, 1, 0, 5)));
        p.release();
        assertEquals(Set.of(0, 1), p.heldForks());          // personne d'autre n'en veut
        assertTrue(p.onToken(token(1, 1, 1, 0, 5)));         // même seq : doublon, acquitté
        assertEquals(1, p.snapshot().duplicatesIgnored());
    }

    @Test
    @DisplayName("Demande retransmise (même id) mémorisée une seule fois")
    void duplicateRequestIgnored() {
        TokenNode p = node(3, 5);
        Request r = new Request(0, 1, 3, List.of(0, 1));
        p.onRequest(r);
        p.onRequest(r);
        assertEquals(1, p.snapshot().queue().size());
    }

    @Test
    @DisplayName("Une demande arrivée APRÈS son RELEASE est ignorée")
    void staleRequestIgnored() {
        TokenNode p = node(3, 5);
        p.onRelease(new ReleaseMessage(0, 1, 7));
        p.onRequest(new Request(0, 1, 3, List.of(0, 3)));
        assertTrue(p.snapshot().queue().isEmpty());
        assertEquals(Set.of(3), p.heldForks());
    }

    @Test
    @DisplayName("Timeout (UNKNOWN) : le jeton n'est JAMAIS récupéré par l'émetteur")
    void unknownDeliveryNeverReclaims() throws Exception {
        tx.status = DeliveryStatus.UNKNOWN;
        TokenNode p = node(1, 5);
        p.onRequest(new Request(0, 1, 3, List.of(0, 1)));
        await(() -> tx.tokens.size() >= 5);                    // retransmissions
        assertTrue(p.heldForks().isEmpty());
        assertTrue(tx.tokens.stream().allMatch(t -> t.seq() == 1), "retransmission à l'identique");
    }

    @Test
    @DisplayName("Non-livraison certaine répétée : pair suspecté, jeton récupéré")
    void notDeliveredReclaimsAfterSuspicion() throws Exception {
        tx.status = DeliveryStatus.NOT_DELIVERED;
        TokenNode p = node(1, 5);
        p.onRequest(new Request(0, 1, 3, List.of(0, 1)));
        await(() -> p.heldForks().contains(1));
        assertTrue(p.snapshot().suspected().contains(0));
    }

    @Test
    @DisplayName("Erreurs d'usage : double demande, release hors repas")
    void misuse() {
        TokenNode p = node(0, 5);
        assertThrows(IllegalStateException.class, p::release);
        p.requestForks();
        assertThrows(IllegalStateException.class, p::requestForks);
    }
}
