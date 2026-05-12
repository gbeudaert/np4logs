# Plan de migration — EventFlow → NP4Logs

> Ce document est la source de vérité pour la migration du projet EventFlow vers NP4Logs.  
> Il est conçu pour être **auto-suffisant par phase** : chaque agent traitant une phase doit pouvoir le lire sans contexte de session préalable.

---

## Contexte général

### D'où on part — EventFlow

Le projet existant (`eventflow-parent`) est un prototype fonctionnel d'architecture Controller/Agent inspirée d'OpenFlow, appliquée au traitement de règles SIGMA. Il comprend trois modules Maven :

- `eventflow-common` — DTOs, modèles partagés, parser SIGMA complet
- `eventflow-controller` — service central JPA/PostgreSQL (Panache ORM, Flyway, Lombok)
- `eventflow-agent` — agent réactif MongoDB (Panache Reactive, Mutiny, Lombok)

GroupId Maven : `io.eventflow` — Package racine Java : `io.eventflow`

### Où on va — NP4Logs

NP4Logs est un **switch OpenFlow logiciel pour les logs** : un DSL formel (P4/OpenFlow-inspiré) compilable vers un runtime JVM embarqué, Microsoft Sentinel (KQL/DCR) et Google SecOps (YARA-L 2.0). L'agent V1 est standalone et autonome. Le control plane distribué est V2.

GroupId Maven cible : `io.np4logs` — Package racine Java : `io.np4logs`

**Référence technique complète** : `CLAUDE.md` à la racine du projet (remplacé en Phase 0).

### Principe directeur

> **V1 d'abord.** L'agent autonome + le compilateur DSL constituent le cœur du produit. Rien d'autre ne doit bloquer leur livraison. Le control plane (V2) ne démarre qu'après une V1 stable.

### Ce qui est réutilisable depuis EventFlow

| Composant EventFlow | Réutilisation dans NP4Logs |
|---------------------|---------------------------|
| Parser SIGMA (`eventflow-common/sigmarules/`) | Migré vers `np4logs-importer-sigma` avec adaptation vers l'AST DSL |
| Logique de matching FlowTable/FlowEntry | Inspiration pour le runtime de l'agent — à réécrire en Vert.x event loops |
| Docker Compose / infrastructure | Adapté dans `np4logs-deployment` |
| Tests unitaires du parser SIGMA | Migrés avec le module |

**Tout le reste est supprimé** : Controller JPA, MongoDB Panache, Lombok, entités JPA, Flyway, APIs REST EventFlow.

---

## Vue d'ensemble des phases

```
Phase 0 — Fondation du projet
    │  Renommage, squelette Maven, CLAUDE.md, README
    ▼
Phase 1 — Modules noyau
    │  np4logs-core · np4logs-dsl · np4logs-importer-sigma
    ▼
Phase 2 — Compilateur DSL
    │  frontend (ANTLR4) · ir · bytecode · sentinel · secops
    ▼
Phase 3 — Agent V1
    │  agent standalone Quarkus · connecteurs · sinks · runtime
    ▼
Phase 4 — Infrastructure et tests
       np4logs-testkit · np4logs-headers · np4logs-deployment
```

Phase 5 (Control plane V2) : **non démarrée, hors périmètre des phases ci-dessus.**

---

## Phase 0 — Fondation du projet

### Objectif

Poser le squelette propre du nouveau projet : renommage complet, structure Maven cible, fichiers de référence mis à jour. À l'issue de cette phase, le projet **compile** (modules vides acceptés) et tout agent démarrant une phase ultérieure dispose d'un contexte à jour.

### Périmètre

