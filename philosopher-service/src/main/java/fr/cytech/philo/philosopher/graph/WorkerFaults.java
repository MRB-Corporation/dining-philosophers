package fr.cytech.philo.philosopher.graph;

import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/** Injection de pannes côté Worker : latence, échecs aléatoires, indisponibilité. */
@Component
public class WorkerFaults {

    private volatile long delayMs;
    private volatile double failureRate;
    private volatile boolean down;

    public WorkerFaults(PhilosopherProperties p) {
        this.delayMs = p.getGraph().getFaultDelayMs();
        this.failureRate = p.getGraph().getFaultFailureRate();
    }

    public void set(long delayMs, double failureRate, boolean down) {
        this.delayMs = delayMs;
        this.failureRate = failureRate;
        this.down = down;
    }

    public boolean down() {
        return down;
    }

    /** Applique la latence ; renvoie {@code false} si cette tâche doit échouer. */
    public boolean apply() throws InterruptedException {
        if (delayMs > 0) {
            Thread.sleep(delayMs);
        }
        // Échoue avec une probabilité égale à failureRate
        return ThreadLocalRandom.current().nextDouble() >= failureRate;
    }

    public long delayMs() {
        return delayMs;
    }

    public double failureRate() {
        return failureRate;
    }
}
