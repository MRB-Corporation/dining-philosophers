package fr.cytech.philo.core.clock;

/**
 * Horloge logique de Lamport.
 * <ul>
 *   <li>événement local ou émission : {@code C := C + 1}</li>
 *   <li>réception d'un message estampillé {@code t} : {@code C := max(C, t) + 1}</li>
 * </ul>
 * Garantit : si a -> b (précède causalement) alors C(a) &lt; C(b).
 * Thread-safe : un microservice traite plusieurs requêtes HTTP en parallèle.
 */
public final class LamportClock {

    private long time;

    public LamportClock() {
        this(0);
    }

    public LamportClock(long initial) {
        this.time = initial;
    }

    /** Événement local ou émission d'un message. */
    public synchronized long tick() {
        return ++time;
    }

    /** Réception d'un message portant l'estampille {@code remote}. */
    public synchronized long onReceive(long remote) {
        time = Math.max(time, remote) + 1;
        return time;
    }

    public synchronized long current() {
        return time;
    }
}