**Dans le périmètre :**
- Supprimer les modules EventFlow (`eventflow-common`, `eventflow-controller`, `eventflow-agent`)
- Renommer le parent POM : artifactId `np4logs-parent`, groupId `io.np4logs`, version `1.0.0-SNAPSHOT`
- Créer les modules Maven vides listés ci-dessous (POM minimal, répertoires `src/main/java` et `src/test/java`)
- Remplacer `CLAUDE.md` par le contenu de `review/CLAUDE.md`
- Écrire le `README.md` final (contenu déjà rédigé — cf. fichier `README.md` à la racine)
- Supprimer ou archiver le dossier `review/` après usage

**Hors périmètre :** tout code Java fonctionnel dans les modules.

### Modules Maven à créer

```
np4logs-parent (pom.xml racine)
├── np4logs-core              (packaging jar, pas de dépendance Quarkus)
├── np4logs-dsl               (packaging jar, pas de dépendance Quarkus)
├── np4logs-compiler/
│   ├── pom.xml               (module agrégateur)
│   ├── np4logs-compiler-frontend
│   ├── np4logs-compiler-ir
│   ├── np4logs-compiler-bytecode
│   ├── np4logs-compiler-sentinel
│   └── np4logs-compiler-secops
├── np4logs-agent             (packaging jar, Quarkus)
├── np4logs-importer-sigma    (packaging jar, pas de dépendance Quarkus)
├── np4logs-testkit           (scope test uniquement)
└── np4logs-deployment        (pas de src/, contient Docker et docker-compose)
```

Modules **V2 — à créer vides avec un `README.md` "not implemented"**, ne pas coder :
- `np4logs-control`
- `np4logs-management`
- `np4logs-console`
- `np4logs-bridges/np4logs-bridge-sentinel`
- `np4logs-bridges/np4logs-bridge-secops`

### État attendu en sortie

- `./mvnw clean install` passe (tous les modules compilent, même vides)
- `CLAUDE.md` reflète la vision NP4Logs (contenu de `review/CLAUDE.md`)
- `README.md` est le fichier final rédigé
- Aucune référence à `io.eventflow` ou `EventFlow` dans les POMs

### Contraintes

- **Pas de Lombok** dans aucun module — les records Java 21 remplacent `@Data`, `@Builder`, etc.
- **Java 21** — utiliser les features modernes (records, sealed interfaces, pattern matching)
- **Quarkus 3.x** uniquement dans `np4logs-agent`
- Les versions de dépendances sont gérées dans le parent POM via `<dependencyManagement>`

---

## Phase 1 — Modules noyau

### Objectif

Implémenter les types partagés et l'AST du DSL dont dépendent le compilateur (Phase 2) et l'agent (Phase 3). Cette phase doit être **stable avant de démarrer la Phase 2** — l'AST est le contrat entre le frontend et les backends compilateur.

### Prérequis

Phase 0 terminée : projet compile avec modules vides.

### Périmètre

**Dans le périmètre :**

**`np4logs-core`** — types de base, aucune dépendance JPA/MongoDB/Quarkus :
- `FieldPath` — chemin typé vers un champ de log (ex. `src_ip`, `event.type`)
- `LogPacket` — record représentant un log en transit dans le pipeline (header + payload + trail)
- `SemVer` — record version sémantique
- Types primitifs du DSL : `IpV4`, `IpV6`, `LogTimestamp`
- Enums communs : `AlertSeverity`, `SinkType`, `ConnectorType`

**`np4logs-dsl`** — AST et IR, dépend de `np4logs-core` uniquement :
- AST (records immuables, sealed interfaces) pour chaque construction du DSL :
  - `HeaderDecl`, `FieldDecl`, `FieldType`
  - `RegisterDecl`, `RegisterValue`
  - `TableDecl`, `TableKey`, `ActionDecl`
  - `PipelineDecl`, `SequenceExpr`, `ApplyStmt`
  - `NP4LogsProgram` — nœud racine
- IR (Intermediate Representation) : version aplatie et validée de l'AST, optimisable
- `Diagnostic` — erreur/warning/info avec position dans le source (utilisé par le frontend)

