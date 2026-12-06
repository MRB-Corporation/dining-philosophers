package fr.cytech.philo.philosopher.token;

import fr.cytech.philo.core.token.ForkAssignment;
import fr.cytech.philo.core.token.TokenNode;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class TokenConfig {

    @Bean
    HttpTokenTransport httpTokenTransport(RestClient http, PhilosopherProperties p) {
        return new HttpTokenTransport(http, p);
    }

    // Crée le nœud du protocole à jetons de ce philosophe avec ses paramètres de résilience
    @Bean(destroyMethod = "close")
    TokenNode tokenNode(PhilosopherProperties p, HttpTokenTransport transport, ForkAssignment assignment) {
        var t = p.getToken();
        return new TokenNode(p.effectiveId(), p.getCount(), transport, assignment,
                new TokenNode.Config(t.getRetransmitMs(), t.getTokenRetryMs(), t.getSuspectAfter()));
    }
}
