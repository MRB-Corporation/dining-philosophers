package fr.cytech.philo.philosopher.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/** Configuration d'un philosophe (préfixe {@code philo}). */
@ConfigurationProperties(prefix = "philo")
public class PhilosopherProperties {

    public enum Mode {
        /** Partie 1 : aucune ressource partagée. */
        SPOILED,
        /** Partie 2 : superviseur naïf, une fourchette après l'autre. */
        SUPERVISED_NAIVE,
        /** Partie 3.1 : paire demandée en une fois, superviseur sans verrou. */
        SUPERVISED_UNSAFE,
        /** Partie 3.2 : paire demandée en une fois, superviseur avec verrou. */
        SUPERVISED_LOCKED,
        /** Partie 3.3 : protocole distribué à jetons. */
        TOKEN,
        /** Partie 3.4 : verrous distribués ZooKeeper (Curator). */
        ZOOKEEPER
    }

    /** Identifiant ; -1 = déduit du suffixe du nom d'hôte (pod "philosopher-3" d'un StatefulSet). */
    private int id = -1;
    private int count = 5;
    private Mode mode = Mode.SPOILED;
    private boolean autostart = true;
    /** URL de chaque philosophe, indexée par id (y compris soi-même). */
    private List<String> peers = new ArrayList<>();
    private String monitorUrl = "";
    private String supervisorUrl = "http://localhost:8090";
    private String zookeeperConnect = "localhost:2181";
    /** Règle d'attribution des fourchettes : neighbours | random. */
    private String assignment = "neighbours";
    private long seed = 42;
    private final Timing timing = new Timing();
    private final Token token = new Token();
    private final Http http = new Http();
    private final Graph graph = new Graph();
    private final Kafka kafka = new Kafka();

    // Sous Kubernetes, le pod "philosopher-3" en déduit tout seul qu'il est le philosophe n°3
    public int effectiveId() {
        if (id >= 0) {
            return id;
        }
        String host = System.getenv().getOrDefault("HOSTNAME", "philosopher-0");
        return Integer.parseInt(host.substring(host.lastIndexOf('-') + 1));
    }

    public String peerUrl(int i) {
        if (i < 0 || i >= peers.size()) {
            throw new IllegalStateException("URL du philosophe " + i + " absente de philo.peers");
        }
        String u = peers.get(i).trim();
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    // Sous-sections de configuration (philo.timing.*, philo.token.*, philo.http.*, ...) avec valeurs par défaut
    public static class Timing {
        private long thinkMinMs = 500;
        private long thinkMaxMs = 2000;
        private long eatMinMs = 500;
        private long eatMaxMs = 1500;

        public long getThinkMinMs() { return thinkMinMs; }
        public void setThinkMinMs(long v) { thinkMinMs = v; }
        public long getThinkMaxMs() { return thinkMaxMs; }
        public void setThinkMaxMs(long v) { thinkMaxMs = v; }
        public long getEatMinMs() { return eatMinMs; }
        public void setEatMinMs(long v) { eatMinMs = v; }
        public long getEatMaxMs() { return eatMaxMs; }
        public void setEatMaxMs(long v) { eatMaxMs = v; }
    }

    public static class Token {
        private long retransmitMs = 1000;
        private long tokenRetryMs = 200;
        private int suspectAfter = 5;

        public long getRetransmitMs() { return retransmitMs; }
        public void setRetransmitMs(long v) { retransmitMs = v; }
        public long getTokenRetryMs() { return tokenRetryMs; }
        public void setTokenRetryMs(long v) { tokenRetryMs = v; }
        public int getSuspectAfter() { return suspectAfter; }
        public void setSuspectAfter(int v) { suspectAfter = v; }
    }

    public static class Http {
        private long connectTimeoutMs = 500;
        private long readTimeoutMs = 2000;

        public long getConnectTimeoutMs() { return connectTimeoutMs; }
        public void setConnectTimeoutMs(long v) { connectTimeoutMs = v; }
        public long getReadTimeoutMs() { return readTimeoutMs; }
        public void setReadTimeoutMs(long v) { readTimeoutMs = v; }
    }

    public static class Graph {
        private long timeoutMs = 10_000;
        private int maxAttempts = 3;
        private long faultDelayMs = 0;
        private double faultFailureRate = 0;

        public long getTimeoutMs() { return timeoutMs; }
        public void setTimeoutMs(long v) { timeoutMs = v; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int v) { maxAttempts = v; }
        public long getFaultDelayMs() { return faultDelayMs; }
        public void setFaultDelayMs(long v) { faultDelayMs = v; }
        public double getFaultFailureRate() { return faultFailureRate; }
        public void setFaultFailureRate(double v) { faultFailureRate = v; }
    }

    public static class Kafka {
        private boolean enabled = false;
        private String topic = "philosopher-events";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean v) { enabled = v; }
        public String getTopic() { return topic; }
        public void setTopic(String v) { topic = v; }
    }

    // Getters/setters : nécessaires pour que Spring remplisse l'objet depuis application.yml / variables d'env
    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }
    public Mode getMode() { return mode; }
    public void setMode(Mode mode) { this.mode = mode; }
    public boolean isAutostart() { return autostart; }
    public void setAutostart(boolean autostart) { this.autostart = autostart; }
    public List<String> getPeers() { return peers; }
    public void setPeers(List<String> peers) { this.peers = peers; }
    public String getMonitorUrl() { return monitorUrl; }
    public void setMonitorUrl(String monitorUrl) { this.monitorUrl = monitorUrl; }
    public String getSupervisorUrl() { return supervisorUrl; }
    public void setSupervisorUrl(String supervisorUrl) { this.supervisorUrl = supervisorUrl; }
    public String getZookeeperConnect() { return zookeeperConnect; }
    public void setZookeeperConnect(String zookeeperConnect) { this.zookeeperConnect = zookeeperConnect; }
    public String getAssignment() { return assignment; }
    public void setAssignment(String assignment) { this.assignment = assignment; }
    public long getSeed() { return seed; }
    public void setSeed(long seed) { this.seed = seed; }
    public Timing getTiming() { return timing; }
    public Token getToken() { return token; }
    public Http getHttp() { return http; }
    public Graph getGraph() { return graph; }
    public Kafka getKafka() { return kafka; }
}
