package fr.cytech.philo.philosopher.token;

import fr.cytech.philo.core.token.DeliveryStatus;
import fr.cytech.philo.core.token.ReleaseMessage;
import fr.cytech.philo.core.token.Request;
import fr.cytech.philo.core.token.TokenMessage;
import fr.cytech.philo.core.token.TokenTransport;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;

/** Transport HTTP du protocole à jetons : POST /protocol/{request|token|release} chez le pair. */
public class HttpTokenTransport implements TokenTransport {

    private final RestClient http;
    private final PhilosopherProperties props;

    public HttpTokenTransport(RestClient http, PhilosopherProperties props) {
        this.http = http;
        this.props = props;
    }

    @Override
    public void sendRequest(int to, Request request) {
        http.post().uri(props.peerUrl(to) + "/protocol/request").body(request).retrieve().toBodilessEntity();
    }

    @Override
    public DeliveryStatus sendToken(int to, TokenMessage token) {
        try {
            // Réponse 2xx reçue = accusé de réception : le jeton appartient désormais au pair
            http.post().uri(props.peerUrl(to) + "/protocol/token").body(token).retrieve().toBodilessEntity();
            return DeliveryStatus.DELIVERED;
        } catch (RuntimeException e) {
            return classify(e);
        }
    }

    @Override
    public void sendRelease(int to, ReleaseMessage release) {
        http.post().uri(props.peerUrl(to) + "/protocol/release").body(release).retrieve().toBodilessEntity();
    }

    /**
     * NOT_DELIVERED uniquement si la connexion TCP n'a jamais été établie (la requête n'a donc pas
     * pu être lue par le pair). Tout le reste — timeout de lecture, connexion coupée, erreur 5xx —
     * est UNKNOWN : le pair a peut-être traité le jeton.
     */
    public static DeliveryStatus classify(Throwable e) {
        // On remonte la chaîne des causes pour trouver une erreur de connexion "certaine"
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof ConnectException || c instanceof UnknownHostException
                    || c instanceof NoRouteToHostException || c instanceof HttpConnectTimeoutException) {
                return DeliveryStatus.NOT_DELIVERED;
            }
        }
        return DeliveryStatus.UNKNOWN;
    }
}
