package fr.cytech.philo.philosopher;

import fr.cytech.philo.core.token.DeliveryStatus;
import fr.cytech.philo.core.token.TokenMessage;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import fr.cytech.philo.philosopher.token.HttpTokenTransport;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HttpTokenTransportTest {

    private static final TokenMessage TOKEN = new TokenMessage(1, 3, 0, 1, 12, "1-1", Map.of(2, 4L));

    private PhilosopherProperties props() {
        PhilosopherProperties p = new PhilosopherProperties();
        p.setPeers(List.of("http://p0", "http://p1/"));
        return p;
    }

    // Connexion refusée => NOT_DELIVERED (certain que le jeton n'est pas parti)
    @Test
    void connectionRefusedMeansNotDelivered() {
        var e = new ResourceAccessException("I/O", new ConnectException("Connection refused"));
        assertThat(HttpTokenTransport.classify(e)).isEqualTo(DeliveryStatus.NOT_DELIVERED);
        assertThat(HttpTokenTransport.classify(new ResourceAccessException("x",
                new HttpConnectTimeoutException("connect")))).isEqualTo(DeliveryStatus.NOT_DELIVERED);
    }

    // Timeout ou connexion coupée => UNKNOWN (le pair a peut-être reçu le jeton)
    @Test
    void readTimeoutOrResetMeansUnknown() {
        assertThat(HttpTokenTransport.classify(new ResourceAccessException("x", new HttpTimeoutException("read"))))
                .isEqualTo(DeliveryStatus.UNKNOWN);
        assertThat(HttpTokenTransport.classify(new ResourceAccessException("x", new IOException("reset"))))
                .isEqualTo(DeliveryStatus.UNKNOWN);
    }

    // Le jeton est bien envoyé en POST au pair et la réponse 200 donne DELIVERED
    @Test
    void tokenIsPostedToPeerAndAcknowledged() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://p1/protocol/token"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.fork").value(1))
                .andExpect(jsonPath("$.seq").value(3))
                .andRespond(withSuccess());
        HttpTokenTransport tx = new HttpTokenTransport(builder.build(), props());
        assertThat(tx.sendToken(1, TOKEN)).isEqualTo(DeliveryStatus.DELIVERED);
        server.verify();
    }

    // Erreur 5xx => UNKNOWN et non NOT_DELIVERED (le pair a pu traiter le message)
    @Test
    void serverErrorIsUnknownNotNotDelivered() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://p1/protocol/token")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        HttpTokenTransport tx = new HttpTokenTransport(builder.build(), props());
        assertThat(tx.sendToken(1, TOKEN)).isEqualTo(DeliveryStatus.UNKNOWN);
    }
}
