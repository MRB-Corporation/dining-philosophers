package fr.cytech.philo.philosopher.token;

import fr.cytech.philo.core.token.ReleaseMessage;
import fr.cytech.philo.core.token.Request;
import fr.cytech.philo.core.token.TokenMessage;
import fr.cytech.philo.core.token.TokenNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Points d'entrée du protocole distribué (partie 3.3). Plusieurs messages peuvent être traités
 * en parallèle par Tomcat : {@link TokenNode} sérialise les modifications d'état sous verrou.
 */
@RestController
@RequestMapping("/protocol")
public class ProtocolController {

    private final TokenNode node;
    private final ProtocolFaults faults;

    public ProtocolController(TokenNode node, ProtocolFaults faults) {
        this.node = node;
        this.faults = faults;
    }

    // Chaque endpoint : applique d'abord les pannes simulées (503), puis délègue au TokenNode
    @PostMapping("/request")
    public ResponseEntity<Void> request(@RequestBody Request r) throws InterruptedException {
        if (!faults.admit()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        node.onRequest(r);
        return ResponseEntity.accepted().build();
    }

    /** 200 = accusé de réception du jeton (y compris pour un doublon, ignoré). */
    @PostMapping("/token")
    public ResponseEntity<Void> token(@RequestBody TokenMessage t) throws InterruptedException {
        if (!faults.admit()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        node.onToken(t);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/release")
    public ResponseEntity<Void> release(@RequestBody ReleaseMessage m) throws InterruptedException {
        if (!faults.admit()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        node.onRelease(m);
        return ResponseEntity.accepted().build();
    }

    // État interne du nœud (jetons détenus, file des demandes...) pour le débogage
    @GetMapping("/state")
    public TokenNode.Snapshot state() {
        return node.snapshot();
    }

    @PostMapping("/faults")
    public Map<String, Object> faults(@RequestParam(defaultValue = "0") long delayMs,
                                      @RequestParam(defaultValue = "false") boolean unavailable) {
        faults.set(delayMs, unavailable);
        return Map.of("delayMs", delayMs, "unavailable", unavailable);
    }
}
