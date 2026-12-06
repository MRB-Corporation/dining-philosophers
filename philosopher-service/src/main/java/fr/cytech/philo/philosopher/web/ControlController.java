package fr.cytech.philo.philosopher.web;

import fr.cytech.philo.core.event.PhilosopherEvent;
import fr.cytech.philo.philosopher.dining.PhilosopherService;
import fr.cytech.philo.philosopher.events.RecentEventsSink;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

// API de pilotage d'un philosophe : état, démarrage, arrêt, derniers événements
@RestController
@RequestMapping("/api")
public class ControlController {

    private final PhilosopherService service;
    private final RecentEventsSink recent;

    public ControlController(PhilosopherService service, RecentEventsSink recent) {
        this.service = service;
        this.recent = recent;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return service.status();
    }

    @PostMapping("/start")
    public Map<String, Object> start() {
        service.start();
        return service.status();
    }

    @PostMapping("/stop")
    public Map<String, Object> stop() {
        service.stop();
        return service.status();
    }

    @GetMapping("/events")
    public List<PhilosopherEvent> events() {
        return recent.recent();
    }
}
