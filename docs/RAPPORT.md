# Le dîner des philosophes en microservices — Rapport technique

*Du comportement naïf à l'exclusion mutuelle et à l'interblocage*

---

## 1. Vue d'ensemble

### 1.1 Objectif

N philosophes réactifs exécutent chacun la boucle infinie
**Penser → Avoir faim → Manger → Penser**. Chaque philosophe est un microservice Spring Boot
indépendant. Le projet fait évoluer la gestion des fourchettes : aucune ressource partagée (1),
superviseur central naïf (2), section critique non protégée puis verrouillée (3.1, 3.2),
protocole distribué à jetons sans coordinateur (3.3), verrous distribués ZooKeeper (3.4). Il
ajoute une stratégie de test (4), un calcul Master–Worker sur un graphe (5) et une chaîne DevOps (6).

### 1.2 Architecture

```
                          ┌─────────────────────┐
         HTTP ou Kafka    │   monitor-service   │  tableau de bord, historique (Lamport),
     ┌───────────────────►│  (1 instance)       │  violations, équité, interblocage
     │  HUNGRY/EATING/DONE└─────────────────────┘
     │
┌────┴─────────┐  HTTP   ┌─────────────────────┐
│ philosopher-0│◄───────►│ supervisor-service  │  parties 2, 3.1, 3.2 uniquement
│ philosopher-1│         └─────────────────────┘
│     ...      │  HTTP   ┌─────────────────────┐
│ philosopher-4│◄───────►│     ZooKeeper       │  partie 3.4 uniquement
└────┬─────────┘         └─────────────────────┘
     │  ▲
     └──┘  HTTP pair à pair : /protocol/* (3.3), /graph/* (5)
```

Un seul binaire `philosopher-service` est déployé N fois ; le comportement est choisi par
`philo.mode` (SPOILED, SUPERVISED_NAIVE, SUPERVISED_UNSAFE, SUPERVISED_LOCKED, TOKEN, ZOOKEEPER).
Le même code peut ainsi être comparé d'une partie à l'autre, à durées de repas et de réflexion égales.

### 1.3 Choix structurant : un noyau sans Spring

Toute la logique algorithmique est dans le module `philo-core`, en Java pur :

