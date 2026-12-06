package fr.cytech.philo.core.event;

import java.util.Comparator;
import java.util.List;

/**
 * Événement émis par un philosophe.
 *
 * @param philosopherId identifiant du philosophe
 * @param type          HUNGRY, EATING ou DONE
 * @param lamport       horloge logique locale du philosophe au moment de l'événement
 * @param wallClock     heure physique (ms) — uniquement indicative (horloges non synchronisées)
 * @param forks         fourchettes concernées (vide pour les philosophes « gâtés »)
 * @param mode          stratégie utilisée (SPOILED, TOKEN, ZOOKEEPER, ...)
 */
public record PhilosopherEvent(int philosopherId,
                               EventType type,
                               long lamport,
                               long wallClock,
                               List<Integer> forks,
                               String mode) {

    public PhilosopherEvent {
        // Copie immuable : l'événement ne peut plus être modifié après sa création
        forks = forks == null ? List.of() : List.copyOf(forks);
    }

    /**
     * Ordre total de Lamport : (horloge, identifiant). C'est l'ordre utilisé par le moniteur
     * pour reconstruire un historique cohérent avec la causalité.
     */
    public static final Comparator<PhilosopherEvent> LAMPORT_ORDER =
            Comparator.comparingLong(PhilosopherEvent::lamport)
                    // Égalité d'horloge => on départage par l'id pour obtenir un ordre TOTAL
                    .thenComparingInt(PhilosopherEvent::philosopherId)
                    .thenComparing(PhilosopherEvent::type);

    /** Ordre physique (utile uniquement quand toutes les horloges sont sur la même machine). */
    public static final Comparator<PhilosopherEvent> WALL_CLOCK_ORDER =
            Comparator.comparingLong(PhilosopherEvent::wallClock)
                    .thenComparing(LAMPORT_ORDER);
}
