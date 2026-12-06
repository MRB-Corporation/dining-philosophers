package fr.cytech.philo.philosopher.dining;

import fr.cytech.philo.core.clock.LamportClock;
import fr.cytech.philo.core.dining.ForkAcquirer;
import fr.cytech.philo.core.dining.PhilosopherLoop;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import fr.cytech.philo.philosopher.events.EventBus;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** Cycle de vie de la boucle du philosophe (démarrage automatique ou via /api/start). */
@Service
public class PhilosopherService {

    private static final Logger LOG = LoggerFactory.getLogger(PhilosopherService.class);

    private final PhilosopherProperties props;
    private final ForkAcquirer acquirer;
    private final EventBus bus;
    private final LamportClock clock;
    private PhilosopherLoop loop;
    private Thread thread;

    public PhilosopherService(PhilosopherProperties props, ForkAcquirer acquirer, EventBus bus, LamportClock clock) {
        this.props = props;
        this.acquirer = acquirer;
        this.bus = bus;
        this.clock = clock;
    }

    // Appelée par Spring une fois l'application complètement démarrée
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        LOG.info("Philosophe P{} prêt (mode {}, {} philosophes)", props.effectiveId(), props.getMode(), props.getCount());
        if (props.isAutostart()) {
            start();
        }
    }

    public synchronized boolean start() {
        if (thread != null && thread.isAlive()) {
            return false;
        }
        // Crée la boucle du philosophe avec la stratégie injectée ; les événements partent vers l'EventBus
        var t = props.getTiming();
        loop = new PhilosopherLoop(props.effectiveId(), acquirer, bus::publish, clock,
                new PhilosopherLoop.Timing(t.getThinkMinMs(), t.getThinkMaxMs(), t.getEatMinMs(), t.getEatMaxMs()),
                props.getSeed() + props.effectiveId());
        // La boucle tourne dans son propre thread, à côté des threads HTTP de Spring
        thread = Thread.ofPlatform().name("philosopher-" + props.effectiveId()).start(loop);
        return true;
    }

    // @PreDestroy : arrêt propre à l'extinction du service (stop + interruption + attente max 3 s)
    @PreDestroy
    public synchronized void stop() {
        if (loop != null) {
            loop.stop();
            thread.interrupt();
            try {
                thread.join(3_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public synchronized Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", props.effectiveId());
        m.put("mode", props.getMode());
        m.put("running", thread != null && thread.isAlive());
        m.put("phase", loop == null ? "NOT_STARTED" : loop.phase());
        m.put("meals", loop == null ? 0 : loop.meals());
        m.put("lamport", clock.current());
        return m;
    }

    public synchronized long meals() {
        return loop == null ? 0 : loop.meals();
    }
}
