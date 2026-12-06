package fr.cytech.philo.philosopher.graph;

import fr.cytech.philo.core.graph.DegreeResult;
import fr.cytech.philo.core.graph.DegreeTask;
import fr.cytech.philo.core.graph.PartitionData;
import fr.cytech.philo.core.graph.WorkerClient;
import org.springframework.web.client.RestClient;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;

/** Vue HTTP d'un Worker distant, appels asynchrones sur threads virtuels. */
public class HttpWorkerClient implements WorkerClient {

    private final String id;
    private final String baseUrl;
    private final RestClient http;
    private final ExecutorService executor;

    public HttpWorkerClient(String id, String baseUrl, RestClient http, ExecutorService executor) {
        this.id = id;
        this.baseUrl = baseUrl;
        this.http = http;
        this.executor = executor;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public CompletableFuture<DegreeResult> degree(DegreeTask task) {
        return async(() -> http.post().uri(baseUrl + "/graph/worker/degree").body(task)
                .retrieve().body(DegreeResult.class));
    }

    @Override
    public CompletableFuture<Void> load(PartitionData data) {
        return async(() -> {
            http.post().uri(baseUrl + "/graph/worker/load").body(data).retrieve().toBodilessEntity();
            return null;
        });
    }

    @Override
    public CompletableFuture<int[]> expand(String jobId, int partition, int[] frontier) {
        return async(() -> http.post().uri(baseUrl + "/graph/worker/expand")
                .body(new GraphWorkerController.ExpandRequest(jobId, partition, frontier))
                .retrieve().body(int[].class));
    }

    @Override
    public CompletableFuture<Void> unload(String jobId) {
        return async(() -> {
            http.delete().uri(baseUrl + "/graph/worker/jobs/{job}", jobId).retrieve().toBodilessEntity();
            return null;
        });
    }

    // Exécute l'appel HTTP (bloquant) sur un thread virtuel et renvoie tout de suite un CompletableFuture
    private <T> CompletableFuture<T> async(Supplier<T> call) {
        return CompletableFuture.supplyAsync(call, executor);
    }
}
