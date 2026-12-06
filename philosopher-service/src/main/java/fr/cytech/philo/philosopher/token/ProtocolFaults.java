package fr.cytech.philo.philosopher.token;

import org.springframework.stereotype.Component;

/**
 * Injection de pannes côté réception (tests de résilience) :
 * <ul>
 *   <li>{@code delayMs} : retard avant traitement d'un message (réseau lent) ;</li>
 *   <li>{@code unavailable} : le nœud répond 503 sans traiter (indisponibilité / coupure).</li>
 * </ul>
 */
@Component
public class ProtocolFaults {

    // volatile : modifiés par l'endpoint /faults, lus par les threads qui traitent les messages
    private volatile long delayMs;
    private volatile boolean unavailable;

    public long delayMs() {
        return delayMs;
    }

    public boolean unavailable() {
        return unavailable;
    }

    public void set(long delayMs, boolean unavailable) {
        this.delayMs = delayMs;
        this.unavailable = unavailable;
    }

    /** @return {@code false} si le message doit être rejeté (503). */
    public boolean admit() throws InterruptedException {
        long d = delayMs;
        if (d > 0) {
            Thread.sleep(d);
        }
        return !unavailable;
    }
}
