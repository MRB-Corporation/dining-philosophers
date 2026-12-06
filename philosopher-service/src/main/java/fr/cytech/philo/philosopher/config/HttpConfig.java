package fr.cytech.philo.philosopher.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.Executors;

/**
 * Clients HTTP avec délais explicites : sans timeout, un pair bloqué bloquerait les threads
 * de l'émetteur indéfiniment.
 */
@Configuration
public class HttpConfig {

    // Client HTTP par défaut (@Primary) pour les messages du protocole, avec timeouts courts
    @Bean
    @Primary
    RestClient restClient(RestClient.Builder builder, PhilosopherProperties p) {
        return builder.requestFactory(factory(p.getHttp().getConnectTimeoutMs(), p.getHttp().getReadTimeoutMs()))
                .build();
    }

    /** Les tâches de graphe sont plus longues : délai de lecture propre. */
    @Bean
    @Qualifier("graphRestClient")
    RestClient graphRestClient(RestClient.Builder builder, PhilosopherProperties p) {
        return builder.requestFactory(factory(p.getHttp().getConnectTimeoutMs(), p.getGraph().getTimeoutMs()))
                .build();
    }

    static JdkClientHttpRequestFactory factory(long connectMs, long readMs) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectMs))
                // Threads virtuels (Java 21) : beaucoup d'appels simultanés pour un coût très faible
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        JdkClientHttpRequestFactory f = new JdkClientHttpRequestFactory(client);
        f.setReadTimeout(Duration.ofMillis(readMs));
        return f;
    }
}