**`np4logs-importer-sigma`** — conversion règles Sigma → AST NP4Logs, dépend de `np4logs-dsl` :
- Migrer le parser SIGMA existant depuis `eventflow-common/sigmarules/`
- Adapter la sortie pour produire un `NP4LogsProgram` (AST)
- Conserver les tests unitaires existants, les adapter à la nouvelle API

**Hors périmètre :** ANTLR4, ByteBuddy, Quarkus, tout code compilateur ou agent.

### État attendu en sortie

- `np4logs-core` et `np4logs-dsl` : types compilés, zéro dépendance externe hors Jackson
- `np4logs-importer-sigma` : peut convertir une règle SIGMA YAML en `NP4LogsProgram`
- Tests unitaires de l'importer passent (`./mvnw test -pl np4logs-importer-sigma`)
- L'AST est **considéré stable** — toute modification ultérieure est un breaking change

### Contraintes

- **Pas de null en API publique** : utiliser `Optional<T>` pour les champs absents
- **`Instant` et `Duration`** pour le temps — jamais `Date`, `long` millis, `Calendar`
- **`UUID`** pour les identifiants techniques, `String` pour les identifiants métier (rule_key)
- **`sealed interface`** pour les ADT de l'AST — toujours `sealed interface X permits A, B, C`
- Javadoc obligatoire sur toutes les classes et méthodes publiques de `np4logs-dsl`

### Points d'attention

- L'AST doit couvrir **tous** les backends cibles (bytecode JVM, Sentinel, SecOps) : ne pas le concevoir uniquement pour le premier backend implémenté
- Le parser SIGMA produit un sous-ensemble du DSL — ne pas confondre le format d'import avec le DSL complet
- Aucune logique de compilation dans ces modules : uniquement des types et des conversions

---

## Phase 2 — Compilateur DSL

### Objectif

Implémenter le compilateur complet : parsing d'un fichier `.lp` → analyse statique → IR → génération vers les trois cibles (bytecode JVM, Sentinel, SecOps). À l'issue de cette phase, on peut compiler et vérifier une règle sans agent.

### Prérequis

Phase 1 terminée et AST stable (`np4logs-core`, `np4logs-dsl` compilés et testés).

### Périmètre

Les cinq sous-modules du compilateur sont développés **dans cet ordre strict** (chaque étape dépend de la précédente) :

#### `np4logs-compiler-frontend`

- Grammaire ANTLR4 : fichier `NP4LogsDsl.g4` dans `src/main/antlr4/`
- La grammaire couvre les 7 blocs du DSL : `header`, `register`, `table`, `action`, `pipeline`, `sequence`, `policy`
- Visiteur ANTLR → `AstBuilder` qui produit un `NP4LogsProgram`
- Pipeline d'analyseurs statiques (`AnalyzerPipeline`) :
  - Vérification des types de champs
  - Détection des actions non déclarées
  - Détection des tables non utilisées dans les pipelines
  - Absence de shadowing de règles (priorité)
- Chaque analyseur émet des `Diagnostic` (erreur/warning/info) avec position source
- Tests : property-based avec jqwik sur les invariants de la grammaire ; golden files pour les cas nominaux

#### `np4logs-compiler-ir`

- `IrBuilder` : transforme le `NP4LogsProgram` (AST) en IR aplati et validé
- Optimiseur : fusion de tables compatibles, élimination de règles mortes (priorité shadow)
- L'IR est le contrat entre le frontend et tous les backends — **toute modification est un breaking change**

#### `np4logs-compiler-bytecode`

- Backend JVM via **ByteBuddy**
- Génère une classe Java par pipeline, chargeable via `ClassLoader`
- **Important** : la génération doit se faire en mode JVM (pas dans un binaire natif GraalVM). Le bytecode généré est ensuite sérialisé en bytes pour être envoyé à un agent — cf. contrainte GraalVM ci-dessous
- Interface produite : `CompiledPipeline` — méthode `process(LogPacket): ProcessingResult`
- Tests JMH pour valider les performances du bytecode généré

