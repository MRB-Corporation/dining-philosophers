package fr.cytech.philo.philosopher.graph;

import fr.cytech.philo.core.graph.Graph;
import fr.cytech.philo.core.graph.GraphMaster;
import fr.cytech.philo.core.graph.WorkerClient;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * Rôle Master (partie 5) : le philosophe qui reçoit la requête découpe le graphe et distribue
 * les tâches aux AUTRES philosophes (Workers) via HTTP. Chaque réponse indique si le résultat
 * distribué est identique au calcul séquentiel ({@code verified}).
 */
@RestController
@RequestMapping("/graph/master")
public class GraphMasterController {

    private final PhilosopherProperties props;
    private final RestClient http;
    private final ExecutorService executor;

    public GraphMasterController(PhilosopherProperties props, @Qualifier("graphRestClient") RestClient http,
                                 ExecutorService graphExecutor) {
        this.props = props;
        this.http = http;
        this.executor = graphExecutor;
    }

    /** Workers = tous les philosophes sauf le Master (limité à {@code max} si > 0). */
    List<WorkerClient> workers(int max) {
        List<WorkerClient> ws = new ArrayList<>();
        int self = props.effectiveId();
        for (int i = 0; i < props.getPeers().size(); i++) {
            // Le Master ne se prend pas lui-même comme Worker
            if (i != self && (max <= 0 || ws.size() < max)) {
                ws.add(new HttpWorkerClient("P" + i, props.peerUrl(i), http, executor));
            }
        }
        if (ws.isEmpty()) {
            throw new IllegalStateException("Aucun Worker : renseigner philo.peers");
        }
        return ws;
    }

    private GraphMaster master(int maxWorkers) {
        return new GraphMaster(workers(maxWorkers), Duration.ofMillis(props.getGraph().getTimeoutMs()),
                props.getGraph().getMaxAttempts());
    }

    @PostMapping("/degree")
    public Map<String, Object> degree(@RequestBody Graph g,
                                      @RequestParam(defaultValue = "0") int partitions,
                                      @RequestParam(defaultValue = "0") int workers) {
        return degreeReport(g, partitions, workers);
    }

    @PostMapping("/degree/random")
    public Map<String, Object> degreeRandom(@RequestParam(defaultValue = "10000") int vertices,
                                            @RequestParam(defaultValue = "50000") int edges,
                                            @RequestParam(defaultValue = "1") long seed,
                                            @RequestParam(defaultValue = "0") int partitions,
                                            @RequestParam(defaultValue = "0") int workers) {
        return degreeReport(Graph.random(vertices, edges, seed), partitions, workers);
    }

    @PostMapping("/reach/random")
    public Map<String, Object> reachRandom(@RequestParam(defaultValue = "10000") int vertices,
                                           @RequestParam(defaultValue = "15000") int edges,
                                           @RequestParam(defaultValue = "1") long seed,
                                           @RequestParam int s, @RequestParam int t,
                                           @RequestParam(defaultValue = "0") int partitions,
                                           @RequestParam(defaultValue = "0") int workers) {
        Graph g = Graph.random(vertices, edges, seed);
        GraphMaster m = master(workers);
        int k = partitions > 0 ? partitions : workers(workers).size();
        GraphMaster.ReachReport r = m.reach(g, s, t, k);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("report", r);
        // Vérification : le résultat distribué doit être identique au BFS séquentiel
        out.put("verified", r.reachable() == g.sequentialReach(s, t));
        return out;
    }

    /** Partie 5.7 : temps distribué (HTTP réel) en faisant varier taille et nombre de Workers. */
    @GetMapping("/benchmark")
    public List<Map<String, Object>> benchmark(@RequestParam(defaultValue = "10000,100000") List<Integer> sizes,
                                               @RequestParam(defaultValue = "1,2,4") List<Integer> workers) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int n : sizes) {
            Graph g = Graph.random(n, 5 * n, n);
            long t0 = System.nanoTime();
            int[] seq = g.sequentialDegrees();
            long seqMs = (System.nanoTime() - t0) / 1_000_000;
            for (int w : workers) {
                GraphMaster.DegreeReport r = master(w).degrees(g, w);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("vertices", n);
                row.put("edges", 5 * n);
                row.put("workers", w);
                row.put("distributedMs", r.stats().millis());
                row.put("sequentialMs", seqMs);
                row.put("verified", Arrays.equals(seq, r.degrees()));
                rows.add(row);
            }
        }
        return rows;
    }

    private Map<String, Object> degreeReport(Graph g, int partitions, int maxWorkers) {
        // Par défaut : une partition par Worker
        int k = partitions > 0 ? partitions : workers(maxWorkers).size();
        GraphMaster.DegreeReport r = master(maxWorkers).degrees(g, k);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobId", r.jobId());
        out.put("vertices", g.n());
        out.put("edges", g.edgeCount());
        out.put("stats", r.stats());
        // Comparaison avec le calcul séquentiel pour prouver que le résultat distribué est correct
        out.put("verified", Arrays.equals(r.degrees(), g.sequentialDegrees()));
        out.put("degreeSum", Arrays.stream(r.degrees()).asLongStream().sum());
        if (g.n() <= 1_000) {
            out.put("degrees", r.degrees());
        }
        return out;
    }
}
