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
    // synchronized : plusieurs threads (requêtes HTTP) peuvent toucher l'horloge en même temps
    public synchronized long tick() {
        // Règle 1 de Lamport : chaque événement local avance l'horloge de 1
        return ++time;
    }

    /** Réception d'un message portant l'estampille {@code remote}. */
    public synchronized long onReceive(long remote) {
        // Règle 2 : on se recale sur l'horloge distante si elle est en avance, puis +1
        // => l'événement de réception est toujours "après" l'envoi
        time = Math.max(time, remote) + 1;
        return time;
    }

    public synchronized long current() {
        return time;
    }
}