#### `np4logs-compiler-sentinel`

- Backend KQL/DCR : produit des règles Microsoft Sentinel déployables
- Types de règles générés selon la construction DSL :
  - Table simple → *Scheduled analytics rule* ou *DCR transformation*
  - Sequence → *NRT analytics rule*
- Sortie : `SentinelCompilationResult` contenant les fichiers ARM/JSON des règles
- Tests golden files : pour chaque règle DSL de référence, vérifier le KQL produit

#### `np4logs-compiler-secops`

- Backend YARA-L 2.0 : produit des règles Google SecOps déployables
- Correspondances :
  - Table à match exact → règle single-event
  - Sequence → règle multi-event
- Attention aux plafonds : 1000 single-event, 75 multi-event (par tenant, tier standard)
- Tests golden files : même jeu de règles de référence que pour Sentinel
- **Parité stricte** : pour chaque règle DSL de référence, le résultat Sentinel et le résultat SecOps doivent produire les mêmes alertes sur les mêmes événements d'entrée — vérifier via le test runner d'équivalence

### Interface publique du compilateur

```java
// Point d'entrée unique
public interface NP4LogsCompiler {
    CompilationResult compile(Path sourcePath, Set<CompilerTarget> targets);
    CompilationResult compile(String source, Set<CompilerTarget> targets);
}

public enum CompilerTarget { BYTECODE_JVM, SENTINEL, SECOPS }
```

### État attendu en sortie

- `./mvnw test -pl np4logs-compiler/np4logs-compiler-frontend` passe
- Une règle `.lp` complète (ex. détection brute-force du README) compile vers les trois cibles sans erreur
- Les tests d'équivalence Sentinel/SecOps passent sur le jeu de règles de référence
- Aucune génération de classe au runtime dans un contexte GraalVM natif

### Contraintes

- **ByteBuddy + GraalVM** : ne pas générer de classes au runtime dans le binaire natif. Le compilateur tourne en JVM ; le bytecode sérialisé est envoyé à l'agent. Cf. `review/CLAUDE.md` § 8 "Compatibilité native GraalVM"
- **Parité stricte** : ne jamais ajouter une construction DSL sans l'implémenter dans *tous* les backends actifs
- La grammaire ANTLR4 est **non-Turing-complète** par conception : pas de boucles, pas de récursion, pas de flottants — c'est voulu, ne pas l'étendre
- Templates de génération de code dans `src/main/resources/templates/` (Qute ou StringTemplate)

---

## Phase 3 — Agent V1

### Objectif

Implémenter l'agent autonome Quarkus : il charge des règles compilées (bytecode JVM produit par la Phase 2), ingère des logs via plusieurs connecteurs, les fait traverser le pipeline match-action, et les route vers les sinks configurés. En V1, l'agent est **entièrement standalone** — pas de dépendance à un contrôleur distant.

### Prérequis

- Phase 1 terminée (`np4logs-core`, `np4logs-dsl` stables)
- Phase 2 sous-module `np4logs-compiler-bytecode` opérationnel (interface `CompiledPipeline` disponible)

### Périmètre

#### Connecteurs (`io.np4logs.agent.connectors`)

Interface à implémenter : `LogConnector` — émet un `Multi<LogPacket>` (Mutiny).

| Connecteur | Protocole | Notes |
|------------|-----------|-------|
| REST | HTTP POST JSON | Endpoint `/api/v1/logs/in` |
| Kafka | Kafka consumer | Topics configurables |
| OTLP | OTLP/gRPC ou HTTP | Logs Data Model OTel |
| Syslog | UDP/TCP RFC 5424 | Parser inclus |

#### Runtime data plane (`io.np4logs.agent.engine`)