| Paquet | Contenu |
|---|---|
| `clock` | `LamportClock` |
| `event` | événements, `MutualExclusionChecker`, `DiningStats` (repas, temps d'attente, indice de Jain) |
| `supervisor` | `NaiveForkTable`, `LockedForkTable` |
| `token` | `TokenNode` (protocole 3.3), messages, `ForkAssignment`, `TokenTransport` |
| `dining` | `PhilosopherLoop`, interface `ForkAcquirer` et ses stratégies |
| `graph` | `Graph`, `Partitioner`, `GraphWorker`, `GraphMaster`, `GraphBenchmark` |

Les microservices ne sont que des adaptateurs (contrôleurs REST, clients HTTP, configuration).
Conséquence directe pour les tests : le protocole peut être testé de manière déterministe et
massive avec un réseau simulé (latences, pertes, doublons, partitions), puis validé de bout en
bout avec de vrais microservices HTTP.

---

## 2. Partie 1 — Philosophes gâtés et moniteur

### 2.1 Philosophes

`PhilosopherLoop` tire des durées aléatoires de réflexion et de repas
(`philo.timing.*`). En mode `SPOILED`, `SpoiledAcquirer.acquire()` rend immédiatement une liste
vide : aucune ressource partagée, tout le monde peut manger en même temps.

### 2.2 Événements et horloges logiques

Chaque philosophe émet `HUNGRY`, `EATING` et `DONE`, estampillés par **sa propre horloge de
Lamport** :

- événement local / émission : `C := C + 1` ;
- réception d'un message estampillé `t` : `C := max(C, t) + 1`.

Propriété utilisée : si a → b (a précède causalement b), alors `C(a) < C(b)`.

Ordre d'émission dans la boucle :

```
HUNGRY (tick) → acquire() → EATING (tick) → manger → DONE (tick) → release()
```

`DONE` est émis **avant** la libération : en mode jetons, `DONE` précède causalement l'envoi du
jeton, qui précède sa réception, qui précède le `EATING` du philosophe suivant. Dans l'ordre de
Lamport, deux utilisations d'une même fourchette apparaissent donc toujours dans le bon ordre.

La même règle vaut à l'arrêt : si le philosophe est interrompu **pendant son repas**, la boucle
émet `DONE` puis appelle `abort()` (qui, en mode jetons, cède les jetons). Sans ce `DONE`, le
voisin qui reçoit la fourchette apparaîtrait à tort en violation d'exclusion mutuelle, alors que
le philosophe arrêté a bien cessé de manger avant de la céder.

### 2.3 Moniteur

`monitor-service` reçoit les événements par HTTP (`POST /api/events`) ou par Kafka (partie 6).
Ils arrivent dans le désordre (réseau, threads) ; le moniteur reconstruit l'historique dans
**l'ordre total de Lamport** `(horloge, id)`. Il fournit :

- l'état courant de chaque philosophe et son nombre de repas ;
- la vérification d'exclusion mutuelle en rejouant l'historique dans l'ordre de Lamport ;
- l'indice d'équité de Jain sur le nombre de repas et les temps d'attente (moyen, max) ;
- une **suspicion d'interblocage** : tous les philosophes ont faim depuis plus de 5 s et
  personne n'a mangé pendant ce temps ;
- un tableau de bord web (`GET /`, rafraîchi toutes les 500 ms) et des métriques Prometheus.

Limite assumée : l'ordre de Lamport respecte la causalité mais ordonne arbitrairement les
événements concurrents. Il permet de vérifier un protocole correct (les accès conflictuels y
sont causalement ordonnés), mais pas de dater physiquement une violation. Les tests utilisent en
plus un vérificateur en temps réel (même JVM, appels synchronisés), plus strict.

---

## 3. Partie 2 — Superviseur naïf et recensement des failles

### 3.1 Implémentation

Protocole du philosophe (`NaiveSupervisorAcquirer`) :

```
répéter : GET /v1/forks/{gauche}/available ; si oui POST /v1/forks/{gauche}/take
répéter : GET /v1/forks/{droite}/available ; si oui POST /v1/forks/{droite}/take
manger ; POST .../release (droite puis gauche)
```

Le superviseur (`NaiveForkTable`) attribue une fourchette disponible et accepte sa
restitution, sans aucun contrôle global, comme demandé. Son état est un tableau partagé, non
protégé, dans un bean singleton servi par les threads Tomcat.

### 3.2 Failles recensées par le jeu de tests

`NaiveForkTableFlawsTest` (tests qui **réussissent quand la faille est présente**) :

| # | Faille | Test | Conséquence |
|---|---|---|---|
| 1 | *Check-then-act* non atomique : « libre ? » puis « je prends » | `doubleAllocationOfSingleFork` : 10 threads demandent F0 en même temps | plusieurs philosophes reçoivent F0 → exclusion mutuelle violée |
| 2 | Libération sans contrôle du propriétaire | `releaseByNonOwnerAccepted` | P1 libère la fourchette de P3, qui est réattribuée pendant que P3 mange |
| 3 | Aucune vision globale + *hold and wait* | `deadlockWhenEveryoneHoldsLeft` (+ `AcquirersTest.naiveProtocolKeepsLeftWhileWaitingForRight`) | chacun tient sa gauche et attend sa droite : **interblocage** (les 4 conditions de Coffman sont réunies) |
| 4 | Pas de bail | `crashedPhilosopherKeepsForks` | un philosophe en panne garde ses fourchettes indéfiniment |
| 5 | Pas de file d'attente | (analyse) | aucune garantie d'équité ; famine possible ; attente active qui charge le superviseur |

En exécution réelle (`PHILO_MODE=SUPERVISED_NAIVE`), l'interblocage apparaît dès que les
philosophes ont faim en même temps : le tableau de bord affiche « interblocage suspecté ».

---

## 4. Partie 3.1 et 3.2 — Section critique

### 3.1 Sans verrou

Le philosophe demande désormais les deux fourchettes en une seule requête
(`POST /v2/unsafe/acquire`). Le superviseur fait « vérifier F_i et F_j ; si libres, réserver les
deux », mais sans protection. Deux requêtes traitées par deux threads Tomcat peuvent passer le
test en même temps.

Démonstration reproductible : `philo.race-window-ms` insère une pause entre le test et
l'écriture (elle ne crée pas la course, elle l'élargit pour la rendre observable).
`SupervisorConcurrencyIT.withoutLockSharedForkIsGrantedTwice` envoie simultanément, par HTTP,
P0 → (F0, F1) et P1 → (F1, F2) : **les deux reçoivent 200**, F1 est attribuée deux fois.

L'interblocage de la partie 2 disparaît (tout-ou-rien), mais pas la violation de sûreté.

### 3.2 Avec verrou

`LockedForkTable` exécute la section critique sous un `ReentrantLock` équitable :

```java
lock.lock();
try {
    if (owners[a] != FREE || owners[b] != FREE) return false;   // refuser
    owners[a] = p; owners[b] = p;                                // réserver les deux
    return true;
} finally { lock.unlock(); }
```

- Exclusion mutuelle : test et écriture forment une opération atomique.
- Pas d'interblocage : tout-ou-rien, aucun philosophe ne détient une fourchette en attendant
  l'autre (condition *hold and wait* cassée).
