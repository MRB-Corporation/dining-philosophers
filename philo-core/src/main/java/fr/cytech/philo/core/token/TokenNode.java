package fr.cytech.philo.core.token;

import fr.cytech.philo.core.clock.LamportClock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Protocole distribué d'exclusion mutuelle multi-ressources par jetons (partie 3.3).
 *
 * <h2>Principe</h2>
 * <ul>
 *   <li>N philosophes, N fourchettes. Au départ P_i possède le jeton de F_i.</li>
 *   <li>Un philosophe affamé obtient deux fourchettes via {@link ForkAssignment}, puis diffuse
 *       une {@link Request} horodatée (Lamport) à tous. Chacun la mémorise dans une file triée
 *       par priorité (estampille, id) &mdash; la même sur tous les nœuds.</li>
 *   <li><b>Règle de transfert</b> : un nœud qui détient le jeton de f et ne mange pas avec f le
 *       cède à la demande la plus prioritaire qu'il connaît et qui a besoin de f. S'il est
 *       lui-même affamé mais moins prioritaire, il cède quand même (même s'il possède déjà
 *       l'autre fourchette) : c'est ce qui casse l'attente circulaire.</li>
 *   <li>Un nœud mange dès qu'il détient les deux jetons. En fin de repas il diffuse un
 *       {@link ReleaseMessage} et redistribue ses jetons selon la même règle.</li>
 * </ul>
 *
 * <h2>Propriétés</h2>
 * <ul>
 *   <li><b>Sûreté</b> : un jeton unique par fourchette, transféré sous verrou, jamais réutilisé
 *       par l'émetteur après l'envoi ; doublons éliminés par numéro de séquence.</li>
 *   <li><b>Absence d'interblocage</b> : la demande globalement la plus prioritaire R* finit par
 *       recevoir chacune de ses fourchettes (tout détenteur qui ne mange pas la lui cède, tout
 *       détenteur qui mange la lui cède à la fin de son repas).</li>
 *   <li><b>Absence de famine / équité</b> : une fois la demande de P reçue par Q, toute nouvelle
 *       demande de Q a une estampille plus grande ; chaque autre philosophe peut donc dépasser P
 *       au plus une fois &rarr; attente bornée par (N-1) repas.</li>
 * </ul>
 *
 * <p>Toute la logique d'état est synchronisée sur {@code this} ; les appels réseau sont faits
 * HORS verrou (sinon deux nœuds qui s'envoient mutuellement un jeton pourraient s'interbloquer
 * au niveau des threads HTTP).
 */
public class TokenNode implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(TokenNode.class.getName());

    public enum State { THINKING, HUNGRY, EATING }

    /** Paramètres de résilience. */
    public record Config(long retransmitMillis, long tokenRetryMillis, int suspectAfterFailures) {
        public static Config defaults() {
            return new Config(1_000, 200, 5);
        }
    }

    private final int id;
    private final int n;
    private final LamportClock clock = new LamportClock();
    private final TokenTransport transport;
    private final ForkAssignment assignment;
    private final Config config;
    private final ExecutorService io = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService timers;

    // ---------- état protégé par "this" ----------
    private State state = State.THINKING;
    private long seq;
    private Request current;
    private CompletableFuture<Request> grant;
    private ScheduledFuture<?> retransmitTask;
    private CompletableFuture<Request> grantToFire;   // complété hors verrou par fireGrant()
    // Jetons de fourchettes que CE nœud possède actuellement
    private final Map<Integer, Long> held = new HashMap<>();       // fourchette -> seq du jeton
    // Jetons envoyés mais pas encore acquittés (gardés pour pouvoir les renvoyer)
    private final Map<Integer, TokenMessage> inTransit = new HashMap<>();
    private final Map<Integer, Long> lastSeq = new HashMap<>();    // dernier seq vu par fourchette
    private final Map<String, Request> pending = new HashMap<>();
    // File des demandes connues, triée par priorité (estampille Lamport puis id) : identique sur tous les nœuds
    private final TreeSet<Request> queue = new TreeSet<>(Request.PRIORITY);
    private final Map<Integer, Long> completed = new HashMap<>(); // demandeur -> dernier seq terminé
    private final Map<Integer, Integer> failures = new HashMap<>();
    private final Set<Integer> suspected = new HashSet<>();
    private long tokensSent;
    private long tokensReceived;
    private long duplicatesIgnored;
    private long meals;
    private volatile boolean closed;

    public TokenNode(int id, int n, TokenTransport transport, ForkAssignment assignment, Config config) {
        if (n < 2) {
            throw new IllegalArgumentException("Il faut au moins 2 philosophes");
        }
        this.id = id;
        this.n = n;
        this.transport = transport;
        this.assignment = assignment;
        this.config = config;
        this.timers = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "token-node-" + id + "-timer");
            t.setDaemon(true);
            return t;
        });
        held.put(id, 0L);      // P_i gère F_i
        lastSeq.put(id, 0L);
    }

    public TokenNode(int id, int n, TokenTransport transport) {
        this(id, n, transport, ForkAssignment.neighbours(), Config.defaults());
    }

    public int id() {
        return id;
    }

    public LamportClock clock() {
        return clock;
    }

    // =====================================================================================
    //  API locale (appelée par la boucle du philosophe)
    // =====================================================================================

    /** Passe à l'état HUNGRY, diffuse la demande ; le futur est complété quand on peut manger. */
    public CompletableFuture<Request> requestForks() {
        Request r;
        List<TokenMessage> transfers;
        CompletableFuture<Request> g;
        synchronized (this) {
            if (state != State.THINKING) {
                throw new IllegalStateException("Demande déjà en cours (état " + state + ")");
            }
            state = State.HUNGRY;
            seq++;
            long ts = clock.tick();
            // Nouvelle demande horodatée avec l'horloge de Lamport
            r = new Request(id, seq, ts, assignment.forksFor(id, n, seq));
            current = r;
            // Futur qui sera complété quand le philosophe aura ses deux jetons
            grant = g = new CompletableFuture<>();
            addRequest(r);
            transfers = dispatch();
        }
        // Hors verrou : diffusion de la demande à tous + envoi des jetons à céder
        broadcastRequest(r);
        transfers.forEach(this::sendToken);
        scheduleRetransmit(r);
        fireGrant();
        return g;
    }

    /** Fin du repas : libère les fourchettes, diffuse RELEASE, redistribue les jetons. */
    public void release() {
        ReleaseMessage msg;
        List<TokenMessage> transfers;
        synchronized (this) {
            if (state != State.EATING) {
                throw new IllegalStateException("release() hors repas (état " + state + ")");
            }
            state = State.THINKING;
            meals++;
            markCompleted(id, current.seq());
            msg = new ReleaseMessage(id, current.seq(), clock.tick());
            current = null;
            grant = null;
            // On ne mange plus : dispatch() cède nos jetons aux demandes les plus prioritaires
            transfers = dispatch();
        }
        // Prévient tout le monde que notre demande est terminée (3 tentatives max par pair)
        broadcast(to -> transport.sendRelease(to, msg), 3);
        transfers.forEach(this::sendToken);
    }

    /** Abandonne une demande (arrêt du philosophe pendant qu'il a faim). */
    public void cancel() {
        ReleaseMessage msg;
        List<TokenMessage> transfers;
        CompletableFuture<Request> g;
        synchronized (this) {
            if (state == State.THINKING) {
                return;
            }
            if (state == State.EATING) {
                meals++;
            }
            if (retransmitTask != null) {
                retransmitTask.cancel(false);
            }
            markCompleted(id, current.seq());
            msg = new ReleaseMessage(id, current.seq(), clock.tick());
            state = State.THINKING;
            current = null;
            g = grant;
            grant = null;
            transfers = dispatch();
        }
        if (g != null) {
            g.cancel(false);
        }
        broadcast(to -> transport.sendRelease(to, msg), 3);
        transfers.forEach(this::sendToken);
    }

    // =====================================================================================
    //  Réception des messages (appelée par les contrôleurs HTTP, potentiellement en parallèle)
    // =====================================================================================

    public void onRequest(Request r) {
        List<TokenMessage> transfers;
        synchronized (this) {
            // Règle de Lamport à la réception + le pair est vivant
            clock.onReceive(r.timestamp());
            heardFrom(r.requester());
            if (isCompleted(r) || pending.containsKey(r.id())) {
                return;                          // doublon (retransmission) ou demande périmée
            }
            addRequest(r);
            transfers = dispatch();
        }
        transfers.forEach(this::sendToken);
        fireGrant();
    }

    /** @return toujours {@code true} (accusé de réception), y compris pour un doublon. */
    public boolean onToken(TokenMessage m) {
        List<TokenMessage> transfers;
        synchronized (this) {
            clock.onReceive(m.lamport());
            heardFrom(m.from());
            m.completed().forEach(this::markCompleted);
            // Anti-doublon : un jeton dont le numéro de séquence est déjà connu est une retransmission
            long last = lastSeq.getOrDefault(m.fork(), -1L);
            if (m.seq() <= last) {
                duplicatesIgnored++;
                return true;
            }
            tokensReceived++;
            lastSeq.put(m.fork(), m.seq());
            // On devient détenteur du jeton ; dispatch() vérifie si on peut maintenant manger
            held.put(m.fork(), m.seq());
            transfers = dispatch();
        }
        transfers.forEach(this::sendToken);
        fireGrant();
        return true;
    }

    public void onRelease(ReleaseMessage m) {
        List<TokenMessage> transfers;
        synchronized (this) {
            clock.onReceive(m.lamport());
            heardFrom(m.requester());
            markCompleted(m.requester(), m.seq());
            transfers = dispatch();
        }
        transfers.forEach(this::sendToken);
        fireGrant();
    }

    // =====================================================================================
    //  Cœur du protocole (sous verrou)
    // =====================================================================================

    /**
     * Applique la règle de transfert à chaque jeton détenu, puis passe en EATING si possible.
     * @return les transferts à effectuer hors verrou
     */
    private List<TokenMessage> dispatch() {
        List<TokenMessage> out = new ArrayList<>();
        // Pour chaque jeton détenu : le garder ou le céder à la demande la plus prioritaire
        for (Integer f : new ArrayList<>(held.keySet())) {
            if (state == State.EATING && current.needs(f)) {
                continue;                                  // on ne cède pas en mangeant
            }
            Request best = bestFor(f);
            if (best == null || best.requester() == id) {
                continue;                                  // personne ou moi-même : je garde
            }
            // On cède le jeton même si on a faim : c'est ce qui empêche l'attente circulaire (interblocage)
            // Le numéro de séquence est incrémenté à chaque transfert
            long next = held.remove(f) + 1;
            lastSeq.put(f, next);
            TokenMessage t = new TokenMessage(f, next, id, best.requester(), clock.tick(), best.id(),
                    new HashMap<>(completed));
            inTransit.put(f, t);
            tokensSent++;
            out.add(t);
        }
        // On a faim et on possède les deux jetons nécessaires : on peut manger
        if (state == State.HUNGRY && held.keySet().containsAll(current.forks())) {
            state = State.EATING;
            if (retransmitTask != null) {
                retransmitTask.cancel(false);
            }
            grantToFire = grant;
        }
        return out;
    }

    /** Demande la plus prioritaire connue ayant besoin de {@code fork}. */
    private Request bestFor(int fork) {
        // La file est triée : la première demande qui a besoin de la fourchette est la plus prioritaire
        // (on ignore les pairs suspectés en panne)
        for (Request r : queue) {
            if (r.needs(fork) && !suspected.contains(r.requester())) {
                return r;
            }
        }
        return null;
    }

    private void addRequest(Request r) {
        // un philosophe n'a qu'une demande en cours : les plus anciennes sont terminées
        if (r.seq() > 1) {
            markCompleted(r.requester(), r.seq() - 1);
        }
        pending.put(r.id(), r);
        queue.add(r);
    }

    private boolean isCompleted(Request r) {
        return completed.getOrDefault(r.requester(), 0L) >= r.seq();
    }

    // Marque les demandes du philosophe jusqu'à upToSeq comme terminées et les retire de la file
    private void markCompleted(int requester, long upToSeq) {
        long prev = completed.getOrDefault(requester, 0L);
        if (upToSeq <= prev) {
            return;
        }
        completed.put(requester, upToSeq);
        queue.removeIf(r -> {
            boolean done = r.requester() == requester && r.seq() <= upToSeq;
            if (done) {
                pending.remove(r.id());
            }
            return done;
        });
    }

    private void heardFrom(int peer) {
        failures.remove(peer);
        suspected.remove(peer);
    }

    // =====================================================================================
    //  Communication (hors verrou) : retransmissions, accusés, suspicion
    // =====================================================================================

    private void sendToken(TokenMessage t) {
        if (!closed) {
            try {
                io.execute(() -> attemptToken(t, 0));
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // nœud arrêté
            }
        }
    }

    // Envoi fiable d'un jeton : on réessaie jusqu'à l'accusé de réception
    private void attemptToken(TokenMessage t, int attempt) {
        if (closed) {
            return;
        }
        DeliveryStatus status;
        try {
            status = transport.sendToken(t.to(), t);
        } catch (RuntimeException e) {
            status = DeliveryStatus.UNKNOWN;
        }
        List<TokenMessage> transfers = List.of();
        boolean retry;
        synchronized (this) {
            TokenMessage inFlight = inTransit.get(t.fork());
            if (inFlight == null || inFlight.seq() != t.seq()) {
                return;                                    // déjà acquitté par une autre tentative
            }
            if (status == DeliveryStatus.DELIVERED) {
                inTransit.remove(t.fork());
                failures.remove(t.to());
                return;
            }
            int fails = failures.merge(t.to(), 1, Integer::sum);
            if (status == DeliveryStatus.NOT_DELIVERED && fails >= config.suspectAfterFailures()) {
                // Non-livraison CERTAINE + pair suspecté : récupérer le jeton est sûr.
                // Après un timeout (UNKNOWN) on ne le fait jamais : le pair l'a peut-être reçu.
                LOG.warning("P" + id + " suspecte P" + t.to() + " et récupère le jeton F" + t.fork());
                suspected.add(t.to());
                inTransit.remove(t.fork());
                held.put(t.fork(), t.seq());
                transfers = dispatch();
                retry = false;
            } else {
                retry = true;
            }
        }
        transfers.forEach(this::sendToken);
        fireGrant();
        // Nouvelle tentative avec attente exponentielle (x2 à chaque essai, plafonnée à 5 s)
        if (retry && !closed) {
            long backoff = Math.min(config.tokenRetryMillis() * (1L << Math.min(attempt, 5)), 5_000);
            try {
                timers.schedule(() -> io.execute(() -> attemptToken(t, attempt + 1)), backoff, TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // nœud arrêté
            }
        }
    }

    /** Complète le futur du repas HORS verrou (les callbacks ne doivent pas tenir le verrou). */
    private void fireGrant() {
        CompletableFuture<Request> g;
        Request r;
        synchronized (this) {
            g = grantToFire;
            r = current;
            grantToFire = null;
        }
        if (g != null) {
            g.complete(r);
        }
    }

    private void broadcastRequest(Request r) {
        broadcast(to -> transport.sendRequest(to, r), 1);
    }

    private interface Send {
        void send(int to) throws Exception;
    }

    private void broadcast(Send s, int attempts) {
        for (int to = 0; to < n; to++) {
            if (to == id || closed) {
                continue;
            }
            final int dest = to;
            execSafely(() -> {
                for (int a = 0; a < attempts; a++) {
                    try {
                        s.send(dest);
                        return;
                    } catch (Exception e) {
                        LOG.log(Level.FINE, "Envoi vers P" + dest + " échoué", e);
                        sleepQuietly(config.tokenRetryMillis());
                    }
                }
            });
        }
    }

    /** Retransmission périodique de la demande tant qu'on a faim (pertes, pairs redémarrés). */
    private synchronized void scheduleRetransmit(Request r) {
        if (closed || state != State.HUNGRY) {
            return;
        }
        retransmitTask = timers.scheduleAtFixedRate(() -> {
            boolean still;
            synchronized (this) {
                still = state == State.HUNGRY && current != null && current.id().equals(r.id());
            }
            if (still) {
                broadcastRequest(r);
            }
        }, config.retransmitMillis(), config.retransmitMillis(), TimeUnit.MILLISECONDS);
    }

    private void execSafely(Runnable r) {
        try {
            io.execute(r);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // nœud arrêté
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // =====================================================================================
    //  Observation
    // =====================================================================================

    public record Snapshot(int id, State state, long lamport, Request current, Map<Integer, Long> heldTokens,
                           List<Integer> inTransit, List<Request> queue, Map<Integer, Long> completed,
                           Set<Integer> suspected, long meals, long tokensSent, long tokensReceived,
                           long duplicatesIgnored) { }

    // Photo de l'état du nœud (exposée en HTTP pour le débogage et les tests)
    public synchronized Snapshot snapshot() {
        return new Snapshot(id, state, clock.current(), current, new LinkedHashMap<>(held),
                new ArrayList<>(inTransit.keySet()), new ArrayList<>(queue), new HashMap<>(completed),
                new HashSet<>(suspected), meals, tokensSent, tokensReceived, duplicatesIgnored);
    }

    public synchronized State state() {
        return state;
    }

    public synchronized Set<Integer> heldForks() {
        return new HashSet<>(held.keySet());
    }

    @Override
    public void close() {
        closed = true;
        timers.shutdownNow();
        io.shutdownNow();
    }
}
