package fr.cytech.philo.core.dining;

import fr.cytech.philo.core.clock.LamportClock;
import fr.cytech.philo.core.event.EventSink;
import fr.cytech.philo.core.event.EventType;
import fr.cytech.philo.core.event.PhilosopherEvent;

import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Boucle infinie Penser --> Avoir faim --> Manger --> Penser, commune à toutes les parties.
 * Les événements sont estampillés par l'horloge de Lamport du philosophe :
 * HUNGRY avant la demande, EATING après obtention, DONE AVANT la libération (ainsi DONE précède
 * causalement l'envoi du jeton et donc le EATING du suivant).
 */
public class PhilosopherLoop implements Runnable {

    public record Timing(long thinkMin, long thinkMax, long eatMin, long eatMax) {
        public Timing {
            if (thinkMin < 0 || eatMin < 0 || thinkMax < thinkMin || eatMax < eatMin) {
                throw new IllegalArgumentException("Durées invalides");
            }
        }
    }

    private final int id;
    private final ForkAcquirer acquirer;
    private final EventSink sink;
    private final LamportClock clock;
    private final Timing timing;
    private final Random random;
    // AtomicLong / volatile : ces champs sont lus par d'autres threads (contrôleur HTTP, stats)
    // pendant que le thread du philosophe les modifie
    private final AtomicLong meals = new AtomicLong();
    private volatile boolean running = true;
    private volatile String phase = "THINKING";

    public PhilosopherLoop(int id, ForkAcquirer acquirer, EventSink sink, LamportClock clock,
                           Timing timing, long seed) {
        this.id = id;
        this.acquirer = acquirer;
        this.sink = sink;
        this.clock = clock;
        this.timing = timing;
        this.random = new Random(seed);
    }

    @Override
    public void run() {
        List<Integer> forks = List.of();
        try {
            while (running && !Thread.currentThread().isInterrupted()) {
                phase = "THINKING";
                sleep(timing.thinkMin(), timing.thinkMax());                     // 1. penser
                phase = "HUNGRY";
                emit(EventType.HUNGRY, List.of());                               // 2. avoir faim
                // Appel bloquant : la stratégie choisie décide quand le philosophe peut manger
                forks = acquirer.acquire();
                phase = "EATING";
                emit(EventType.EATING, forks);                                   // 3. manger
                sleep(timing.eatMin(), timing.eatMax());
                emit(EventType.DONE, forks);                                     // 4. reprendre la pensée
                acquirer.release();
                meals.incrementAndGet();
            }
        } catch (InterruptedException e) {
            // On remet le drapeau d'interruption (bonne pratique Java) puis on sort proprement
            Thread.currentThread().interrupt();
        // finally : nettoyage garanti, quel que soit le moment où le philosophe est arrêté
        } finally {
            if ("EATING".equals(phase)) {
                // Interrompu pendant le repas : il a cessé de manger. Même règle qu'en fonctionnement
                // normal, DONE AVANT de rendre les fourchettes (sinon le voisin qui les reçoit
                // apparaîtrait en violation d'exclusion mutuelle).
                emit(EventType.DONE, forks);
            }
            // S'il attendait ou détenait des fourchettes, on annule/rend tout pour ne bloquer personne
            if ("HUNGRY".equals(phase) || "EATING".equals(phase)) {
                acquirer.abort();
            }
            phase = "STOPPED";
        }
    }

    public void stop() {
        running = false;
    }

    public long meals() {
        return meals.get();
    }

    public String phase() {
        return phase;
    }

    public int id() {
        return id;
    }

    // Chaque événement fait avancer l'horloge de Lamport (clock.tick()) avant d'être publié
    private void emit(EventType type, List<Integer> forks) {
        sink.publish(new PhilosopherEvent(id, type, clock.tick(), System.currentTimeMillis(), forks,
                acquirer.mode()));
    }

    private void sleep(long min, long max) throws InterruptedException {
        // Durée aléatoire dans [min, max] : évite que tous les philosophes soient synchronisés
        long d = max == min ? min : min + (long) (random.nextDouble() * (max - min));
        if (d > 0) {
            Thread.sleep(d);
        }
    }
}
