package fr.cytech.philo.core.token;

import java.util.Map;

/**
 * Transfert du jeton (droit exclusif) d'une fourchette.
 *
 * @param fork      fourchette concernée
 * @param seq       numéro de transfert, strictement croissant pour une fourchette : permet au
 *                  destinataire d'ignorer les doublons dus aux retransmissions
 * @param from      émetteur
 * @param to        destinataire
 * @param lamport   estampille de Lamport de l'envoi
 * @param forRequest identifiant de la demande servie (pour les traces)
 * @param completed vue de l'émetteur des demandes terminées (demandeur &rarr; dernier seq terminé),
 *                  piggybackée pour purger rapidement les demandes obsolètes
 */
public record TokenMessage(int fork, long seq, int from, int to, long lamport,
                           String forRequest, Map<Integer, Long> completed) {

    public TokenMessage {
        completed = completed == null ? Map.of() : Map.copyOf(completed);
    }
}
