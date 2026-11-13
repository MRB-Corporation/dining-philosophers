package fr.cytech.philo.core.token;

/**
 * Résultat d'un envoi de jeton. La distinction est essentielle pour la sûreté :
 * <ul>
 *   <li>{@link #DELIVERED} : accusé de réception reçu, le jeton appartient au destinataire ;</li>
 *   <li>{@link #NOT_DELIVERED} : certitude que le message n'est pas parti (connexion refusée,
 *       hôte inconnu) &rarr; l'émetteur peut, après suspicion, récupérer le jeton ;</li>
 *   <li>{@link #UNKNOWN} : timeout &mdash; le message a peut-être été reçu. L'émetteur ne doit
 *       JAMAIS réutiliser le jeton (risque de duplication) : il retransmet à l'identique, le
 *       destinataire déduplique grâce au numéro de séquence.</li>
 * </ul>
 */
public enum DeliveryStatus {
    DELIVERED, NOT_DELIVERED, UNKNOWN
}
