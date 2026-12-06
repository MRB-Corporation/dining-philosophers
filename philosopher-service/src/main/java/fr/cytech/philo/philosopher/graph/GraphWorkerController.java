package fr.cytech.philo.philosopher.graph;

import fr.cytech.philo.core.graph.DegreeResult;
import fr.cytech.philo.core.graph.DegreeTask;
import fr.cytech.philo.core.graph.GraphWorker;
import fr.cytech.philo.core.graph.PartitionData;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Rôle Worker (partie 5) : tout philosophe peut calculer pour un Master. */
@RestController
@RequestMapping("/graph/worker")
public class GraphWorkerController {

    public record ExpandRequest(String jobId, int partition, int[] frontier) { }

    private final GraphWorker worker;
    private final WorkerFaults faults;

    public GraphWorkerController(GraphWorker worker, WorkerFaults faults) {
        this.worker = worker;
        this.faults = faults;
    }

    @PostMapping("/degree")
    public ResponseEntity<DegreeResult> degree(@RequestBody DegreeTask task) throws InterruptedException {
        ResponseEntity<DegreeResult> refused = refuse();
        return refused != null ? refused : ResponseEntity.ok(worker.degree(task));
    }

    @PostMapping("/load")
    public ResponseEntity<Void> load(@RequestBody PartitionData data) throws InterruptedException {
        ResponseEntity<Void> refused = refuse();
        if (refused != null) {
            return refused;
        }
        worker.load(data);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/expand")
    public ResponseEntity<int[]> expand(@RequestBody ExpandRequest r) throws InterruptedException {
        ResponseEntity<int[]> refused = refuse();
        if (refused != null) {
            return refused;
        }
        try {
            return ResponseEntity.ok(worker.expand(r.jobId(), r.partition(), r.frontier()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();   // partition non chargée ici
        }
    }

    @DeleteMapping("/jobs/{jobId}")
    public ResponseEntity<Void> unload(@PathVariable String jobId) {
        worker.unload(jobId);
        return ResponseEntity.noContent().build();
    }

    // Endpoint de démo : permet de simuler une panne sur ce Worker (latence, échecs, arrêt)
    @PostMapping("/faults")
    public Map<String, Object> faults(@RequestParam(defaultValue = "0") long delayMs,
                                      @RequestParam(defaultValue = "0") double failureRate,
                                      @RequestParam(defaultValue = "false") boolean down) {
        faults.set(delayMs, failureRate, down);
        return Map.of("delayMs", delayMs, "failureRate", failureRate, "down", down);
    }

    // Applique les pannes simulées : 503 si "down", 500 si échec aléatoire, null si on peut traiter
    private <T> ResponseEntity<T> refuse() throws InterruptedException {
        if (faults.down()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (!faults.apply()) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        return null;
    }
}
