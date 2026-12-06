package fr.cytech.philo.philosopher;

import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

// Point d'entrée du microservice philosophe ; charge la configuration "philo.*" dans PhilosopherProperties
@SpringBootApplication
@EnableConfigurationProperties(PhilosopherProperties.class)
public class PhilosopherApplication {

    public static void main(String[] args) {
        SpringApplication.run(PhilosopherApplication.class, args);
    }
}
