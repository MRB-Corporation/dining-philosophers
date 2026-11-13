# Le dîner des philosophes en microservices

Projet Spring Boot 3.3 / Java 21 : du comportement naïf à l'exclusion mutuelle distribuée,
comparaison avec ZooKeeper, calcul Master–Worker sur un graphe et chaîne DevOps complète.

Rapport technique : [`docs/RAPPORT.md`](docs/RAPPORT.md).

## Structure

| Module | Rôle | Parties |
|---|---|---|
| `philo-core` | Algorithmes **sans Spring** : horloge de Lamport, tables de fourchettes (naïve / verrouillée), protocole à jetons, boucle du philosophe, Master–Worker | 1 → 5 |
| `monitor-service` | Reçoit HUNGRY / EATING / DONE (HTTP ou Kafka), reconstruit l'historique dans l'ordre de Lamport, détecte violations et interblocage, tableau de bord web | 1, 6 |
| `supervisor-service` | Superviseur des fourchettes : API naïve (v1), paire sans verrou (v2/unsafe), paire avec verrou (v2/locked) | 2, 3.1, 3.2 |
| `philosopher-service` | Un philosophe = une instance. Stratégie choisie par `philo.mode`. Expose aussi les rôles Master et Worker | 1 → 5 |
| `deploy/`, `Dockerfile`, `docker-compose.yml`, `.github/workflows/ci.yml` | Docker, Kafka, Kubernetes, CI/CD, Prometheus | 6 |

Modes du philosophe (`PHILO_MODE`) :

| Mode | Partie |
|---|---|
| `SPOILED` | 1 – philosophes gâtés |
| `SUPERVISED_NAIVE` | 2 – superviseur naïf, fourchette par fourchette |
| `SUPERVISED_UNSAFE` | 3.1 – paire demandée d'un coup, section critique non protégée |
| `SUPERVISED_LOCKED` | 3.2 – section critique verrouillée |
| `TOKEN` | 3.3 – protocole distribué à jetons |
| `ZOOKEEPER` | 3.4 – verrous distribués ZooKeeper (Curator) |

## Démarrage

Prérequis : JDK 21, Maven 3.9 (Docker pour la partie 6).

```bash
# compilation + tests unitaires (surefire) + tests d'intégration / concurrence / résilience (failsafe)
mvn verify

# sans Docker : moniteur + superviseur + 5 philosophes en local
./scripts/run-local.sh TOKEN 5          # puis http://localhost:8080
.\scripts\run-local.ps1 TOKEN 5         # Windows PowerShell (après mvn package -DskipTests)

# avec Docker : tout (Kafka, ZooKeeper, Prometheus inclus) — seul Docker est requis,
# la compilation Maven a lieu dans l'image. Mode TOKEN par défaut. Tableau de bord : http://localhost:8080
docker compose up --build
PHILO_MODE=ZOOKEEPER docker compose up --build      # autre mode (bash / macOS / Linux)
# Windows PowerShell :  $env:PHILO_MODE="ZOOKEEPER"; docker compose up --build
docker compose down                                  # tout arrêter

# Kubernetes
kubectl apply -k deploy/k8s             # tableau de bord : http://<nœud>:30080
```

## API principales

| Service | Endpoint | Rôle |
|---|---|---|
| monitor | `GET /` | tableau de bord |
| monitor | `POST /api/events`, `GET /api/events`, `/api/philosophers`, `/api/summary`, `/api/violations` | événements, historique (ordre de Lamport), état, équité, violations |
| supervisor | `GET /v1/forks/{f}/available`, `POST /v1/forks/{f}/take\|release?philosopher=p` | partie 2 |
| supervisor | `POST /v2/{unsafe\|locked}/acquire\|release` `{"philosopher":p,"forks":[a,b]}` | parties 3.1 / 3.2 |
| philosopher | `GET /api/status`, `POST /api/start\|stop`, `GET /api/events` | contrôle |
| philosopher | `POST /protocol/request\|token\|release`, `GET /protocol/state`, `POST /protocol/faults` | protocole à jetons + injection de pannes |
| philosopher | `POST /graph/master/degree/random`, `POST /graph/master/reach/random?s=&t=`, `GET /graph/master/benchmark` | rôle Master |
| philosopher | `POST /graph/worker/degree\|load\|expand`, `POST /graph/worker/faults` | rôle Worker + injection de pannes |
| tous | `/actuator/health`, `/actuator/prometheus` | supervision |

Exemple, démontrer la course de la partie 3.1 :

```bash
for p in 0 1; do curl -s -XPOST localhost:8090/v2/unsafe/acquire -H 'Content-Type: application/json' \
  -d "{\"philosopher\":$p,\"forks\":[$p,$((p+1))]}" & done; wait   # deux 200 : F1 attribuée deux fois
```

## Tests

| Type | Où | Lancement |
|---|---|---|
| Unitaires (JUnit 5) | `philo-core/src/test` (protocole, tables, graphe, horloges) | `mvn test` |
| Unitaires (JUnit 5 + Mockito + MockMvc) | `*/src/test/**/*Test.java` | `mvn test` |
| Intégration, concurrence, résilience | `*/src/test/**/*IT.java` (clusters de vrais microservices, ZooKeeper embarqué, Kafka via Testcontainers) | `mvn verify` |
| Benchmark Master–Worker | `philo-core` : `GraphBenchmark` | `java -cp philo-core/target/classes fr.cytech.philo.core.graph.GraphBenchmark [latenceMs]` |

Détail de la stratégie et résultats : section 7 du rapport.