- Libération contrôlée : seul le propriétaire peut rendre une fourchette.

Tests : même course qu'en 3.1 → une seule attribution (`LockedForkTableTest.noDoubleAllocation`,
`SupervisorConcurrencyIT.withLockOnlyOneRequestIsGranted`) ; stress de 16 threads × 2 000 cycles
avec compteur d'occupation par fourchette → 0 violation.

Limites qui motivent la suite : point de défaillance unique, goulot d'étranglement, et la famine
reste possible (le verrou équitable ordonne l'entrée dans la section critique, pas l'accès aux
fourchettes : deux voisins qui alternent peuvent refuser indéfiniment un troisième).

---

## 5. Partie 3.3 — Protocole distribué par jetons

### 5.1 Modèle

- N philosophes, N fourchettes. P_i gère F_i : **au départ, P_i détient le jeton de F_i**.
- Aucun service de fourchettes, aucun superviseur. Communication uniquement par messages HTTP
  entre philosophes.
- Un jeton = droit exclusif d'utiliser une fourchette. Il n'existe qu'un jeton par fourchette.

### 5.2 Règle d'attribution des fourchettes

`ForkAssignment` décide quelles deux fourchettes une demande réclame. Le protocole accepte
**n'importe quelle paire** (aucune hypothèse de voisinage). Deux règles sont fournies :

- `neighbours` (défaut) : {F_i, F_(i+1) mod N}, la table ronde classique ;
- `random` : une paire distincte tirée de façon déterministe à partir de (philosophe, numéro de
  demande, graine). Utilisée dans les tests pour vérifier que rien ne dépend du voisinage.

### 5.3 Messages

| Message | Contenu | Envoi |
|---|---|---|
| `Request` | demandeur, n° de demande `seq`, estampille de Lamport, deux fourchettes | diffusé à tous, retransmis périodiquement tant que le demandeur a faim |
| `TokenMessage` | fourchette, **numéro de transfert**, émetteur, destinataire, estampille, demande servie, vue des demandes terminées | point à point, retransmis jusqu'à accusé de réception |
| `ReleaseMessage` | demandeur, `seq`, estampille | diffusé à tous en fin de repas |

### 5.4 Mémorisation et priorité

Chaque nœud mémorise toutes les demandes reçues dans une file triée par la priorité
**(estampille, identifiant, seq)**. C'est un ordre total identique sur tous les nœuds : tout
le monde s'accorde sur qui est prioritaire, sans échanger d'autre message. Une demande est
retirée quand le nœud apprend qu'elle est terminée (RELEASE, ou information « terminées »
transportée par un jeton, ou arrivée d'une demande plus récente du même philosophe).

### 5.5 Règle de transfert (cœur du protocole)

Exécutée sous verrou après chaque événement (demande, jeton, libération) :

```
pour chaque jeton f que je détiens :
    si je mange et f ∈ mes fourchettes : je garde
    R ← demande la plus prioritaire connue qui a besoin de f
    si R est absente ou est la mienne : je garde
    sinon : j'envoie f au demandeur de R        ← même si j'ai faim et que je détiens déjà l'autre
si j'ai faim et que je détiens mes deux jetons : je mange
```

La ligne marquée est essentielle : un philosophe affamé **moins prioritaire cède son jeton** à
un plus prioritaire, même s'il détient déjà l'autre fourchette. C'est ce qui casse l'attente
circulaire. Un philosophe qui mange ne cède jamais ; à la fin du repas, il redistribue selon la
même règle.

### 5.6 Propriétés et arguments

**Sûreté (exclusion mutuelle).** Il existe un seul jeton par fourchette. Il ne quitte un nœud
que sous verrou, en étant retiré de l'ensemble des jetons détenus *avant* l'envoi. Un nœud ne
mange que s'il détient les deux jetons. Une retransmission ne crée jamais de second jeton : le
destinataire ignore tout jeton dont le numéro de transfert est ≤ au dernier vu pour cette
fourchette.

**Absence d'interblocage.** Soit R\* la demande en cours globalement la plus prioritaire (elle
existe : ordre total). Pour chaque fourchette f de R\*, son détenteur H finit par connaître R\*
(diffusion + retransmission). Si H ne mange pas avec f, la règle lui fait céder f à R\* ; s'il
mange, il finit son repas en temps fini puis cède f au plus prioritaire, c'est-à-dire R\*. Le
demandeur de R\* ne cède jamais un jeton à une demande moins prioritaire : il finit par détenir
ses deux jetons et mange. R\* disparaît, la suivante devient R\*, etc.

