package fr.cytech.philo.it;

import fr.cytech.philo.core.event.EventSink;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Ajoutée à chaque microservice de test : branche ses événements sur {@link Audit}. */
@Configuration(proxyBeanMethods = false)
public class AuditConfig {

    @Bean
    EventSink auditSink() {
        return Audit::record;
    }
}
