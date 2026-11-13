package fr.cytech.philo.philosopher.dining;

/** Accès au supervisor-service (interface pour pouvoir le simuler avec Mockito). */
public interface SupervisorClient {

    boolean isAvailable(int fork);

    boolean take(int fork, int philosopher);

    void release(int fork, int philosopher);

    /** @param impl {@code unsafe} (3.1) ou {@code locked} (3.2) */
    boolean acquirePair(String impl, int philosopher, int a, int b);

    void releasePair(String impl, int philosopher, int a, int b);
}