- Charge le bytecode compilé depuis un fichier local (V1) ou depuis la mémoire (V2)
- Exécute `CompiledPipeline.process(LogPacket)` pour chaque log entrant
- **Vert.x event loops uniquement** dans le chemin chaud — pas de virtual threads, pas de `Uni<T>` dans le pipeline CPU-bound
- Pool d'objets pour les `LogPacket` : éviter les allocations GC dans le chemin chaud
- Backpressure : files bornées, retour 429 si saturation, jamais bloquer indéfiniment
- `Trail INT-log` : chaque `LogPacket` accumule la liste des règles déclenchées (auditabilité)

#### Sinks (`io.np4logs.agent.sinks`)

Interface à implémenter : `LogSink` — méthodes `send`, `sendBatch`, `close`. **Virtual threads** (`@RunOnVirtualThread`) car I/O-bound.

| Sink | Destination |
|------|-------------|
| Sentinel | Log Ingestion API (DCR endpoint) |
| SecOps | Chronicle Ingestion API |
| Kafka | Topic configurable |
| File | Rotation journalière, format JSON lignes |
| Webhook | HTTP POST générique |
| OTLP | OTLP/gRPC exporter |

Retry + backoff via SmallRye Fault Tolerance (`@Retry`, `@CircuitBreaker`) sur tous les sinks.

#### Mode hybride (V1)

- L'agent charge un fichier de règles `.lp` au démarrage, le compile via `NP4LogsCompiler`, et charge le bytecode résultant
- La recompilation à chaud sur modification du fichier est optionnelle (Quarkus `@Startup` + Watcher)
- Pas de communication avec un contrôleur distant en V1

#### Persistence

- **Hibernate Reactive + Panache (Postgres)** pour l'état des registers qui doit survivre à un redémarrage
- Les registers à durée de vie courte (< 60s) peuvent rester en mémoire (Caffeine, shardé par hash)
- **Pas de MongoDB** dans NP4Logs

#### Configuration

Toute la configuration via `application.properties` et `@ConfigMapping`. Aucune valeur hardcodée.

```properties
np4logs.agent.rules-file=rules/auth_detect.lp
np4logs.connector.rest.enabled=true
np4logs.connector.kafka.bootstrap-servers=localhost:9092
np4logs.sink.sentinel.dcr-endpoint=https://...
np4logs.sink.file.path=logs/output
```

### État attendu en sortie

- L'agent démarre avec `./mvnw quarkus:dev -pl np4logs-agent`
- Envoyer un log JSON sur `POST /api/v1/logs/in` déclenche le pipeline et route vers au moins un sink
- Les tests `@QuarkusTest` + Testcontainers (Postgres, Kafka) passent
- `./mvnw clean install` passe sans erreur

### Contraintes

- **Data plane = Vert.x event loops** (CPU-bound) — ne jamais bloquer, ne jamais utiliser virtual threads dans le pipeline
- **Sinks = virtual threads** (I/O-bound) — `@RunOnVirtualThread` systématique
- **Pas de `CompletableFuture`** dans le nouveau code
- **Pas de Lombok** — records uniquement
- **Pas de null en API publique** — `Optional<T>` ou `Uni<T>` vides
- GraalVM native : tout ce qui utilise la réflexion doit avoir `@RegisterForReflection`
- Pagination obligatoire sur les endpoints de listing (page, size, max 100)
- Rate limiting sur l'endpoint d'ingestion REST

---

## Phase 4 — Infrastructure et tests

### Objectif

Compléter l'écosystème : bibliothèques de headers sémantiques, kit de tests partagé, et déploiement Docker. Cette phase peut démarrer en parallèle de la Phase 3 sur les composants indépendants (`np4logs-headers`, `np4logs-testkit`).

### Prérequis

- Phase 1 terminée pour `np4logs-testkit` et `np4logs-headers`
- Phase 3 terminée pour `np4logs-deployment`

### Périmètre

#### `np4logs-testkit`

- Datasets de référence pour les benchmarks : HDFS, BGL, Thunderbird (chemins vers ressources de test)
- Utilitaires `@QuarkusTest` partagés : factories de `LogPacket`, assertions customs
- Générateur d'événements synthétiques (remplace `test-environment/event-generator/`)
- Testcontainers helpers : Postgres, Kafka, démarrage agent en mode test

