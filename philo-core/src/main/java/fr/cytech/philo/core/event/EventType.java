package fr.cytech.philo.core.event;

/** Événements émis par un philosophe vers le moniteur. */
public enum EventType {
    /** Le philosophe a faim et commence à demander ses fourchettes. */
    HUNGRY,
    /** Le philosophe a obtenu ses fourchettes et mange. */
    EATING,
    /** Le philosophe a fini de manger et a rendu ses fourchettes (retour à la pensée). */
    DONE
}