**Absence de famine et équité.** Quand Q reçoit la demande de P, son horloge dépasse
l'estampille de P ; toute nouvelle demande de Q est donc moins prioritaire que celle de P. Chaque
autre philosophe peut doubler P **au plus une fois** : l'attente est bornée par (N − 1) repas
environ. Mesures : indice de Jain ≥ 0,999 sans pannes (section 7).

**Demandes simultanées.** Deux demandes concurrentes ont des estampilles comparables par
l'ordre total ; à égalité, le plus petit identifiant gagne. Le test
`simultaneousRequests` fait demander les 5 philosophes exactement au même instant
(`CyclicBarrier`), 200 tours : 1 000 repas, 0 violation, 0 blocage.

### 5.7 Délais, pertes, retransmissions

| Problème | Mécanisme |
|---|---|
| Demande perdue ou pair pas encore démarré | retransmission périodique (`retransmit-ms`) avec le même `seq` et la même estampille ; doublons ignorés |
| Accusé de jeton perdu (timeout) | retransmission **à l'identique** (même numéro de transfert) avec recul exponentiel ; le destinataire déduplique et acquitte |
| RELEASE perdu | l'information « terminées » voyage aussi avec chaque jeton ; une nouvelle demande d'un philosophe clôt les précédentes |
| Message tardif (demande arrivée après son RELEASE) | ignoré grâce au `seq` terminé |

Point de sûreté délicat : après un **timeout**, l'émetteur ne sait pas si le jeton a été reçu.
Le transport distingue donc trois issues (`DeliveryStatus`) :

- `DELIVERED` : accusé reçu ;
- `NOT_DELIVERED` : connexion refusée ou injoignable, le message n'est **certainement** pas parti ;
- `UNKNOWN` : timeout de lecture, coupure, erreur 5xx.

Le jeton n'est **jamais** récupéré après `UNKNOWN` (risque de duplication). Il n'est récupéré
qu'après plusieurs `NOT_DELIVERED` consécutifs vers un pair alors marqué *suspect* (ses
demandes sont ignorées jusqu'à ce qu'il se manifeste à nouveau). On privilégie la sûreté à la
vivacité.

### 5.8 Limites (connues et documentées)

1. **Panne franche du détenteur d'un jeton** : le jeton est perdu, la fourchette est bloquée
   jusqu'au redémarrage du nœud (qui, en l'état, repart avec son jeton initial : régénérer un
   jeton de façon sûre demanderait un détecteur de défaillance fiable et un accord entre nœuds).
   ZooKeeper résout précisément ce problème (section 6).
2. **Blocage transitif** : si P3 attend un jeton détenu par un nœud injoignable et qu'il est
   prioritaire, il garde son autre fourchette ; son voisin peut alors attendre P3, et ainsi de
   suite. Observé dans le test de partition : pendant 1,5 s d'isolement de P2, quasiment plus
   personne ne mange (`repas pendant la partition : [0, 0, 1, 0, 1]`), puis tout repart dès le
   rétablissement, sans violation.
3. Coût en messages : environ 2(N − 1) + 2 messages par repas (diffusion de la demande et du
   RELEASE, deux jetons). Mesuré : ≈ 9,9 messages par repas pour N = 5 (théorie : 10).

---

## 6. Partie 3.4 — Comparaison avec ZooKeeper

### 6.1 Solution

`ZooKeeperAcquirer` : une fourchette = un verrou distribué Curator `InterProcessMutex` sur
`/philo/forks/F` (nœuds **éphémères séquentiels**). Les deux verrous sont pris **dans l'ordre
croissant des numéros de fourchette** : ordre global des ressources, donc pas d'attente
circulaire. Même règle d'attribution des fourchettes que pour les jetons.

### 6.2 Comparaison

| Critère | Protocole à jetons (3.3) | ZooKeeper (3.4) |
|---|---|---|
| Coordinateur | aucun, pair à pair | ensemble ZooKeeper (consensus ZAB) |
| Exclusion mutuelle | garantie par l'unicité du jeton | garantie par ZooKeeper (ordre total des écritures) |
| Interblocage | évité par la priorité (estampille) et la cession | évité par l'ordre global des verrous |
| Équité | globale : ordre de Lamport, dépassement borné | FIFO **par fourchette** (ordre des nœuds séquentiels) ; pas d'ordre global entre fourchettes |
| Panne d'un philosophe | jeton perdu, voisins bloqués (limite 1) | session expirée → nœuds éphémères supprimés → **fourchettes libérées automatiquement** |
| Partition réseau | blocage possible, sûreté conservée | côté minoritaire : plus de verrous (sûreté conservée) |
| Messages par repas | ≈ 2(N − 1) + 2, croît avec N | ≈ 6–8 opérations ZooKeeper (create, getChildren, watch, delete × 2), indépendant de N |
| Dépendance | aucune infrastructure | un ensemble ZooKeeper (3 ou 5 nœuds en production) à exploiter |
| Complexité de code | élevée (≈ 500 lignes, cas limites subtils) | faible (≈ 80 lignes), la difficulté est déléguée |
| Point subtil | timeout ≠ non-livraison | une session peut expirer pendant qu'un client croit détenir le verrou : il faut surveiller l'état de connexion |