#### `np4logs-headers` (sous-modules)

Bibliothèques de `HeaderDecl` prégénérées pour les schémas standards, utilisables dans les fichiers `.lp` via `import` :

- `np4logs-headers-ocsf` — Open Cybersecurity Schema Framework v1.3+
- `np4logs-headers-ecs` — Elastic Common Schema (mapping)
- `np4logs-headers-otel` — OpenTelemetry Logs Data Model

Générés via annotation processor au build time (pas de réflexion runtime).

#### `np4logs-deployment`

- `Dockerfile` pour `np4logs-agent` (JVM et profil natif GraalVM)
- `docker-compose.yml` : agent + Postgres + Kafka (développement local)
- Suppression des services EventFlow obsolètes (MongoDB, Controller, Wazuh, Mininet, OVS)
- Grafana + Prometheus : conserver pour les métriques Micrometer de l'agent

### État attendu en sortie

- `docker compose up` démarre un agent fonctionnel avec Postgres et Kafka
- Le générateur d'événements peut alimenter l'agent et vérifier la sortie dans les sinks
- Les headers OCSF/ECS/OTel sont importables dans un fichier `.lp`

---

## Phase 5 — Control plane distribué (V2)

> **Non démarrée. Hors périmètre de la migration.**  
> Démarrer uniquement après une release V1 stable et utile en standalone.

Modules concernés : `np4logs-control`, `np4logs-management`, `np4logs-console`, `np4logs-bridges/`.

Concepts clés V2 (pour référence future) :
- Push de règles à chaud depuis le contrôleur vers les agents via gRPC
- Mécanisme table-miss / packet-in : l'agent remonte les logs sans match au contrôleur
- Consensus distribué via Atomix (Raft)
- Multi-tenant : `tenant_id` vérifié sur chaque ressource, registers shardés par `(tenant_id, key)`
- Console web : Quinoa + Next.js + tRPC
- RBAC : OIDC claims en V1, OpenFGA en V2

---

## Annexes

### Décisions d'architecture enregistrées

| Décision | Raison |
|----------|--------|
| Pas de Lombok | Incompatibilités GraalVM + complexité avec annotation processors ; records Java 21 suffisent |
| Pas de MongoDB | Supprimé avec le Controller EventFlow ; Postgres + Hibernate Reactive couvre les besoins de l'agent |
| Compilateur en mode JVM uniquement | ByteBuddy ne peut pas générer de classes à runtime dans un binaire natif GraalVM |
| Vert.x event loops dans le data plane | Le pipeline est CPU-bound ; les virtual threads sont réservés aux sinks I/O-bound |
| AGPLv3 | Cohérent avec les objectifs OSS ; dépendances compatibles (Apache 2.0, MIT, LGPL, EPL) |
| V1 avant V2 | Le control plane sans agent stable ne sert à rien |

### Références

- `CLAUDE.md` — conventions de code, stack, patterns à suivre (source de vérité pour l'agent IA)
- `README.md` — présentation du projet
- `docs/specs/specs_fonctionnelles_NP4Logs_v2.md` (SF-NP4Logs-v2.0) — vision produit, cas d'usage, parcours utilisateurs
- `docs/specs/specs_techniques_NP4Logs_v3_java.md` (ST-NP4Logs-v3.0-java) — architecture Java/Quarkus, modèle de données, ADRs
- `docs/specs/specs_agent_NP4Logs_v1.md` (SA-NP4Logs-Agent-v1.0) — agent V1 standalone : connecteurs, sinks, mode hybride

> Note : le dossier `review/` (qui contenait `CLAUDE.md` et `synthese_generale_v2.docx`) a été archivé et supprimé en Phase 0. Son contenu a été intégré dans `CLAUDE.md` et les specs ci-dessus.