package fr.cytech.philo.it;

import fr.cytech.philo.philosopher.PhilosopherApplication;
import fr.cytech.philo.philosopher.dining.PhilosopherService;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Démarre N VRAIS microservices philosophes (contextes Spring Boot complets, Tomcat sur des
 * ports distincts) dans la JVM de test. Ils communiquent uniquement en HTTP.
 */
public class Cluster implements AutoCloseable {

    private final int n;
    private final int[] ports;
    private final Map<String, Object> common;
    private final ConfigurableApplicationContext[] contexts;
    public final RestClient http = RestClient.create();

    public Cluster(int n, Map<String, Object> common) {
        this.n = n;
        this.ports = IntStream.range(0, n).map(i -> freePort()).toArray();
        this.common = common;
        this.contexts = new ConfigurableApplicationContext[n];
    }

    public String url(int i) {
        return "http://localhost:" + ports[i];
    }

    public ConfigurableApplicationContext start(int i) {
        Map<String, Object> p = new HashMap<>();
        p.put("server.port", ports[i]);
        p.put("philo.id", i);
        p.put("philo.count", n);
        p.put("philo.peers", IntStream.range(0, n).mapToObj(this::url).collect(Collectors.joining(",")));
        p.put("philo.monitor-url", "");
        p.put("philo.autostart", false);
        p.put("spring.main.banner-mode", "off");
        p.put("spring.jmx.enabled", false);
        p.put("logging.level.root", "WARN");
        p.put("logging.level.fr.cytech", "WARN");
        p.put("management.endpoints.web.exposure.include", "health");
        p.putAll(common);
        // Passées en arguments de ligne de commande (priorité maximale) : SpringApplicationBuilder.properties()
        // ne pose que des valeurs PAR DÉFAUT, écrasées par application.yml (server.port: ${PORT:8080}, philo.*...).
        String[] args = p.entrySet().stream()
                .map(e -> "--" + e.getKey() + "=" + e.getValue())
                .toArray(String[]::new);
        contexts[i] = new SpringApplicationBuilder(PhilosopherApplication.class, AuditConfig.class)
                .run(args);
        return contexts[i];
    }

    public Cluster startAll() {
        for (int i = 0; i < n; i++) {
            start(i);
        }
        return this;
    }

    public void startLoop(int i) {
        bean(i, PhilosopherService.class).start();
    }

    public void startLoops() {
        for (int i = 0; i < n; i++) {
            if (contexts[i] != null) {
                startLoop(i);
            }
        }
    }

    public void stopLoops() {
        for (ConfigurableApplicationContext c : contexts) {
            if (c != null && c.isActive()) {
                c.getBean(PhilosopherService.class).stop();
            }
        }
    }

    public void stop(int i) {
        if (contexts[i] != null) {
            contexts[i].close();
            contexts[i] = null;
        }
    }

    public <T> T bean(int i, Class<T> type) {
        return contexts[i].getBean(type);
    }

    public long[] meals() {
        long[] m = new long[n];
        for (int i = 0; i < n; i++) {
            m[i] = contexts[i] == null ? -1 : bean(i, PhilosopherService.class).meals();
        }
        return m;
    }

    @Override
    public void close() {
        stopLoops();
        List<ConfigurableApplicationContext> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (contexts[i] != null) {
                l.add(contexts[i]);
                contexts[i] = null;
            }
        }
        l.forEach(ConfigurableApplicationContext::close);
    }

    private static int freePort() {
        try (ServerSocket s = new ServerSocket(0)) {
            s.setReuseAddress(true);
            return s.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
