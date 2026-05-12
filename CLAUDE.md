# NP4Logs — Contexte projet pour Claude Code

> Ce fichier est lu automatiquement par Claude Code en début de session. Il contient le contexte global du projet. Pour le contexte spécifique à un sous-projet, voir `np4logs-*/CLAUDE.md`.

## 1. Le projet en une phrase

**NP4Logs est un switch OpenFlow logiciel pour les logs**, écrit en Java 21 + Quarkus 3.x, qui compile un DSL formel (inspiré de P4 et OpenFlow) vers Microsoft Sentinel (KQL/DCR) et Google SecOps (YARA-L 2.0), et qui exécute ce même DSL en natif via un runtime distribué.

## 2. Concepts clés (glossaire impératif)

- **DSL NP4Logs** : langage déclaratif inspiré de P4. Sections : `header`, `register`, `table`, `action`, `pipeline`, `sequence`, `policy`. Fichiers `.lp`.
- **Header** : schéma typé d'un log entrant. Aligné par défaut sur OCSF, ECS ou OTel.
- **Register** : mémoire d'état partagée entre logs partageant une clé, avec fenêtre temporelle (équivalent des registers P4).
- **Table** : règle match-action avec priorité explicite et timeouts (équivalent flow table OpenFlow).
- **Sequence** : détection de motif temporel CEP (« A puis B puis C dans 60s par clé »).
- **Sink** : destination de sortie (Sentinel, SecOps, Kafka, fichier, webhook).
- **Trail INT-log** : historique de traitement embarqué dans chaque log (inspiré de l'In-band Network Telemetry). Auditabilité RGPD/NIS2.
- **Table-miss** : action par défaut si aucune règle ne matche (drop / forward / escalate).
- **Agent** : data plane autonome Quarkus (cœur du produit V0/V1). « Switch OpenFlow logiciel pour les logs ».
- **Control plane** : contrôleur central (V2). Pousse les règles aux agents via gRPC.
- **Parité stricte** : une règle DSL doit produire les mêmes alertes sur Sentinel et SecOps. Vérifiée par test runner d'équivalence.

## 3. Stack technique

- **Langage** : Java 21 LTS (records, sealed interfaces, pattern matching, virtual threads via Loom)
- **Framework** : Quarkus 3.x
- **Build natif** : GraalVM Mandrel (pour data plane et composants chauds)
- **Async** : Vert.x event loops (CPU-bound) + virtual threads Loom (`@RunOnVirtualThread`, I/O-bound)
- **Persistence** : Hibernate Reactive avec Panache (Postgres)
- **HTTP/REST** : RESTEasy Reactive
- **gRPC** : Quarkus gRPC (basé Vert.x)
- **Parsing DSL** : ANTLR4 (fichier `NP4LogsDsl.g4`)
- **Génération bytecode** : ByteBuddy (compilation DSL → bytecode JVM exécutable par HotSpot)
- **Cache / Registers** : Caffeine (sharded par hash)
- **Raft (V2)** : Atomix 3.x
- **Sandboxing externs** : Chicory (WASM pure Java)
- **YAML (Sigma)** : SnakeYAML Engine 2.x
- **Serialization** : Jackson + Jackson CBOR
- **Crypto** : BouncyCastle (signatures Ed25519), JCE (AES-256-GCM), BLAKE3 pour anonymization
- **Métriques** : Micrometer + OTLP exporter
- **Tracing** : OpenTelemetry SDK
- **Tests** : JUnit 5 + Quarkus Test + Testcontainers + jqwik (property-based) + JMH (perf) + Jazzer (fuzzing)
- **Frontend (V2)** : Quinoa + Next.js + tRPC

## 4. Architecture en arbre — modules Maven

```
np4logs-parent (parent POM, gestion versions, profils native)
│
├── np4logs-core              # types communs (UUID, SemVer, FieldPath, etc.)
├── np4logs-dsl               # AST, IR (records immuables)
│
├── np4logs-compiler          # compilateur (cf. np4logs-compiler/CLAUDE.md)
│   ├── np4logs-compiler-frontend     # parser ANTLR + analyse statique
│   ├── np4logs-compiler-ir           # IR + optimiseur
│   ├── np4logs-compiler-bytecode     # backend bytecode JVM (ByteBuddy)
│   ├── np4logs-compiler-sentinel     # backend KQL/DCR/ARM
│   └── np4logs-compiler-secops       # backend YARA-L 2.0
│
├── np4logs-agent             # agent autonome (V0/V1, cf. np4logs-agent/CLAUDE.md)
│
├── np4logs-control           # control plane (V2, cf. np4logs-control/CLAUDE.md)
├── np4logs-management        # catalogue, audit (V2)
├── np4logs-console           # console web (V2)
│
├── np4logs-bridges           # bridges SIEM
│   ├── np4logs-bridge-sentinel
│   └── np4logs-bridge-secops
│
├── np4logs-headers           # bibliothèques de headers générées
│   ├── np4logs-headers-ocsf
│   ├── np4logs-headers-ecs
│   └── np4logs-headers-otel
│
├── np4logs-importer-sigma    # Sigma YAML → DSL
├── np4logs-testkit           # utilitaires tests, datasets de référence
└── np4logs-deployment        # Helm chart, Dockerfiles
```

## 5. Roadmap (version short)

- **V0/V1 (cœur du produit)** : agent autonome Quarkus standalone + compilateur DSL → bytecode/Sentinel/SecOps. Mode hybride (fichier de règles + contrôleur optionnel). 4 connecteurs : REST, Kafka, OTLP, Syslog. 6 sinks : Sentinel, SecOps, Kafka, fichier, webhook, OTLP.
- **V2** : control plane central, multi-tenant SaaS, console web, RBAC OpenFGA, audit centralisé, test runner d'équivalence automatisé.
- **V3** : sidecar eBPF (Rust ou Go — à trancher dans ADR-018) pour la stratégie A P4-like.

**Ne pas développer V2/V3 en premier.** L'agent V1 est le cœur. Tout doit converger vers une release V1 stable et utile en standalone.

## 6. Conventions Java/Quarkus à respecter strictement

### 6.1 Types et modélisation

- **Records** par défaut pour les types de données. Pas de classes mutables sauf justification.
- **`sealed interface`** pour les ADT (algebraic data types). Toujours préférer `sealed interface X permits A, B, C` à des hiérarchies ouvertes.
- **`Optional<T>`** pour les retours qui peuvent être absents. Pas de `null` en API publique.
- **`Instant`** et **`Duration`** pour le temps. Jamais `Date`, `Calendar`, `long` millis en API publique.
- **`UUID`** pour les identifiants techniques. `String` pour les identifiants métier (rule_key, schema_uri).
- **Pas de `@Data` Lombok** : les records remplacent.
- **Pas de Lombok du tout** par défaut (incompatibilités GraalVM, complexité avec annotation processors).

### 6.2 Concurrence

- **Vert.x event loops** : tout ce qui est CPU-bound dans le pipeline data plane (Encapsulator, MAT, Deparser).
- **Virtual threads (`@RunOnVirtualThread`)** : tout ce qui est I/O-bound (sinks HTTP/gRPC, lecture Postgres, appels OIDC).
- **Pas de `CompletableFuture`** dans le nouveau code. Toujours `Uni<T>` / `Multi<T>` de Mutiny.
- **Pas de `Thread.sleep`** : utiliser `Uni.createFrom().nullItem().onItem().delayIt().by(Duration.X)`.
- **Pas de `synchronized`** par défaut : préférer `ConcurrentHashMap`, `AtomicReference`, copy-on-write via swap d'`Arc`-like (`AtomicReference<ImmutableMap>`).

### 6.3 Quarkus idioms

- **`@ApplicationScoped`** pour les services et composants singletons (par défaut).
- **`@RequestScoped`** pour les composants liés à une requête (rare, attention au native).
- **`@Inject`** plutôt que constructor injection explicite (Quarkus génère).
- **`@ConfigProperty`** pour la configuration. Préférer `@ConfigMapping` pour les configs structurées.
- **Pas de réflexion runtime non déclarée** : tout ce qui en a besoin doit avoir `@RegisterForReflection`.
- **Pas de proxies dynamiques non gérés par Quarkus** : Quarkus génère les proxies au build time.
- **Annotation processors** : préférés à la réflexion runtime quand c'est possible (cas du générateur de headers OCSF).

### 6.4 GraalVM native — discipline obligatoire

Pour tout code destiné au binaire natif (data plane, agent) :

- Vérifier que la lib utilisée est **native-compatible** (consulter quarkus.io ou la doc de la lib).
- Si réflexion : annotation `@RegisterForReflection` sur la classe.
- Si resources : déclarer `quarkus.native.resources.includes=...` dans `application.properties`.
- Tester avec `@QuarkusIntegrationTest` qui lance les tests contre le binaire natif.
- **Pas de `Class.forName(unknownClass)`** : tout doit être référencé statiquement.

Voir `np4logs-agent/CLAUDE.md` pour les contraintes spécifiques natif sur l'agent.

### 6.5 Sécurité

- **Toutes les API publiques** sont `@Authenticated` par défaut, sauf justification explicite.
- **Tout endpoint sensible** est `@RolesAllowed(...)` (RBAC via OIDC claims en V1, OpenFGA en V2).
- **Toute opération multi-tenant** vérifie que `tenant_id` du SecurityIdentity correspond au `tenant_id` de la ressource.
- **Pas de logging de PII** : les champs `@pii` ne doivent JAMAIS apparaître dans les logs internes.
- **Toutes les règles déployées** sont signées (cosign + GPG).

## 7. Patterns à suivre (cookbook)

### Pour ajouter un nouveau connecteur d'entrée

1. Module : `np4logs-agent/src/main/java/io/np4logs/agent/connectors/<nom>/`
2. Implémenter l'interface `LogConnector` (cf. `np4logs-agent/CLAUDE.md`).
3. Émettre des `LogPacket` sur un `Multi<LogPacket>` via Mutiny.
4. Config : préfixe `np4logs.connector.<nom>.*` dans `application.properties`.
5. Tests : `@QuarkusTest` + Testcontainers pour les dépendances externes.
6. Doc : ajouter une section dans `docs/connectors/<nom>.md`.

### Pour ajouter un nouveau sink

1. Module : `np4logs-agent/src/main/java/io/np4logs/agent/sinks/<nom>/`
2. Implémenter `LogSink` (méthodes `send`, `sendBatch`, `close`).
3. Sur virtual threads (`@RunOnVirtualThread`) car I/O-bound.
4. Retry + backoff via SmallRye Fault Tolerance (`@Retry`, `@CircuitBreaker`).
5. Config : préfixe `np4logs.sink.<nom>.*`.

### Pour ajouter un nouveau backend de compilation

1. Module : `np4logs-compiler-<nom>/`
2. Implémenter `CompilerBackend` : `CompilationResult compile(NP4LogsProgram program)`.
3. Templates Qute dans `src/main/resources/templates/`.
4. Tests golden files : `src/test/resources/golden/`.
5. Ajouter aux tests d'équivalence cross-cibles (V2).

### Pour ajouter une vérification statique

1. Module : `np4logs-compiler-frontend/src/main/java/io/np4logs/compiler/frontend/analyzer/`
2. Étendre `BaseAnalyzer` (visiteur AST).
3. Émettre des `Diagnostic` (erreur, warning, info) avec position dans le source.
4. Enregistrer dans `AnalyzerPipeline.DEFAULT_ANALYZERS`.
5. Tests property-based (jqwik) pour les invariants.

### Pour ajouter une construction au DSL

1. Modifier `NP4LogsDsl.g4` (ANTLR grammar).
2. Étendre `AstBuilder` (visiteur ANTLR).
3. Ajouter le type dans `np4logs-dsl/...AST.java`.
4. Étendre les analyzers concernés.
5. Étendre l'IR builder.
6. Étendre TOUS les backends (bytecode, Sentinel, SecOps) — la parité stricte est obligatoire.
7. Tests d'équivalence cross-cibles.

## 8. Pièges connus (à éviter)

### Compatibilité native GraalVM

- **ByteBuddy + native** : ne pas générer de classes au runtime dans un binaire natif. La génération doit se faire en mode JVM (control plane), le bytecode est ensuite envoyé en bytes à l'agent natif qui le charge via ClassLoader. Cf. ADR-015.
- **BouncyCastle** : nécessite configuration native explicite. Préférer JCE standard quand possible.
- **Jackson** : configurer les classes sérialisables avec `@RegisterForReflection` ou utiliser les modules Jackson Quarkus.
- **Hibernate** : Quarkus gère pour vous, mais éviter les requêtes Criteria dynamiques au runtime.

### Parité Sentinel/SecOps

- Toute construction du DSL marquée `portable` doit produire des résultats équivalents sur les deux SIEM.
- Sentinel NRT a un plafond de 50 règles : le compilateur factorise les règles similaires.
- SecOps a un plafond de 1000 single-event + 75/125/200 multi-event selon le tier.
- Les sequences sub-seconde sont **runtime-only** (impossibles dans les SIEM).
- Le compilateur doit refuser explicitement les règles non portables vers une cible déclarée.

### Sécurité multi-tenant (V2)

- TOUJOURS vérifier `tenant_id` avant toute opération sur une ressource. Pas de confiance dans le path param seul.
- Les registers sont shardés par `(tenant_id, key)` : un tenant ne voit jamais l'état d'un autre.
- Le chiffrement at-rest utilise une clé par tenant dérivée d'une master key.

### Performance data plane

- Le data plane est **CPU-bound**. Ne PAS y mettre de virtual threads. Event loops Vert.x uniquement.
- Pool d'objets pour les records de log : éviter les allocations GC dans le chemin chaud.
- Caffeine est sharded par hash : ne pas refaire un sharding au-dessus.
- Backpressure : files bornées, retour 429 / pause Kafka, jamais bloquer indéfiniment.

## 9. Licence et gouvernance OSS

- **Licence : AGPLv3** pour tout le code. Toute dépendance doit être compatible AGPLv3 (Apache 2.0, BSD, MIT, LGPL, EPL OK ; GPL-only OK ; SSPL ou commercial NOK).
- **CLA** : tout contributeur signe un CLA via CLA Assistant.
- **Reproductible builds** : `<project.build.outputTimestamp>` figé.
- **SBOM** : CycloneDX généré à chaque release.
- **Signatures** : tous les artefacts release signés Sigstore (cosign).

## 10. Standards externes — alignement strict

- **OpenTelemetry Logs Data Model** : ingestion native OTLP.
- **OCSF v1.3+** : modèle sémantique privilégié pour les headers DSL.
- **ECS (Elastic Common Schema)** : compatibilité par mapping.
- **Sigma** : import (V1) + export (V1.x quand possible).
- **OpenFlow 1.5+** : référence sémantique pour la communication agent ↔ contrôleur.
- **P4** : référence pour la sémantique du DSL (match-action tables, registers, parser).

## 11. Documents de spec détaillés

Pour le détail au-delà de ce contexte macro :

- **SF-NP4Logs-v2.0** — `docs/specs/specs_fonctionnelles_NP4Logs_v2.md` : vision produit, cas d'usage, exigences fonctionnelles, parcours utilisateurs.
- **ST-NP4Logs-v3.0-java** — `docs/specs/specs_techniques_NP4Logs_v3_java.md` : architecture détaillée, modèle de données complet, sécurité, déploiement SaaS, ADRs.
- **SA-NP4Logs-Agent-v1.0** — `docs/specs/specs_agent_NP4Logs_v1.md` : focus agent autonome, connecteurs, sinks, mode hybride.
- **Plan de migration** — `docs/migration/PLAN.md` : phases de migration EventFlow → NP4Logs, état d'avancement.

Ces documents ne sont **pas** à charger systématiquement. L'agent IA doit s'appuyer sur ce CLAUDE.md et les CLAUDE.md de sous-projet par défaut, et ne charger les specs détaillées que pour des questions précises (ex. « quelle est la grammaire EBNF complète ? »).

## 12. Comportement attendu de l'agent IA

- **Si on demande du code** : générer du Java 21 + Quarkus 3.x idiomatique, respectant les conventions § 6.
- **Si on demande d'ajouter une fonctionnalité** : identifier le module Maven approprié (§ 4), appliquer le pattern correspondant (§ 7), respecter les contraintes natif (§ 6.4).
- **Si on demande quelque chose qui touche la parité Sentinel/SecOps** : alerter sur le risque, vérifier que les deux backends sont mis à jour.
- **Si on demande du code data plane** : respecter le profil performance (event loops, pas de virtual threads, pas d'allocation GC dans le chemin chaud).
- **Si on touche au DSL** : ne jamais ajouter une construction sans étendre tous les backends et tous les analyzers.
- **En cas de doute** : poser une question précise plutôt que d'inventer. Préférer pointer vers le doc de spec détaillé approprié.
- **Toujours** : commenter les choix non triviaux, lier au RFC ou ADR concerné.
