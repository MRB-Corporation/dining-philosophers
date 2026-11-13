package fr.cytech.philo.core.token;

import java.util.Comparator;
import java.util.List;

/**
 * Demande horodatée diffusée par un philosophe affamé à tous les autres.
 *
 * @param requester identifiant du demandeur
 * @param seq       numéro de la demande chez ce demandeur (1, 2, 3...) — un philosophe n'a
 *                  qu'une demande en cours à la fois
 * @param timestamp estampille de Lamport au moment de la demande
 * @param forks     les deux fourchettes attribuées par la règle {@link ForkAssignment}
 */
public record Request(int requester, long seq, long timestamp, List<Integer> forks) {

    public Request {
        forks = List.copyOf(forks);
    }

    public String id() {
        return requester + "-" + seq;
    }

    public boolean needs(int fork) {
        return forks.contains(fork);
    }

    /**
     * Priorité totale : la plus ancienne estampille gagne, l'identifiant départage les égalités.
     * Ordre identique sur tous les nœuds &rarr; tous s'accordent sur « qui est prioritaire ».
     */
    public static final Comparator<Request> PRIORITY =
            Comparator.comparingLong(Request::timestamp)
                    .thenComparingInt(Request::requester)
                    .thenComparingLong(Request::seq);

    public boolean hasPriorityOver(Request other) {
        return PRIORITY.compare(this, other) < 0;
    }
}
