package fr.cytech.philo.core.token;

import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Réseau simulé pour les tests de protocole : latence aléatoire, pertes de messages, pertes
 * d'accusés (le jeton arrive mais l'émetteur croit à un timeout &rarr; retransmission et doublon),
 * et partitions (nœuds injoignables).
 */
public class InMemoryNetwork {

    private final Map<Integer, TokenNode> nodes = new ConcurrentHashMap<>();
    private final Set<Integer> isolated = ConcurrentHashMap.newKeySet();
    private final Random random;
    private volatile long minDelay;
    private volatile long maxDelay;
    private volatile double dropRate;      // requêtes / releases perdues ; jetons NOT_DELIVERED
    private volatile double lostAckRate;   // jeton livré mais réponse perdue (UNKNOWN)
    final AtomicLong messages = new AtomicLong();
    final AtomicLong dropped = new AtomicLong();
    final AtomicLong lostAcks = new AtomicLong();

    public InMemoryNetwork(long seed) {
        this.random = new Random(seed);
    }

    public InMemoryNetwork latency(long min, long max) {
        this.minDelay = min;
        this.maxDelay = max;
        return this;
    }

    public InMemoryNetwork dropRate(double r) {
        this.dropRate = r;
        return this;
    }

    public InMemoryNetwork lostAckRate(double r) {
        this.lostAckRate = r;
        return this;
    }

    public void isolate(int id) {
        isolated.add(id);
    }

    public void heal(int id) {
        isolated.remove(id);
    }

    public void register(TokenNode node) {
        nodes.put(node.id(), node);
    }

    public TokenTransport transportFor(int self) {
        return new TokenTransport() {
            @Override
            public void sendRequest(int to, Request r) throws Exception {
                deliver(self, to);
                nodes.get(to).onRequest(r);
            }

            @Override
            public DeliveryStatus sendToken(int to, TokenMessage m) {
                try {
                    deliver(self, to);
                } catch (Exception e) {
                    return DeliveryStatus.NOT_DELIVERED;
                }
                nodes.get(to).onToken(m);
                if (chance(lostAckRate)) {
                    lostAcks.incrementAndGet();
                    return DeliveryStatus.UNKNOWN;
                }
                return DeliveryStatus.DELIVERED;
            }

            @Override
            public void sendRelease(int to, ReleaseMessage m) throws Exception {
                deliver(self, to);
                nodes.get(to).onRelease(m);
            }
        };
    }

    private void deliver(int from, int to) throws Exception {
        messages.incrementAndGet();
        if (isolated.contains(from) || isolated.contains(to)) {
            dropped.incrementAndGet();
            throw new java.net.ConnectException("partition " + from + " -> " + to);
        }
        if (chance(dropRate)) {
            dropped.incrementAndGet();
            throw new java.net.ConnectException("message perdu " + from + " -> " + to);
        }
        long d;
        synchronized (random) {
            d = maxDelay <= minDelay ? minDelay : minDelay + random.nextLong(maxDelay - minDelay);
        }
        if (d > 0) {
            Thread.sleep(d);
        }
    }

    private boolean chance(double p) {
        if (p <= 0) {
            return false;
        }
        synchronized (random) {
            return random.nextDouble() < p;
        }
    }
}
