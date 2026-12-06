package fr.cytech.philo.philosopher.dining;

import fr.cytech.philo.core.clock.LamportClock;
import fr.cytech.philo.core.dining.ForkAcquirer;
import fr.cytech.philo.core.dining.SpoiledAcquirer;
import fr.cytech.philo.core.dining.TokenAcquirer;
import fr.cytech.philo.core.token.ForkAssignment;
import fr.cytech.philo.core.token.TokenNode;
import fr.cytech.philo.philosopher.config.PhilosopherProperties;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Choix de la stratégie d'obtention des fourchettes selon {@code philo.mode}. */
@Configuration
public class DiningConfig {

    @Bean
    ForkAssignment forkAssignment(PhilosopherProperties p) {
        return ForkAssignment.byName(p.getAssignment(), p.getSeed());
    }

    /** En mode TOKEN, la boucle partage l'horloge de Lamport du protocole (causalité cohérente). */
    @Bean
    LamportClock philosopherClock(PhilosopherProperties p, TokenNode node) {
        return p.getMode() == PhilosopherProperties.Mode.TOKEN ? node.clock() : new LamportClock();
    }

    @Bean
    ForkAcquirer forkAcquirer(PhilosopherProperties p, SupervisorClient supervisor, TokenNode node,
                              ForkAssignment assignment, ObjectProvider<CuratorFramework> zk) {
        int id = p.effectiveId();
        int n = p.getCount();
        // Selon le mode configuré, on injecte la bonne stratégie : le reste du code ne change pas
        return switch (p.getMode()) {
            case SPOILED -> new SpoiledAcquirer();
            case SUPERVISED_NAIVE -> new NaiveSupervisorAcquirer(supervisor, id, n, 50);
            case SUPERVISED_UNSAFE -> new PairSupervisorAcquirer(supervisor, "unsafe", id, n, 100);
            case SUPERVISED_LOCKED -> new PairSupervisorAcquirer(supervisor, "locked", id, n, 100);
            case TOKEN -> new TokenAcquirer(node);
            case ZOOKEEPER -> new ZooKeeperAcquirer(zk.getObject(), id, n, assignment);
        };
    }

    // Client ZooKeeper (Curator), créé uniquement en mode ZOOKEEPER, avec reconnexion exponentielle
    @Bean(initMethod = "start", destroyMethod = "close")
    @ConditionalOnProperty(name = "philo.mode", havingValue = "ZOOKEEPER")
    CuratorFramework curator(PhilosopherProperties p) {
        return CuratorFrameworkFactory.builder()
                .connectString(p.getZookeeperConnect())
                .sessionTimeoutMs(10_000)
                .connectionTimeoutMs(5_000)
                .retryPolicy(new ExponentialBackoffRetry(200, 5))
                .build();
    }
}
