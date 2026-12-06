package fr.cytech.philo.core.graph;

import java.util.concurrent.CompletableFuture;

/** Vue du Master sur un Worker (HTTP en production, local en test/benchmark). */
// Toutes les méthodes renvoient des CompletableFuture : appels asynchrones, le Master
// peut interroger plusieurs Workers en parallèle et appliquer un timeout
public interface WorkerClient {

    String id();

    CompletableFuture<DegreeResult> degree(DegreeTask task);

    CompletableFuture<Void> load(PartitionData data);

    CompletableFuture<int[]> expand(String jobId, int partition, int[] frontier);

    CompletableFuture<Void> unload(String jobId);
}
