package fr.cytech.philo.supervisor;

import fr.cytech.philo.core.supervisor.LockedForkTable;
import fr.cytech.philo.core.supervisor.NaiveForkTable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class SupervisorApplication {

    public static void main(String[] args) {
        SpringApplication.run(SupervisorApplication.class, args);
    }

    /** Parties 2 et 3.1 : état partagé NON protégé (singleton servi par N threads Tomcat). */
    @Bean
    NaiveForkTable naiveTable(@Value("${philo.forks:5}") int forks,
                              @Value("${philo.race-window-ms:0}") long raceWindow) {
        return new NaiveForkTable(forks, raceWindow);
    }

    /** Partie 3.2 : section critique verrouillée. */
    @Bean
    LockedForkTable lockedTable(@Value("${philo.forks:5}") int forks,
                                @Value("${philo.race-window-ms:0}") long raceWindow) {
        return new LockedForkTable(forks, raceWindow);
    }
}
