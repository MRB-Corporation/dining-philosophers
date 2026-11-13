package fr.cytech.philo.philosopher.graph;

import fr.cytech.philo.core.graph.GraphWorker;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class GraphConfig {

    @Bean
    GraphWorker graphWorker(PhilosopherProperties p) {
        return new GraphWorker("P" + p.effectiveId());
    }

    @Bean(destroyMethod = "shutdownNow")
    ExecutorService graphExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