`ZooKeeperIT` (ZooKeeper embarqué via `curator-test`) : 5 philosophes, 8 s, aucune violation,
tous mangent, indice de Jain ≥ 0,85 ; puis l'arrêt d'un philosophe n'empêche pas ses voisins de
continuer, contrairement au protocole à jetons.

**Bilan.** Le protocole maison montre qu'on peut se passer de coordinateur et obtenir une
équité globale, mais sa tolérance aux pannes franches est faible. ZooKeeper déplace la difficulté
dans un composant éprouvé et gère proprement les pannes grâce aux nœuds éphémères, au prix d'une
infrastructure supplémentaire. En production, c'est l'outil de coordination qu'il faut choisir.

---

## 7. Partie 4 — Stratégie de tests et résultats

### 7.1 Organisation

| Niveau | Outils | Fichiers |
|---|---|---|
| Unitaires du noyau | JUnit 5, faux transport enregistreur | `LamportClockTest`, `MutualExclusionCheckerTest`, `NaiveForkTableFlawsTest`, `LockedForkTableTest`, `TokenNodeTest`, `GraphMasterTest` |
| Unitaires des services | JUnit 5, **Mockito**, MockMvc, `MockRestServiceServer` | `ProtocolControllerTest`, `HttpTokenTransportTest`, `AcquirersTest`, `PhilosopherLoopTest`, `GraphWorkerControllerTest`, `ForkControllerTest`, `EventControllerTest`, `EventStoreTest` |
| Concurrence | `CountDownLatch`, `CyclicBarrier`, pools de threads, vraies requêtes HTTP concurrentes | `LockedForkTableTest.stress`, `TokenProtocolSimulationTest.simultaneousRequests`, `SupervisorConcurrencyIT` |
| Intégration | Spring Boot : N contextes complets (Tomcat sur ports distincts) dans la JVM de test, communication HTTP réelle | `TokenProtocolIT`, `GraphMasterWorkerIT`, `MonitorApplicationIT` |
| Résilience | réseau simulé (latence, pertes, accusés perdus, partition) ; injection de pannes HTTP (`/protocol/faults`, `/graph/worker/faults`) | `TokenProtocolSimulationTest`, `TokenResilienceIT`, `GraphMasterTest` |
| Outil de coordination | ZooKeeper embarqué (`curator-test`), Kafka via Testcontainers | `ZooKeeperIT`, `KafkaPipelineIT` (ignoré sans Docker) |

Les tests unitaires sont exécutés par surefire (`mvn test`), les `*IT` par failsafe (`mvn verify`).

**Oracle commun.** Tous les événements des tests d'intégration passent par un observateur
partagé (`Audit`) qui vérifie l'exclusion mutuelle **dans l'ordre réel** (appels synchronisés
dans une même JVM), puis à nouveau dans l'ordre de Lamport comme le moniteur.

### 7.2 Tests unitaires du protocole (extraits)

