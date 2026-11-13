package fr.cytech.philo.supervisor;

import fr.cytech.philo.core.supervisor.ForkTable;
import fr.cytech.philo.core.supervisor.LockedForkTable;
import fr.cytech.philo.core.supervisor.NaiveForkTable;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * supervisor-service. Il ne fait AUCUN contrôle global de cohérence : il attribue une fourchette
 * disponible et accepte sa restitution (partie 2), ou une paire (partie 3).
 *
 * <pre>
 * Partie 2  (naïf, fourchette par fourchette)
 *   GET  /v1/forks/{f}/available
 *   POST /v1/forks/{f}/take?philosopher=p        200 accordée | 409 refusée
 *   POST /v1/forks/{f}/release?philosopher=p
 * Partie 3.1 / 3.2 (paire demandée en une fois)
 *   POST /v2/{impl}/acquire   {"philosopher":p,"forks":[a,b]}   impl = unsafe | locked
 *   POST /v2/{impl}/release   {"philosopher":p,"forks":[a,b]}
 * Observation
 *   GET  /forks
 * </pre>
 */
@RestController
public class ForkController {

    public record PairRequest(int philosopher, List<Integer> forks) {
        int a() {
            return forks.get(0);
        }

        int b() {
            return forks.get(1);
        }
    }

    public record Answer(boolean granted, Map<Integer, Integer> owners) { }

    private final NaiveForkTable naive;
    private final LockedForkTable locked;
    private final MeterRegistry metrics;

    public ForkController(NaiveForkTable naive, LockedForkTable locked, MeterRegistry metrics) {
        this.naive = naive;
        this.locked = locked;
        this.metrics = metrics;
    }

    // ------------------------------------------------------------ partie 2

    @GetMapping("/v1/forks/{fork}/available")
    public Map<String, Object> available(@PathVariable int fork) {
        return Map.of("fork", fork, "available", naive.isAvailable(fork));
    }

    @PostMapping("/v1/forks/{fork}/take")
    public ResponseEntity<Answer> take(@PathVariable int fork, @RequestParam int philosopher) {
        return answer("v1", naive.take(fork, philosopher), naive);
    }

    @PostMapping("/v1/forks/{fork}/release")
    public ResponseEntity<Answer> release(@PathVariable int fork, @RequestParam int philosopher) {
        return answer("v1-release", naive.release(fork, philosopher), naive);
    }

    // ------------------------------------------------------------ partie 3

    @PostMapping("/v2/{impl}/acquire")
    public ResponseEntity<Answer> acquirePair(@PathVariable String impl, @RequestBody PairRequest r) {
        validate(r);
        ForkTable t = table(impl);
        return answer("v2-" + impl, t.takePair(r.philosopher(), r.a(), r.b()), t);
    }

    @PostMapping("/v2/{impl}/release")
    public ResponseEntity<Answer> releasePair(@PathVariable String impl, @RequestBody PairRequest r) {
        validate(r);
        ForkTable t = table(impl);
        return answer("v2-" + impl + "-release", t.releasePair(r.philosopher(), r.a(), r.b()), t);
    }

    @GetMapping("/forks")
    public Map<String, Map<Integer, Integer>> forks() {
        return Map.of("naive", naive.snapshot(), "locked", locked.snapshot());
    }

    // ------------------------------------------------------------ utilitaires

    private ForkTable table(String impl) {
        return switch (impl) {
            case "unsafe" -> naive;
            case "locked" -> locked;
            default -> throw new IllegalArgumentException("Implémentation inconnue : " + impl + " (unsafe|locked)");
        };
    }

    private static void validate(PairRequest r) {
        if (r.forks() == null || r.forks().size() != 2) {
            throw new IllegalArgumentException("Il faut exactement deux fourchettes");
        }
    }

    private ResponseEntity<Answer> answer(String api, boolean granted, ForkTable t) {
        metrics.counter("philo.supervisor.requests", "api", api, "granted", String.valueOf(granted)).increment();
        return ResponseEntity.status(granted ? HttpStatus.OK : HttpStatus.CONFLICT)
                .body(new Answer(granted, t.snapshot()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
