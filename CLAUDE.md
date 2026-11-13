# Contexte

Ce dossier est mon projet de cours « Le dîner des philosophes en microservices » (CY Tech).
Le sujet complet est résumé dans `docs/RAPPORT.md`, et le `README.md` décrit la structure.
Tout le code, les tests, la partie DevOps et le rapport ont été écrits dans une autre session,
où **Maven Central était inaccessible** : les modules Spring n'ont donc jamais été compilés ni testés pour de vrai.

## Structure (Maven multi-modules, Spring Boot 3.3.5, Java 21)
- `philo-core` : algorithmes sans Spring (horloge de Lamport, tables de fourchettes naïve/verrouillée,
  protocole à jetons `token/TokenNode.java`, boucle du philosophe, Master–Worker sur graphe).
  **Testé et validé** : 46 tests JUnit qui passent (exécutés avec un mini-lanceur, pas avec Maven).
- `monitor-service`, `supervisor-service`, `philosopher-service` : microservices Spring.
  Le code principal compile seulement contre des **stubs** des API Spring/Curator/Kafka.
  Leurs tests (`*Test.java` = Mockito/MockMvc, `*IT.java` = intégration via failsafe) n'ont **jamais été exécutés**.
- `Dockerfile`, `docker-compose.yml`, `deploy/k8s/`, `.github/workflows/ci.yml` : partie DevOps, non testée.

# Prochaine étape

1. Vérifier l'environnement (`java -version` doit donner 21, `mvn -version`).
2. Lancer `mvn -B clean verify` à la racine.
3. Corriger les erreurs de compilation puis les tests qui échouent, **module par module**
   (`philo-core`, puis `supervisor-service`, `monitor-service`, `philosopher-service`).
4. Les tests d'intégration du philosopher-service (`TokenProtocolIT`, `TokenResilienceIT`, `ZooKeeperIT`,
   `GraphMasterWorkerIT`) démarrent plusieurs vrais contextes Spring dans la JVM via
   `src/test/java/fr/cytech/philo/it/Cluster.java`. S'ils sont instables, chercher la cause
   (timing, ports, beans) avant de toucher aux assertions. `KafkaPipelineIT` est ignoré sans Docker : normal.
5. Si Docker est disponible : `docker compose up --build`, tableau de bord sur http://localhost:8080.

# Règles
- **Ne pas changer la conception** : protocole à jetons, priorité (estampille de Lamport puis id),
  statuts DELIVERED / NOT_DELIVERED / UNKNOWN, idempotence Master–Worker. Je dois pouvoir la défendre
  telle qu'elle est expliquée dans le rapport. Corriger les bugs, pas l'architecture.
- Ne jamais affaiblir une assertion de sûreté (aucune violation d'exclusion mutuelle) pour faire passer un test.
  Si un test vérifie une propriété non garantie, me l'expliquer avant de le modifier.
- Si une correction change un comportement décrit dans `docs/RAPPORT.md`, mettre le rapport à jour.
- Expliquer brièvement chaque correction (je dois comprendre le code pour la soutenance).
- Ni commit ni push sans me demander.
- Me répondre en français.

À la fin d'une session de travail : résumé de ce qui passe, de ce qui a été corrigé et de ce qui reste à faire.