| Test | Propriété |
|---|---|
| `requestIsBroadcast` | la demande est estampillée et envoyée aux N − 1 autres |
| `idleNodeGivesToken` | un nœud au repos cède son jeton |
| `hungryLowerPriorityYields` | un affamé moins prioritaire cède (casse l'attente circulaire) |
| `hungryHigherPriorityKeeps` | un affamé plus prioritaire garde |
| `keepsWhileEatingThenHandsOver` | jamais de cession pendant un repas ; en fin de repas, chaque jeton va au plus prioritaire |
| `duplicateTokenIgnored`, `duplicateRequestIgnored`, `staleRequestIgnored` | idempotence face aux retransmissions et aux messages tardifs |
| `unknownDeliveryNeverReclaims` | après timeout, le jeton n'est jamais récupéré ; retransmission à l'identique |
| `notDeliveredReclaimsAfterSuspicion` | non-livraison certaine répétée → pair suspecté, jeton récupéré |
| `misuse` | erreurs d'usage (double demande, libération hors repas) |

### 7.3 Résultats obtenus

Les 46 tests du noyau ont été exécutés **trois fois de suite sans échec**. Traces des tests de
simulation (5 philosophes sauf mention, durée 3 à 4,5 s, repas de 1–4 ms, réflexion de 0–5 ms) :

| Scénario | Repas par philosophe | Jain | Attente max | Remarque |
|---|---|---|---|---|
| 5, voisins, latence 0–3 ms | 292, 290, 292, 285, 283 | 1,000 | 30 ms | 14 320 messages |
| 8, paires aléatoires, 0–5 ms | 153 à 163 | 0,999 | 33 ms | |
| départ simultané, 200 tours | 200 × 5 | — | — | 0 violation, 0 blocage |
| 10 % de pertes + 10 % d'accusés perdus | 102, 148, 126, 80, 71 | 0,93 | 212 ms | 535 messages perdus, 75 accusés perdus, doublons ignorés |
| latence 5–40 ms | 64, 68, 65, 69, 63 | 0,999 | 118 ms | |
| partition de P2 pendant 1,5 s | 293, 296, 293, 294, 296 | 1,000 | 1 603 ms | blocage transitif pendant la partition, reprise ensuite |

**Aucune violation d'exclusion mutuelle** dans aucun scénario, ni en ordre réel ni en ordre de
Lamport.

Les tests unitaires Mockito/MockMvc et les tests `*IT` des microservices s'exécutent avec
`mvn verify` (Java 21, Maven 3.9). Résultat : **BUILD SUCCESS** sur les cinq modules.

| Module | Tests unitaires | Tests d'intégration |
|---|---|---|
| philo-core | 46 / 46 | — |
| monitor-service | 6 / 6 | 2 / 2 (dont `KafkaPipelineIT`, Kafka réel via Testcontainers) |
| supervisor-service | 4 / 4 | 2 / 2 |
| philosopher-service | 18 / 18 | 6 / 6 |

Les tests d'intégration du philosopher-service (vrais microservices en HTTP dans la JVM de test)
ont été relancés **cinq fois de suite sans échec**, sans aucune violation d'exclusion mutuelle,
ni en ordre réel ni en ordre de Lamport. Exemple de répartition des repas en 8 s :
jetons, voisins : 151, 149, 152, 144, 148 ; ZooKeeper : 131, 148, 153, 161, 139.

La chaîne CI GitHub Actions (`mvn verify` puis construction et publication des trois images
Docker) passe également. `KafkaPipelineIT` y démarre un vrai broker Kafka avec Testcontainers ;
il nécessite Testcontainers ≥ 1.21.4, car les versions antérieures emploient une API Docker
(1.32) refusée par Docker Engine 29 : le test était alors ignoré au lieu d'être exécuté.

### 7.4 Ce que les tests vérifient… et ce qu'ils ne vérifient pas

| Propriété | Statut avec les tests | Ce qu'il faudrait pour une garantie |
|---|---|---|
| Exclusion mutuelle | vérifiée **sur les exécutions observées** (plusieurs dizaines de milliers d'événements au total, avec pannes injectées) | preuve sur **tous** les entrelacements : modèle TLA+ vérifié par TLC (invariants `UnJeton`, `ExclMut`) pour N = 3, 4 et un nombre borné de messages en vol |
| Absence d'interblocage | jamais observée (barrière, contention maximale) | vérification de l'absence d'états puits dans le modèle ; ou preuve de l'argument R\* (§ 5.6) |
| Absence de famine, dépassement borné | indicateurs (Jain, attente max) | propriété de vivacité sous équité faible (`WF`) : « tout philosophe affamé finit par manger » — vérifiable par TLC |
| Robustesse aux réordonnancements | partielle (réseau simulé aléatoire) | le model checker explore tous les ordres de livraison |
| Correction du code Java concurrent (verrous, visibilité mémoire) | tests de stress | outils dédiés : jcstress, Java PathFinder |
| Panne franche du détenteur d'un jeton | non couverte : limite connue (§ 5.8) | hors du modèle de pannes du protocole |

Limites de la stratégie : les tests de concurrence sont **probabilistes** (un succès ne prouve
pas l'absence de bug, il en réduit la probabilité) ; les durées des tests d'intégration sont
courtes ; tous les microservices de test partagent une JVM et une horloge, ce qui rend possible
la vérification en temps réel mais ne reproduit pas la dérive d'horloges réelle.

Esquisse du modèle TLA+ proposé :

```tla
VARIABLES holder, inTransit, state, queue
\* holder[f] ∈ Nodes ∪ {NONE}
UnJeton   == \A f \in Forks :
               (IF holder[f] # NONE THEN 1 ELSE 0)
                 + Cardinality(inTransit[f]) <= 1
ExclMut   == \A p, q \in Nodes :
               (p # q /\ state[p] = "EATING" /\ state[q] = "EATING")
                 => Forks(p) \cap Forks(q) = {}
Vivacite  == \A p \in Nodes : state[p] = "HUNGRY" ~> state[p] = "EATING"
```

---

## 8. Partie 5 — Architecture Master–Worker sur un graphe

### 8.1 Architecture

Le philosophe qui reçoit la requête devient **Master** ; les autres philosophes sont les
**Workers** (`/graph/worker/*`). Le Master découpe, distribue en HTTP, collecte et fusionne.
Rôles et calcul sont dans `philo-core` (`GraphMaster`, `GraphWorker`) ; le microservice ne
fournit que le transport (`HttpWorkerClient`, `GraphWorkerController`).

```
Master (P0) ── DegreeTask p0 ──► Worker P1 ── DegreeResult p0 ──┐
            ── DegreeTask p1 ──► Worker P2 ── DegreeResult p1 ──┼─► fusion → degrés
            ── DegreeTask p2 ──► Worker P3 ── DegreeResult p2 ──┘
```

### 8.2 Partitionnement et données transmises

Partitionnement des **sommets** par hachage, `owner(v) = v mod k` (équilibré pour des
identifiants quelconques ; un découpage par blocs est aussi fourni). La partition p reçoit :

- la liste de ses sommets ;
- **tous les arcs incidents** à au moins un de ses sommets (un arc (u, v) entre deux partitions
  est envoyé aux deux propriétaires).

Le degré est deg(v) = deg⁺(v) + deg⁻(v) (une boucle compte 2).

### 8.3 Éviter le double comptage

Un arc coupé (u, v) est répliqué chez owner(u) et owner(v), mais **chaque Worker ne compte que
l'extrémité qu'il possède** : owner(u) compte la demi-arête sortante de u, owner(v) la demi-arête
entrante de v. Chaque extrémité de chaque arc est comptée exactement une fois, et chaque sommet
a un unique propriétaire : la fusion est une simple écriture, sans addition.
Vérifications : `crossPartitionEdgesCountedOnce` et le lemme des poignées de main
(Σ deg = 2|E|) dans les tests unitaires et d'intégration.

### 8.4 Worker indisponible ou en retard

Chaque partition est une **tâche idempotente** identifiée par (jobId, partition) :

1. le Master attend au plus `timeout` ;
2. en cas d'échec ou de dépassement, la tâche est relancée sur le Worker suivant (au plus
   `maxAttempts` fois) ;
3. le **premier résultat valide** reçu pour une partition est retenu ; un résultat tardif de
   l'ancien Worker est ignoré (`putIfAbsent`, contrôle du jobId).

Comme le résultat d'une partition ne dépend que de ses données, une ré-exécution donne le même
résultat : la relance ne compromet pas la correction. Si tous les Workers échouent, le calcul
échoue explicitement plutôt que de rendre un résultat faux (`allWorkersDown`).

Tests : Worker en panne, Worker lent (résultat tardif ignoré), 30 % de pannes aléatoires : le
résultat est toujours identique au calcul séquentiel. En HTTP réel (`GraphMasterWorkerIT`) :
Worker mis hors service ou ralenti à 5 s pendant le calcul → `verified = true`.

### 8.5 Accessibilité s → t

BFS parallèle **synchronisé par niveaux** :

1. chaque Worker charge l'adjacence sortante de sa partition (`/load`, idempotent) ;
2. à chaque niveau, le Master découpe la frontière par propriétaire et demande à chaque Worker
   les successeurs de ses sommets (`/expand`, sans état autre que la partition chargée, donc
   rejouable) ;
3. le Master garde l'ensemble des sommets visités, construit la frontière suivante et s'arrête
   dès que t est atteint ou que la frontière est vide.

Si un Worker tombe, sa partition est rechargée sur un autre Worker avant la relance.
Tests : 200 couples (s, t) comparés au BFS séquentiel, avec et sans Worker en panne.

### 8.6 Performances

Mesures `GraphBenchmark` (en mémoire, 2 vCPU, médiane de 5 exécutions, |E| = 5|V|) :

| Sommets | Workers | Découpage (ms) | Distribué (ms) | Séquentiel (ms) | Accélération vs 1 Worker |
|---|---|---|---|---|---|
| 100 000 | 1 | 6 | 9 | 1 | 1,00 |
| 100 000 | 2 | 10 | 19 | 1 | 0,47 |
| 100 000 | 4 | 12 | 22 | 1 | 0,41 |
| 1 000 000 | 1 | 76 | 140 | 32 | 1,00 |
| 1 000 000 | 2 | 102 | 198 | 32 | 0,71 |
| 1 000 000 | 4 | 167 | 188 | 32 | 0,74 |
| 1 000 000 | 8 | 119 | 199 | 32 | 0,70 |

Avec 20 ms de latence simulée par appel, l'écart se resserre (accélérations 0,84 à 0,92) mais
reste défavorable.

**Analyse.** Le calcul des degrés est en O(|E|) avec une opération par arc : il est **limité par
la mémoire et les communications, pas par le calcul**. Le Master doit parcourir et recopier
toutes les arêtes pour construire les tâches (entre la moitié et 90 % du temps total mesuré) : c'est une partie
séquentielle qui borne l'accélération (loi d'Amdahl), et elle croît avec le nombre de partitions
(arcs coupés répliqués). Au-delà de 2 Workers, la machine n'a que 2 cœurs. En HTTP, la
sérialisation JSON de millions d'entiers ajoute un coût bien supérieur au calcul lui-même.

La distribution devient rentable quand **le graphe ne tient pas en mémoire sur une machine**,
quand il est **déjà partitionné** chez les Workers (le Master n'envoie plus que des
identifiants de tâches), ou quand le calcul par sommet est coûteux (PageRank itératif,
centralité). Pour l'accessibilité, le nombre de niveaux (≈ diamètre) impose autant
d'allers-retours synchrones : la latence réseau domine sur les graphes à grand diamètre.

---

## 9. Partie 6 — Approche DevOps

| Élément | Mise en œuvre |
|---|---|
| Conteneurisation | `Dockerfile` multi-étapes unique (`--build-arg MODULE=…`) : compilation Maven puis image JRE Alpine, couches Spring Boot extraites (`layertools`) pour un cache efficace, utilisateur non root, `HEALTHCHECK` |
| Communication asynchrone | Kafka : les philosophes publient leurs événements dans `philosopher-events` (clé = id du philosophe → même partition → ordre conservé par philosophe) ; le moniteur consomme ; messages illisibles journalisés et ignorés |
| Orchestration | Kubernetes (`deploy/k8s`, Kustomize) : philosophes en **StatefulSet** (identité et DNS stables `philosopher-N.philosopher`, id déduit du nom du pod), service *headless* avec `publishNotReadyAddresses`, superviseur à 1 réplique (état en mémoire), ZooKeeper, Kafka KRaft, moniteur exposé en NodePort |
| CI/CD | GitHub Actions : `mvn verify` (unitaires + intégration, Testcontainers sur le Docker du runner), rapports de tests archivés, images construites et poussées sur GHCR (tag = SHA du commit), déploiement `kubectl apply -k` conditionnel, attente du rollout et test de fumée |
| Supervision | Actuator (`/actuator/health`, sondes liveness/readiness), métriques Prometheus (événements par type et philosophe, requêtes du superviseur), configuration Prometheus fournie, tableau de bord du moniteur |
| Journalisation | logs structurés sur la sortie standard (collectés par Docker/Kubernetes), un log par événement de philosophe |
| Gestion des pannes | `restart: unless-stopped` (Compose), redémarrage par les sondes de vivacité (Kubernetes), timeouts HTTP explicites partout, retransmissions du protocole, relance des tâches Master–Worker, files bornées vers le moniteur (le philosophe n'est jamais ralenti par la supervision) |
| Reproductibilité | versions d'images figées, `mvn verify` identique en local et en CI, `docker compose up --build`, `scripts/run-local.sh` sans Docker |

---

## 10. Difficultés rencontrées et solutions

| Difficulté | Solution |
|---|---|
| Rendre la course de la partie 3.1 observable de façon fiable | fenêtre de course paramétrable (`race-window-ms`) ; démonstration HTTP réelle |
| Interblocage entre nœuds : deux nœuds qui s'envoient un jeton en même temps pendant que leurs threads HTTP attendent un verrou | aucun appel réseau sous verrou : la règle de transfert calcule les envois sous verrou, ils sont effectués après |
| Timeout ≠ perte : récupérer un jeton après un timeout peut le dupliquer | trois statuts de livraison, récupération seulement sur non-livraison certaine, numéros de transfert pour dédupliquer |
| Demandes et libérations perdues ou tardives | retransmission, `seq` par philosophe, information « terminées » transportée par les jetons |
| Vérifier l'exclusion mutuelle sans horloge globale | ordre de Lamport côté moniteur ; DONE émis avant la libération pour que la causalité soit visible |
| Tester un système distribué de façon reproductible | noyau sans Spring + réseau simulé ; puis N vrais microservices dans une JVM pour l'intégration |
| Mesurer honnêtement le Master–Worker | oracle séquentiel systématique, mesure séparée du découpage, discussion d'Amdahl |

---

## Annexe — Lancer les démonstrations

```bash
mvn verify                                    # tous les tests
./scripts/run-local.sh SUPERVISED_NAIVE 5     # observer l'interblocage sur http://localhost:8080
./scripts/run-local.sh TOKEN 5                # protocole à jetons
curl -XPOST localhost:8083/protocol/faults?unavailable=true   # couper P2, observer, puis rétablir
curl -XPOST 'localhost:8081/graph/master/degree/random?vertices=100000&edges=500000'
java -cp philo-core/target/classes fr.cytech.philo.core.graph.GraphBenchmark 20
```
