package fr.cytech.philo.core.dining;

import fr.cytech.philo.core.token.Request;
import fr.cytech.philo.core.token.TokenNode;

import java.util.List;
import java.util.concurrent.ExecutionException;

/** Partie 3.3 : adaptateur entre la boucle du philosophe et le protocole à jetons. */
public final class TokenAcquirer implements ForkAcquirer {

    private final TokenNode node;

    public TokenAcquirer(TokenNode node) {
        this.node = node;
    }

    @Override
    public List<Integer> acquire() throws InterruptedException {
        try {
            // requestForks() renvoie un Future (asynchrone) ; get() bloque le philosophe
            // jusqu'à ce que le nœud ait reçu tous les jetons de fourchettes nécessaires
            Request r = node.requestForks().get();
            return r.forks();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        // Demande annulée (arrêt du philosophe) : traduite en interruption pour sortir de la boucle
        } catch (java.util.concurrent.CancellationException e) {
            throw new InterruptedException("demande annulée");
        }
    }

    @Override
    public void release() {
        node.release();
    }

    @Override
    public void abort() {
        node.cancel();
    }

    @Override
    public String mode() {
        return "TOKEN";
    }
}
