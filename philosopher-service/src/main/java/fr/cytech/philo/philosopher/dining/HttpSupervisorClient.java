package fr.cytech.philo.philosopher.dining;

import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

// Implémentation HTTP de SupervisorClient : traduit chaque appel en requête REST vers supervisor-service
@Component
public class HttpSupervisorClient implements SupervisorClient {

    private final RestClient http;
    private final String base;

    public HttpSupervisorClient(RestClient http, PhilosopherProperties props) {
        this.http = http;
        this.base = props.getSupervisorUrl();
    }

    @Override
    public boolean isAvailable(int fork) {
        Map<?, ?> r = http.get().uri(base + "/v1/forks/{f}/available", fork).retrieve().body(Map.class);
        return r != null && Boolean.TRUE.equals(r.get("available"));
    }

    @Override
    public boolean take(int fork, int philosopher) {
        return post(base + "/v1/forks/" + fork + "/take?philosopher=" + philosopher, null);
    }

    @Override
    public void release(int fork, int philosopher) {
        post(base + "/v1/forks/" + fork + "/release?philosopher=" + philosopher, null);
    }

    @Override
    public boolean acquirePair(String impl, int philosopher, int a, int b) {
        return post(base + "/v2/" + impl + "/acquire", Map.of("philosopher", philosopher, "forks", List.of(a, b)));
    }

    @Override
    public void releasePair(String impl, int philosopher, int a, int b) {
        post(base + "/v2/" + impl + "/release", Map.of("philosopher", philosopher, "forks", List.of(a, b)));
    }

    /** 2xx = accordé, 409 = refusé (pas une erreur), autre = exception. */
    private boolean post(String uri, Object body) {
        RestClient.RequestBodySpec spec = http.post().uri(uri);
        if (body != null) {
            spec.body(body);
        }
        return spec.retrieve()
                // 409 ne doit pas lever d'exception : c'est juste un refus normal
                .onStatus(s -> s.value() == 409, (req, res) -> { })
                .toBodilessEntity()
                .getStatusCode()
                .is2xxSuccessful();
    }
}
