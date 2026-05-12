# Spécifications techniques — Plateforme NP4Logs (Java/Quarkus)

**Pipeline programmable de logs avec DSL P4-inspiré, multi-SIEM**

| | |
|---|---|
| **Référence projet** | ST-NP4Logs-v3.0-java |
| **Date** | Avril 2026 |
| **Auteur** | Product Owner IT (avec input architecture) |
| **Document compagnon** | [SF-NP4Logs-v2.0](specs_fonctionnelles_NP4Logs_v2.md) (spécifications fonctionnelles, inchangées) |
| **Plan de migration** | [docs/migration/PLAN.md](../migration/PLAN.md) — phases de réalisation et état d'avancement |
| **Périmètre** | Plateforme complète : compilateur multi-SIEM + runtime distribué + control plane + audit + multi-tenant SaaS |
| **Distribution** | Édition Community AGPLv3 + Édition SaaS commerciale |
| **Stack technique** | Java 21 LTS + Quarkus 3.x. Déploiement natif (GraalVM Mandrel) sur le data plane et les composants chauds, JVM HotSpot pour le reste. |
| **Stratégie d'exécution DSL** | Génération de bytecode JVM via ByteBuddy/ASM, exploitation du JIT HotSpot. |

---

## Sommaire

1. Vue d'ensemble de l'architecture
2. Choix de stack Java et justifications
3. Modèle de données et schémas
4. Le langage DSL — sémantique et grammaire
5. Pipeline de compilation et IR
6. Backends de compilation (bytecode JVM, Sentinel, SecOps)
7. Vérification d'équivalence cross-cibles
8. Runtime distribué (mode avancé)
9. Control plane et distribution des règles
10. Trail INT-log et audit
11. Multi-tenant SaaS — implémentation
12. Sécurité technique
13. Standards externes — intégration technique
14. Importateur Sigma
15. Tests, validation et benchmarks
16. Déploiement et opérations
17. Observabilité interne
18. Build natif GraalVM — contraintes et bonnes pratiques
19. ADR à produire et roadmap technique
20. Risques techniques

---

## 1. Vue d'ensemble de l'architecture

### 1.1 Architecture en trois plans + multi-tenant

L'architecture reprend la séparation canonique du SDN (data / control / management plane) transposée aux logs, augmentée d'une couche tenant pour le SaaS multi-tenant.

```
┌──────────────────────────────────────────────────────────────────────┐
│              MANAGEMENT PLANE (multi-tenant) — Quarkus JVM           │
│  • Catalogue de règles (PostgreSQL via Hibernate/Panache + Git)      │
│  • Politiques de conformité par tenant (RGPD, NIS2, HIPAA)           │
│  • Audit log immuable (append-only, hash-chained)                    │
│  • Console web (Quinoa + Next.js)  + API REST (RESTEasy Reactive)    │
│  • API GraphQL (SmallRye GraphQL)                                    │
│  • Facturation et metering                                           │
└───────────────────────────┬──────────────────────────────────────────┘
                            │ gRPC (Quarkus gRPC) + mTLS
┌───────────────────────────▼──────────────────────────────────────────┐
│              CONTROL PLANE (multi-tenant) — Quarkus JVM              │
│  • Compilateur DSL → IR → backends (bytecode, Sentinel, SecOps)      │
│  • Validateur statique (typage, conflits, terminaison, parité)       │
│  • Vérificateur d'équivalence cross-cibles                           │
│  • Distributeur de règles (Atomix Raft, gRPC streaming)              │
│  • Compilateur Sigma → DSL                                           │
│  • Bridge SIEM : ARM API (Sentinel) + Detection API (SecOps)         │
└──────────┬───────────┬───────────────┬──────────────────┬────────────┘
           │           │               │                  │
           │ gRPC      │ ARM REST      │ Detection gRPC   │ gRPC
           │           │               │                  │
┌──────────▼───┐  ┌────▼─────┐   ┌─────▼─────┐    ┌───────▼──────────┐
│  Tenant A    │  │ Sentinel │   │ Google    │    │  Tenant B        │
│  Data Plane  │  │ (KQL/DCR │   │ SecOps    │    │  Data Plane      │
│  Quarkus     │  │ déployé) │   │ (YARA-L   │    │  Quarkus natif   │
│  natif       │  └──────────┘   │ déployé)  │    │  (mode avancé)   │
│  (GraalVM)   │                 └───────────┘    └──────────────────┘
│              │
│  ┌────────── DATA PLANE (Quarkus natif, par tenant) ───────────┐
│  │  Encapsulator → Parser → MAT pipeline → Deparser           │
│  │  • Vert.x event loops pour I/O                             │
│  │  • Bytecode JVM (généré par ByteBuddy) pour les règles     │
│  │  • Caffeine pour les registers (cache ConcurrentHashMap)   │
│  │  ↕ Trail INT-log builder                                   │
│  └────────────────────────────────────────────────────────────┘
└──────────────┘
       ▲
       │ OTLP (Quarkus OpenTelemetry), Syslog, Fluent, JSON, Kafka
       │
   Sources tenant A
```

### 1.2 Composants principaux

| Composant | Plan | Rôle | Stack Java/Quarkus |
|---|---|---|---|
| Compilateur DSL | Control | DSL → IR → backends | Quarkus JVM, ANTLR4 pour parser, ByteBuddy pour gen bytecode |
| Validateur statique | Control | Typage, conflits, terminaison, parité | Java 21 + algèbres custom |
| Vérificateur d'équivalence | Control | Test runner cross-cibles | Quarkus + Testcontainers |
| Distributeur de règles | Control | Raft + gRPC streaming | Atomix 3.x ou délégation à etcd, Quarkus gRPC |
| Bridge Sentinel | Control | API ARM Microsoft.SecurityInsights | Quarkus REST Client Reactive + Azure SDK for Java |
| Bridge SecOps | Control | API Detection Engine Google Cloud | Quarkus gRPC + Google Cloud Java Client |
| Importateur Sigma | Control | Sigma YAML → DSL AST | SnakeYAML + visiteurs maison |
| Encapsulator | Data | Parsing source → record typé | Quarkus natif, Vert.x parsers, Jackson Streaming pour JSON |
| Parser DSL | Data | Application du `header` | Code généré au build (annotation processor) |
| MAT Pipeline | Data | Exécution des tables match-action | **Bytecode JVM exécuté directement par HotSpot** |
| Register Store | Data | Mémoire d'état partitionnée | Caffeine + sharding par hash |
| Deparser | Data | Sérialisation + trail INT-log | Jackson CBOR, Vert.x buffer |
| Catalogue | Management | Versioning, audit | PostgreSQL via Hibernate ORM Panache |
| Console | Management | UI Operator/DPO/SOC | Quinoa (Quarkus) + Next.js + tRPC |
| API publique | Management | REST + GraphQL | RESTEasy Reactive + SmallRye GraphQL |
| Audit log | Management | Append-only, hash-chained | Quarkus + S3/Azure Blob via SDK |

### 1.3 Choix de langage : Java 21 + Quarkus 3.x

Justification :

- **Productivité** : équipe maîtrise Java, écosystème mature, recrutement aisé.
- **Performance native** : Quarkus + GraalVM Mandrel produit des binaires natifs de 30-80 Mo qui démarrent en < 200 ms et atteignent 70-80 % des performances Rust sur ce profil de charge.
- **Loom (virtual threads)** : Java 21 LTS apporte les virtual threads, idéaux pour les workers I/O (sinks vers Sentinel/SecOps) et le control plane.
- **Vert.x event loops** : pour le data plane CPU-bound, on reste sur des event loops fixes (un par core) pour éviter le coût de scheduling des virtual threads. Les VT sont réservés aux workers I/O et au control plane.
- **Écosystème SecOps** : connecteurs vers les SIEM enterprise tous présents en Java (SAP, ServiceNow, ESB, JMS).
- **Bytecode JVM dynamique** : ByteBuddy permet de générer du bytecode JVM à la compilation des règles, ce qui exploite le JIT HotSpot. C'est potentiellement **plus performant** qu'un interpréteur custom à terme.
- **Dual mode JVM/natif** : Quarkus est conçu pour un parcours « dev en JVM, prod en natif » sans changer de stack. Permet de garder un debug rapide en dev tout en bénéficiant du natif en prod.

### 1.4 Topologies de déploiement

Trois topologies sont supportées :

1. **Mono-binaire natif** : tous les composants dans un seul exécutable Quarkus natif (~80 Mo). Cas : dev local, démo, déploiement self-hosted Community simple.
2. **Containers Docker / docker-compose** : composants séparés (control plane en JVM, data plane en natif). Cas : self-hosted production simple.
3. **Helm chart Kubernetes** : production scale-out. Cas : SaaS managé, gros tenants self-hosted.

Le SaaS managé tourne exclusivement en Kubernetes (multi-cluster pour l'isolation régionale).

---

## 2. Choix de stack Java et justifications

### 2.1 Récapitulatif de la stack

| Domaine | Choix | Alternatives écartées | Justification |
|---|---|---|---|
| **Langage** | Java 21 LTS | Java 17, Kotlin | Loom (virtual threads), pattern matching, records, sealed classes natifs |
| **Framework** | Quarkus 3.x | Spring Boot 3, Micronaut | Native first-class via Mandrel, démarrage rapide, faible empreinte, Kubernetes-native |
| **Build natif** | GraalVM Mandrel | GraalVM CE | Mandrel est la distribution Red Hat optimisée Quarkus, recommandée par l'éditeur |
| **HTTP/REST** | RESTEasy Reactive | Spring WebFlux, Helidon | Intégration native Quarkus, support virtual threads via `@RunOnVirtualThread` |
| **gRPC** | Quarkus gRPC (basé sur Vert.x) | grpc-java natif | Intégration first-class avec Mutiny, support natif GraalVM |
| **Persistence** | Hibernate Reactive avec Panache | JPA classique, jOOQ, JDBC direct | Productivité, intégration Quarkus, support Vert.x reactive |
| **Validation** | Hibernate Validator (Bean Validation 3.0) | Custom | Standard Jakarta EE, supporté en natif |
| **Sérialisation** | Jackson + Jackson CBOR | Jakarta JSON-B, Avro | Maturité, support natif via Jackson modules |
| **Parsing DSL** | ANTLR4 | JavaCC, parser maison | Générateur mature, target Java first-class, runtime petit |
| **Génération bytecode** | ByteBuddy | ASM direct, Javassist | API plus haute, type-safe, supporte les optimisations modernes |
| **Cache / Registers** | Caffeine | Ehcache, Hazelcast | Performance state-of-the-art, faible empreinte, support natif |
| **Raft** | Atomix 3.x | etcd externe (jetcd) | Choix à confirmer ADR-002, Atomix permet l'embarqué, etcd l'externalisation |
| **Sandboxing extern** | Chicory (WASM Java) ou processus séparés | wasmtime via JNI | Pure Java, supporté natif, plus simple en multi-tenant |
| **YAML (Sigma import)** | SnakeYAML Engine 2.x | Jackson YAML | Support YAML 1.2, plus permissif sur les variantes Sigma |
| **Tests unit/integration** | JUnit 5 + AssertJ + Mockito + Quarkus Test | TestNG | Standard de l'écosystème Quarkus |
| **Property-based** | jqwik | QuickTheories | API plus naturelle pour Java moderne |
| **Tests intégration** | Testcontainers | Docker manuel | Support natif Quarkus Dev Services |
| **Benchmarks** | JMH | Custom | Gold standard JVM benchmarking |
| **Métriques** | Micrometer (via Quarkus) | Dropwizard, Java agent | Standard, support OTLP natif |
| **Tracing** | OpenTelemetry SDK (Quarkus) | Jaeger client direct | Standard OTLP |
| **Logs internes** | JBoss Logging + Quarkus | SLF4J/Logback | Intégration native Quarkus, support Mutiny context |

### 2.2 Mode de déploiement par composant

| Composant | Mode | Raison |
|---|---|---|
| **Data plane runtime** | **Natif (Mandrel)** | Démarrage rapide à scale-out, faible empreinte, latence prédictible (pas de warmup JIT) |
| **Encapsulator** | Natif | I/O-intensive, scale-out, démarrage rapide |
| **Control plane** | JVM HotSpot (G1GC ou ZGC) | Beaucoup de réflexion (Hibernate, ANTLR, ByteBuddy) ; le JIT amortit largement le startup ; pas de besoin de scale-out rapide |
| **Compilateur DSL** | JVM HotSpot | Idem control plane ; compilation est I/O et CPU-mixte |
| **Console + API** | JVM HotSpot | Workload classique web, réflexion Hibernate/Jackson lourde |
| **Bridges SIEM** | JVM HotSpot | Utilise SDK Azure et Google qui font lourdement de la réflexion |
| **Test runner équivalence** | JVM HotSpot | Job batch, pas critique sur démarrage |

**Note importante** : ce déploiement mixte exige une discipline stricte sur le data plane natif :
- Pas de réflexion runtime non déclarée.
- Pas de proxies dynamiques (CDI fortement contraint).
- Configuration explicite des classes à inclure dans l'image native (`quarkus.native.additional-build-args`).
- ByteBuddy en mode **Class redefinition à la compilation**, pas runtime (cf. § 18).

### 2.3 Concurrence : event loops vs virtual threads — guide d'usage

Choisir le modèle selon le profil de charge :

| Composant | Modèle | Justification |
|---|---|---|
| **Data plane MAT pipeline** | Vert.x event loops (1 par CPU core) | CPU-bound, pas de blocage I/O, pas besoin de VT |
| **Sinks vers SIEM (HTTP)** | Virtual threads via `@RunOnVirtualThread` | I/O-bound, blocage acceptable, code simple |
| **Control plane gRPC services** | Virtual threads | I/O-bound, requêtes Postgres + appels RPC |
| **Compilation DSL** | Pool dédié (`Executors.newVirtualThreadPerTaskExecutor()`) | CPU + I/O mixé, on profite de la simplicité VT |
| **Encapsulator (parsing entrant)** | Vert.x event loops + workers VT pour parsing lourd | Le parser TCP/HTTP est event-loop, le post-traitement va sur VT |
| **Background jobs** (drift detection, audit export) | Virtual threads | I/O-bound, parallélisable trivialement |

**Règle d'or** : les virtual threads ne sont **pas** une accélération ; elles permettent de garder un style de code synchrone simple sans sacrifier le throughput. Sur du code CPU-bound pur, elles n'apportent rien de plus qu'un pool fixe.

### 2.4 Structure Maven / Gradle

Maven multi-module retenu (alternative Gradle dans ADR-014) :

```
np4logs-parent (pom.xml parent, gestion versions)
├── np4logs-core              # types communs, utilités
├── np4logs-dsl               # AST, validateur, IR
├── np4logs-compiler          # compilateur (orchestrateur)
│   ├── np4logs-compiler-frontend     # parser ANTLR + analyse statique
│   ├── np4logs-compiler-ir           # IR + optimiseur
│   ├── np4logs-compiler-bytecode     # backend bytecode JVM (ByteBuddy)
│   ├── np4logs-compiler-sentinel     # backend KQL/DCR/ARM
│   └── np4logs-compiler-secops       # backend YARA-L 2.0
├── np4logs-runtime           # data plane Quarkus (natif)
├── np4logs-control           # control plane Quarkus (JVM)
├── np4logs-management        # management plane (catalogue, audit)
├── np4logs-console           # console web (Quinoa + Next.js)
├── np4logs-bridges           # bridges SIEM
│   ├── np4logs-bridge-sentinel
│   └── np4logs-bridge-secops
├── np4logs-headers           # bibliothèques OCSF, ECS, OTel
│   ├── np4logs-headers-ocsf
│   ├── np4logs-headers-ecs
│   └── np4logs-headers-otel
├── np4logs-importer-sigma    # importateur Sigma → DSL
├── np4logs-testkit           # utilitaires de test, datasets
└── np4logs-deployment        # Helm chart, Dockerfiles
```


---

## 3. Modèle de données et schémas

### 3.1 Représentation interne d'un log

Après parsing, un log est représenté par un **Java record** (Java 16+) typé aligné sur le `header` DSL. La structure inclut systématiquement des métadonnées système.

```java
// Généré automatiquement par le compilateur DSL pour chaque header déclaré
public record AuthLog(
    // Champs déclarés dans le header DSL
    Instant time,
    AuthActivity activityId,
    NetworkEndpoint srcEndpoint,
    User user,
    AuthStatus status,

    // Métadonnées système (toujours présentes)
    LogMeta meta
) {}

public record LogMeta(
    UUID logId,                  // ID unique attribué à l'ingestion
    UUID tenantId,               // pour isolation multi-tenant
    UUID workspaceId,            // pour scoping
    Instant ingestedAt,          // pour mesurer la latence interne
    SourceRef source,            // connecteur d'origine
    List<TrailStep> trail,       // trail INT-log (capacité initiale 8)
    String schemaUri             // ex. "ocsf:v1.3:authentication"
) {}

public record TrailStep(
    Instant timestamp,
    String nodeId,
    UUID ruleId,
    SemVer ruleVersion,
    String actionId,
    List<FieldOp> transformations,
    Optional<byte[]> registerStateHash,  // pour audit forensic
    Optional<byte[]> signature
) {}

public sealed interface FieldOp permits
    FieldOp.HashField,
    FieldOp.RedactField,
    FieldOp.TruncateField,
    FieldOp.GeoDrop,
    FieldOp.SetField {

    record HashField(String fieldPath, HashAlgo algo) implements FieldOp {}
    record RedactField(String fieldPath) implements FieldOp {}
    record TruncateField(String fieldPath, int n) implements FieldOp {}
    record GeoDrop(String fieldPath, String countryDropped) implements FieldOp {}
    record SetField(String fieldPath, JsonNode value) implements FieldOp {}
}
```

**Choix d'implémentation** :

- **Records** plutôt que classes traditionnelles : immuabilité par défaut, `equals/hashCode/toString` auto-générés, lisibilité.
- **`sealed interface`** pour les enums riches type `FieldOp` : pattern matching exhaustif avec `switch` (Java 21).
- **`List` avec capacité initiale 8** : optimisation pour le cas commun où peu de règles s'appliquent par log. À allouer via `new ArrayList<>(8)` pour éviter le redimensionnement.
- **Pas d'allocation directe au runtime** : les records `AuthLog` sont créés via un **object pool** dédié (Vert.x `RecyclableBuffer` style) pour éviter la pression GC.

### 3.2 Bibliothèque de headers OCSF

Le projet maintient une bibliothèque **générée à partir du schéma OCSF officiel** par un annotation processor Java :

```
@OcsfSchema(version = "1.3", eventClass = "authentication")
public class GeneratedOcsfAuthentication {
    // Code généré : record + builder + validateur
}
```

Le générateur (`np4logs-headers-ocsf-generator`) consomme le repo `ocsf-schema` (Linux Foundation) et produit les records au build time. Un job CI mensuel propose une PR de mise à jour.

### 3.3 Représentation des registers

Chaque `register` du DSL est compilé en une structure type-safe partitionnée pour le scaling horizontal.

```java
public class Register<K, V> {
    private final Caffeine<Object, Object> cacheBuilder;
    private final List<Cache<K, RegisterEntry<V>>> shards;
    private final Duration window;
    private final UUID tenantId;
    private final RegisterMetrics metrics;
    private final EvictionPolicy evictionPolicy;
    private final OptionalInt maxEntries;

    public Register(RegisterConfig<K, V> config) {
        int shardCount = Math.min(2 * Runtime.getRuntime().availableProcessors(), 64);
        this.shards = new ArrayList<>(shardCount);
        for (int i = 0; i < shardCount; i++) {
            shards.add(buildShardCache(config));
        }
        // ...
    }

    public Optional<RegisterEntry<V>> get(K key) {
        return Optional.ofNullable(shardFor(key).getIfPresent(key));
    }

    public void update(K key, Function<RegisterEntry<V>, RegisterEntry<V>> updater) {
        shardFor(key).asMap().compute(key, (k, existing) ->
            updater.apply(existing != null ? existing : RegisterEntry.empty())
        );
    }

    private Cache<K, RegisterEntry<V>> shardFor(K key) {
        int idx = Math.floorMod(key.hashCode(), shards.size());
        return shards.get(idx);
    }
}

public record RegisterEntry<V>(
    V value,
    Instant firstSeen,
    Instant lastSeen,
    long matchedCount
) {
    public static <V> RegisterEntry<V> empty() {
        return new RegisterEntry<>(null, Instant.MIN, Instant.MIN, 0);
    }
}
```

**Pourquoi Caffeine** :
- Performance state-of-the-art (W-TinyLFU policy par défaut).
- Support natif TTL et expiration after access.
- Compatible image native GraalVM (avec configuration appropriée, cf. § 18).
- Métriques intégrées (hit rate, eviction count) exposables via Micrometer.

### 3.4 IR (intermediate representation) du DSL

Le compilateur produit une IR proche d'un graphe de tables match-action. Sérialisable via Jackson pour caching et debug.

```java
public record NP4LogsProgram(
    ProgramMeta meta,
    List<ImportDecl> imports,
    List<HeaderDecl> inputs,
    List<RegisterDecl> registers,
    List<PolicyDecl> policies,
    List<TableDecl> tables,
    List<TableRef> applyOrder,
    List<SequenceDecl> sequences,
    List<ActionDecl> actions,
    List<ExternDecl> externs,
    List<SinkRef> sinks
) {}

public record TableDecl(
    String name,
    int priority,
    Optional<Duration> idleTimeout,
    Optional<Duration> hardTimeout,
    List<MatchSpec> keys,
    List<ActionRef> actions,
    TableMissAction tableMiss
) {}

public sealed interface TableMissAction permits
    TableMissAction.Drop,
    TableMissAction.Forward,
    TableMissAction.Escalate {

    record Drop() implements TableMissAction {}
    record Forward(SinkRef sink) implements TableMissAction {}
    record Escalate() implements TableMissAction {}
}
```

L'IR est annotée `@RegisterForReflection` pour être incluse dans l'image native (utile pour le distributeur de règles qui peut échanger des IRs sérialisées entre nœuds).

### 3.5 Stockage du catalogue de règles

Le catalogue est stocké dans deux systèmes complémentaires :

- **Git** : source de vérité humaine ; chaque règle est un fichier `.lp` ; chaque commit est signé GPG ; les branches correspondent aux environnements (`dev`, `staging`, `prod`).
- **PostgreSQL** : index pour recherche, RBAC, audit, métriques. Mappé via Hibernate Reactive avec Panache :

```java
@Entity
@Table(name = "rules", indexes = {
    @Index(columnList = "tenant_id, workspace_id"),
    @Index(columnList = "parity_status")
})
public class Rule extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "tenant_id", nullable = false)
    public UUID tenantId;

    @Column(name = "workspace_id", nullable = false)
    public UUID workspaceId;

    @Column(name = "rule_key", nullable = false, length = 255)
    public String ruleKey;

    @Column(nullable = false, length = 32)
    public String version;          // SemVer

    @Column(name = "git_commit_sha", nullable = false, length = 40)
    public String gitCommitSha;

    @Column(columnDefinition = "TEXT", nullable = false)
    public String source;           // Contenu DSL

    @Column(columnDefinition = "BYTEA", nullable = false)
    public byte[] irBlob;           // IR sérialisée (CBOR)

    @ElementCollection
    @CollectionTable(name = "rule_targets")
    public Set<String> targets;

    @Enumerated(EnumType.STRING)
    @Column(name = "parity_status", nullable = false)
    public ParityStatus parityStatus;

    @Column(name = "deployed_to", columnDefinition = "JSONB")
    @JdbcTypeCode(SqlTypes.JSON)
    public Map<String, DeploymentInfo> deployedTo;

    @Column(name = "created_by", nullable = false)
    public UUID createdBy;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    public static Uni<List<Rule>> findByTenant(UUID tenantId) {
        return list("tenantId", tenantId);
    }

    public static Uni<Rule> findByKey(UUID tenantId, String ruleKey, String version) {
        return find("tenantId = ?1 and ruleKey = ?2 and version = ?3",
                    tenantId, ruleKey, version).firstResult();
    }
}
```


---

## 4. Le langage DSL — sémantique et grammaire

### 4.1 Sémantique formelle (esquisse)

Le DSL hérite de la sémantique opérationnelle de Petr4 (Doenges et al., POPL 2021) étendue aux primitives OpenFlow et CEP. Les éléments principaux :

- **État global** : un quintuplet $(C, R, S, T, M)$ où $C$ est le catalogue de règles actives, $R$ l'état des registers, $S$ l'état des sequences en cours, $T$ le temps logique, $M$ le management.
- **Configuration runtime** : pour un log $\ell$ entrant à temps $t$, la configuration est $\langle \ell, \sigma, \pi \rangle$ où $\sigma$ est l'état local et $\pi$ la position dans le pipeline.
- **Garanties prouvables** :
  - **Terminaison** : pour tout log et tout état, le pipeline termine en un nombre fini d'étapes.
  - **Déterminisme** : pour un même $(C, R, S, T, \ell)$, le résultat est unique.
  - **Non-shadowing** : si la priorité explicite est respectée, aucune règle de priorité $p$ n'est masquée par une règle de priorité $\geq p$.
  - **Préservation des invariants** : les invariants RGPD déclarés sont préservés par toute exécution.

La formalisation complète est l'objet d'une contribution scientifique de la thèse mentionnée. Le projet implémente un sous-ensemble exécutable et fournira progressivement des preuves mécanisées (Coq ou Lean) sur les fragments les plus stables.

### 4.2 Vérifications statiques implémentées en V1

| Vérification | Description | Implémentation Java |
|---|---|---|
| **Typage strict** | Cohérence types | Inférence Hindley-Milner restreinte, visiteur ANTLR |
| **Non-shadowing** | Aucune règle de priorité $p$ masquée par règle $\geq p$ | Analyse de couverture, BDDs via JavaBDD |
| **Terminaison** | Absence de boucle non bornée | Syntaxique : pas de `while`, pas de récursion |
| **Borne mémoire** | Tailles bornées | Analyse de typage |
| **Cohérence registers** | Type clé matche les indexations | Vérif. d'unification |
| **Invariants PII** | Tout `pii` consommé par hash/redact/truncate/geo_drop | Taint analysis (forward) via DFA |
| **Portabilité** | Si `targets: [sentinel, secops]`, toutes constructions `portable` | Visiteur AST + check |
| **Quotas SIEM** | Total règles ≤ quotas (50 NRT, etc.) | Comptage + alerte préventive |

### 4.3 Grammaire ANTLR4

Le parser DSL est généré par ANTLR4. Le fichier `NP4LogsDsl.g4` contient la grammaire complète :

```antlr
grammar NP4LogsDsl;

program       : (metaBlock | importDecl | headerDecl | registerDecl
                | tableDecl | actionDecl | externDecl | policyDecl
                | sinkDecl | pipelineDecl)* EOF ;

metaBlock     : 'meta' '{' metaField+ '}' ;
metaField     : ('id' | 'version' | 'author' | 'description' | 'severity')
                ':' STRING ';'
              | 'mitre' ':' '{' mitreField+ '}' ';'
              | 'targets' ':' '[' targetList ']' ';' ;
mitreField    : ('tactic' | 'technique') ':' STRING ';' ;
targetList    : target (',' target)* ;
target        : 'sentinel' | 'secops' | 'runtime' ;

importDecl    : 'import' STRING ('as' IDENT)? ';'
              | 'import' 'sigma' STRING ';' ;

headerDecl    : 'header' IDENT (':' qualIdent)? '{'
                  ('use' ':' '{' fieldList '}' ';')?
                  fieldDecl*
                '}' ;
fieldDecl     : ('@pii')? IDENT ':' type ';' ;
type          : primType | recordType | listType ;
primType      : 'timestamp' | 'ipv4' | 'ipv6' | 'counter'
              | 'string' '<' INT '>'
              | 'enum' '{' enumValues '}'
              | 'bool' | 'int' | 'float' ;
recordType    : 'record' '{' fieldDecl* '}' ;
listType      : 'list' '<' type '>' ;

registerDecl  : 'register' IDENT '{'
                  'key' ':' type ';'
                  'value' ':' type ';'
                  'window' ':' duration ';'
                  ('max_entries' ':' INT ';')?
                  ('eviction' ':' ('lru' | 'fifo') ';')?
                '}' ;

tableDecl     : 'table' IDENT '{'
                  'key' '=' '{' matchSpec (',' matchSpec)* '}' ';'
                  'actions' '=' '{' actionList '}' ';'
                  ('priority' '=' INT ';')?
                  ('idle_timeout' '=' duration ';')?
                  ('hard_timeout' '=' duration ';')?
                  ('table_miss' '=' tableMissAction ';')?
                '}' ;
matchSpec     : fieldPath ':' matchKind ;
matchKind     : 'exact' | 'ternary' | 'lpm' | 'regex' ;
tableMissAction : 'drop' | 'forward' '(' IDENT ')' | 'escalate' ;

actionDecl    : 'action' IDENT '(' paramList? ')' '{' stmt* '}' ;
stmt          : 'emit' 'alert' '{' alertFields '}' ';'
              | 'mirror' 'to' 'sink' STRING ';'
              | 'drop' ';'
              | 'set' fieldPath '=' expr ';'
              | 'hash' '(' fieldPath (',' STRING)? ')' ';'
              | 'redact' '(' fieldPath ')' ';'
              | 'truncate' '(' fieldPath ',' INT ')' ';'
              | 'geo_drop' '(' fieldPath ')' ';'
              | 'register_update' '(' IDENT ',' expr ')' ';'
              | 'extern' '.' IDENT '(' argList? ')' ';' ;

pipelineDecl  : 'pipeline' IDENT '(' 'input' IDENT 'as' IDENT ')' '{' pStmt* '}' ;
pStmt         : 'apply' '(' IDENT ')' ';'
              | sequenceStmt
              | 'if' '(' cond ')' '{' pStmt* '}' ('else' '{' pStmt* '}')? ;
sequenceStmt  : 'sequence' '(' pattern 'within' duration 'by' expr
                  '=>' IDENT '(' argList? ')'
                ')' ';' ;
pattern       : '[' expr ']' ('then' '[' expr ']')* ;

duration      : INT ('ms' | 's' | 'm' | 'h' | 'd') ;

IDENT         : [a-zA-Z_][a-zA-Z0-9_]* ;
STRING        : '"' (~["\r\n] | '\\"')* '"' ;
INT           : [0-9]+ ;
WS            : [ \t\r\n]+ -> skip ;
COMMENT       : '//' ~[\r\n]* -> skip ;
```

ANTLR4 génère :
- `NP4LogsDslLexer.java` : tokenizer
- `NP4LogsDslParser.java` : parseur LL(*)
- `NP4LogsDslBaseVisitor.java` : visiteur que nous étendons pour construire l'AST

### 4.4 Notes sur les choix de grammaire

- **Sections explicites avec `:`** : alignement avec YARA-L 2.0.
- **Annotations `@pii`** : marquage des champs sensibles à la déclaration. Permet la vérification statique automatique via taint analysis.
- **`@target(runtime)` sur les externs** : indique qu'un extern n'est utilisable que dans le runtime, pas en compilation SIEM.


---

## 5. Pipeline de compilation et IR

### 5.1 Pipeline de compilation général

```
Source DSL (.lp)
    │
    ▼
[ANTLR4 Lexer] ──► tokens
    │
    ▼
[ANTLR4 Parser] ─► ParseTree
    │
    ▼
[AST Builder]  ──► AST (visiteur ANTLR)
    │
    ▼
[Resolver]     ──► AST avec références résolues
    │              (imports OCSF/ECS, fonctions externes)
    ▼
[Type checker] ──► AST typé
    │
    ▼
[Static analyzer]
    ├─ Détection de shadowing (BDD-based)
    ├─ Détection de conflits de priorité
    ├─ Vérification de terminaison
    ├─ Taint analysis sur champs PII
    ├─ Vérification de portabilité (si targets multiples)
    │
    ▼
[IR builder]  ──► IR (record NP4LogsProgram immuable)
    │
    ▼
[Optimizer]   ──► IR optimisée
    │   • Réordonnancement de tables (matches sélectifs en premier)
    │   • Fusion de matches équivalents
    │   • Élimination de code mort
    │
    ▼
[Backend dispatcher]
    ├─► Backend Bytecode JVM  → .class généré (ByteBuddy)
    ├─► Backend Sentinel      → KQL + DCR + ARM template
    └─► Backend SecOps        → YARA-L 2.0 source
```

### 5.2 Modules Maven du compilateur

```
np4logs-compiler-frontend/
├── src/main/antlr4/io/np4logs/dsl/   # NP4LogsDsl.g4
├── src/main/java/
│   └── io/np4logs/compiler/frontend/
│       ├── AstBuilder.java           # extends NP4LogsDslBaseVisitor
│       ├── Resolver.java             # résolution imports
│       ├── TypeChecker.java          # inférence et check
│       └── analyzer/
│           ├── ShadowAnalyzer.java
│           ├── PriorityAnalyzer.java
│           ├── TerminationAnalyzer.java
│           ├── PiiTaintAnalyzer.java
│           └── ParityAnalyzer.java

np4logs-compiler-ir/
├── src/main/java/
│   └── io/np4logs/compiler/ir/
│       ├── NP4LogsProgram.java       # record IR root
│       ├── IrBuilder.java
│       ├── IrSerializer.java         # CBOR via Jackson
│       └── optimizer/
│           ├── TableReordering.java
│           ├── MatchFusion.java
│           └── DeadCodeElimination.java

np4logs-compiler-bytecode/
├── src/main/java/
│   └── io/np4logs/compiler/bytecode/
│       ├── BytecodeGenerator.java    # ByteBuddy main
│       ├── ActionGenerator.java
│       ├── SequenceGenerator.java
│       └── RegisterAccessGenerator.java
```

### 5.3 Performance attendue du compilateur

| Taille de règle | Latence cible (JVM warm) |
|---|---|
| Petite (< 50 lignes, 1 table) | < 200 ms |
| Moyenne (50-200 lignes, 2-5 tables) | < 800 ms |
| Grande (> 200 lignes, > 5 tables, sequences complexes) | < 3 s |

Le compilateur est **réentrant et thread-safe** : plusieurs compilations parallèles sans dépendance partagée. ANTLR4, Hibernate Validator et Jackson sont thread-safe par design.

### 5.4 Cache de compilation

Pour accélérer les recompilations :

- Clé du cache : SHA-256(source DSL + version compilateur + version bibliothèques de headers).
- Stockage SaaS : Redis via Quarkus Redis Client.
- Stockage self-hosted : Caffeine in-memory + persistence facultative sur disque.
- TTL : 7 jours par défaut.
- Hit rate cible : > 80 % en CI (les recompilations dominent les premières compilations).

### 5.5 Annotation processor pour les headers

Les bibliothèques de headers (OCSF, ECS, OTel) sont générées par un **annotation processor** Java au build time, ce qui :
- Évite la réflexion runtime (compatible image native GraalVM).
- Permet le check de cohérence avec les schémas officiels au build (un test échoue si le schéma OCSF a changé sans régénération).
- Génère du code optimal (pas d'overhead de réflexion).

```java
@HeaderGenerator(
    standard = "ocsf",
    version = "1.3",
    eventClass = "authentication",
    sourceUrl = "https://schema.ocsf.io/1.3.0/classes/authentication"
)
public class OcsfAuthenticationGenerator { /* triggered at build time */ }
```

---

## 6. Backends de compilation

### 6.1 Backend Bytecode JVM (ByteBuddy)

Le runtime exécute du **bytecode JVM généré dynamiquement** par ByteBuddy à partir de l'IR. Ce bytecode est ensuite chargé par un ClassLoader dédié et exécuté nativement par HotSpot (donc JIT-compilé après warmup, au niveau de performance d'un code Java écrit à la main).

**Architecture générale** :

```java
public class BytecodeGenerator {

    private final ByteBuddy byteBuddy;

    public CompiledRule generate(NP4LogsProgram program) {
        // Pour chaque pipeline DSL, générer une classe qui implémente:
        //
        //   public interface CompiledRule {
        //       AlertResult evaluate(LogContext ctx);
        //   }
        //
        // La classe générée contient:
        // - Champs: références aux registers, sinks, externs
        // - Méthode evaluate(): le pipeline compilé en bytecode

        DynamicType.Builder<CompiledRule> builder = byteBuddy
            .subclass(CompiledRule.class)
            .name("io.np4logs.generated.Rule_" + program.meta().idSafe());

        // Génération de la méthode evaluate() via Implementation custom
        builder = builder.method(named("evaluate"))
                         .intercept(new PipelineEvaluationImpl(program));

        // Injection des dépendances (registers, etc.) via constructeur
        builder = builder.defineConstructor(Visibility.PUBLIC)
                         .withParameters(Map.class, Map.class, Map.class)
                         .intercept(MethodCall.invoke(...));

        Class<? extends CompiledRule> generatedClass = builder
            .make()
            .load(getClass().getClassLoader(), ClassLoadingStrategy.Default.WRAPPER)
            .getLoaded();

        return new CompiledRule(generatedClass, program.meta());
    }
}
```

**Pour chaque construction du DSL**, le générateur émet du bytecode équivalent au code Java suivant (sans le réécrire à la main bien sûr) :

| Construction DSL | Code Java généré (équivalent) |
|---|---|
| `apply(classify_auth)` | `if (matches(log, "activity_id", AUTH_FAILURE)) action_track_failure(log, ctx);` |
| `register_update(login_state, ...)` | `loginStateRegister.update(log.srcIp(), entry -> ...);` |
| `sequence(... within 60s by srcIp)` | Appel à un `SequenceMatcher.append(seqId, key, event)` qui maintient l'état |
| `hash(field, salt)` | `log = log.withField(field, BLAKE3.hash(log.field(field), salt));` |
| `emit alert {...}` | `ctx.emitAlert(new Alert(...));` |

**Optimisations exploitées** :
- **Inlining du JIT** : les actions courtes (set, hash) sont inlinées agressivement par C2.
- **Escape analysis** : les `Alert` temporaires peuvent être stack-allocated.
- **Dead code elimination** : si une règle n'utilise pas un champ, son accesseur n'est jamais appelé.
- **Branch prediction** : les `if` selon priorité sont structurés pour favoriser le chemin commun.

**Performance attendue** : après warmup JIT, équivalent à 80-90 % d'un code Rust optimisé sur le même profil.

### 6.2 Stockage et lifecycle des classes générées

```java
@ApplicationScoped
public class CompiledRuleRegistry {

    private final Map<UUID, CompiledRule> rules = new ConcurrentHashMap<>();
    private final URLClassLoader rulesClassLoader;

    public void deploy(NP4LogsProgram program) {
        CompiledRule compiled = bytecodeGenerator.generate(program);
        UUID ruleId = program.meta().id();
        CompiledRule old = rules.put(ruleId, compiled);
        if (old != null) {
            // L'ancienne classe sera GC'd quand plus aucun thread ne l'exécute
            old.markForUnloading();
        }
    }

    public void retract(UUID ruleId) {
        CompiledRule removed = rules.remove(ruleId);
        if (removed != null) {
            removed.markForUnloading();
        }
    }
}
```

**Garbage collection des classes** : chaque règle est chargée par un ClassLoader dédié (Wrapper Strategy ByteBuddy). Quand la règle est retirée et qu'aucun thread ne l'exécute plus, le ClassLoader devient éligible au GC, et avec lui les classes générées. C'est le mécanisme standard de class unloading de la JVM.

### 6.3 Backend Sentinel (KQL + DCR + ARM)

Le backend Sentinel produit trois artefacts :

1. **KQL Query** pour la règle de détection (NRT ou Scheduled selon la fenêtre).
2. **Data Collection Rule (DCR)** pour les transformations à l'ingestion.
3. **ARM Template** pour le déploiement complet (rule + DCR + linked services).

**Implémentation** : utilisation de **Apache FreeMarker** ou **Qute** (template engine de Quarkus) pour la génération.

```java
@ApplicationScoped
public class SentinelBackend implements CompilerBackend {

    @Inject
    Template kqlNrtTemplate;  // Qute template

    @Inject
    Template dcrTemplate;

    @Inject
    Template armTemplate;

    @Override
    public CompilationResult compile(NP4LogsProgram program) {
        SentinelArtifacts artifacts = new SentinelArtifacts();

        // KQL pour la règle de détection
        artifacts.kqlQuery = kqlNrtTemplate
            .data("program", program)
            .data("tables", program.tables())
            .data("sequences", program.sequences())
            .render();

        // DCR pour les transformations à l'ingestion
        if (hasIngestionTransformations(program)) {
            artifacts.dcrJson = dcrTemplate.data("program", program).render();
        }

        // ARM Template englobant tout
        artifacts.armTemplate = armTemplate
            .data("kql", artifacts.kqlQuery)
            .data("dcr", artifacts.dcrJson)
            .data("meta", program.meta())
            .render();

        return CompilationResult.success("sentinel", artifacts);
    }
}
```

**Exemple de KQL généré** (règle brute-force) :

```kql
// Compiled from: auth-001-bruteforce v1.2.0
// NP4Logs-IR-hash: a7c3...
SecurityEvent
| where EventID in (4625, 4624)
| extend src_ip = tostring(IpAddress)
| where isnotempty(src_ip)
| summarize
    failures = countif(EventID == 4625),
    successes = countif(EventID == 4624),
    fail_times = make_list_if(TimeGenerated, EventID == 4625),
    success_times = make_list_if(TimeGenerated, EventID == 4624),
    earliest = min(TimeGenerated),
    latest = max(TimeGenerated)
    by src_ip, bin(TimeGenerated, 1m)
| where failures >= 3 and successes >= 1
| extend success_after_failures =
    array_length(success_times) > 0
    and tostring(success_times[0]) > tostring(fail_times[2])
    and (todatetime(success_times[0]) - todatetime(fail_times[0])) < 60s
| where success_after_failures
| extend
    _trail = pack(
        "rule_id", "auth-001-bruteforce",
        "rule_version", "1.2.0",
        "matched_at", now()
    )
| project src_ip, failures, successes, earliest, latest, _trail
```

### 6.4 Backend SecOps (YARA-L 2.0)

Le backend SecOps produit du YARA-L 2.0 idiomatique via Qute également.

**Exemple de YARA-L généré** (même règle brute-force) :

```yara
// Compiled from: auth-001-bruteforce v1.2.0
// NP4Logs-IR-hash: a7c3...

rule auth_001_bruteforce {
  meta:
    author = "soc-team@example.com"
    description = "Brute-force réussi : 3 échecs puis succès même IP en 60s"
    severity = "High"
    mitre_attack_tactic = "Credential Access"
    mitre_attack_technique = "Brute Force"
    mitre_attack_url = "https://attack.mitre.org/techniques/T1110/"
    rule_id = "auth-001-bruteforce"
    rule_version = "1.2.0"

  events:
    $f1.metadata.event_type = "USER_LOGIN"
    $f1.security_result.action = "BLOCK"
    $f1.principal.ip = $ip

    $f2.metadata.event_type = "USER_LOGIN"
    $f2.security_result.action = "BLOCK"
    $f2.principal.ip = $ip

    $f3.metadata.event_type = "USER_LOGIN"
    $f3.security_result.action = "BLOCK"
    $f3.principal.ip = $ip

    $s.metadata.event_type = "USER_LOGIN"
    $s.security_result.action = "ALLOW"
    $s.principal.ip = $ip

  match:
    $ip over 1m

  condition:
    $f1.metadata.event_timestamp.seconds <
    $f2.metadata.event_timestamp.seconds <
    $f3.metadata.event_timestamp.seconds <
    $s.metadata.event_timestamp.seconds
    and $f1 and $f2 and $f3 and $s

  outcome:
    $risk_score = 90
    $rule_id = "auth-001-bruteforce"
    $rule_version = "1.2.0"
}
```

### 6.5 Stratégie d'écriture des backends

Chaque backend est implémenté comme un **CDI bean** exposant l'interface `CompilerBackend`, ce qui permet :
- Discovery automatique par Quarkus.
- Tests isolés par backend.
- Plug-in ajout futur (Splunk SPL, Elastic ES|QL) sans toucher au cœur.
- Configuration par profil (`np4logs.backends.sentinel.enabled=true`).

Patterns clés :
- Génération de **commentaires de provenance** (`// Compiled from: ...`).
- Inclusion de **métadonnées de version** pour drift detection.
- **Tests golden files** : chaque règle de référence est comparée à un fichier attendu (via JUnit 5 + AssertJ).


---

## 7. Vérification d'équivalence cross-cibles

### 7.1 Définition formelle de l'équivalence

Pour une règle DSL $R$ compilée vers les cibles $\{T_1, T_2, ..., T_n\}$ et un dataset de logs $L$, l'équivalence est définie par :

$$
\forall T_i, T_j : \mathrm{Alerts}(R_{T_i}, L) \equiv_{\epsilon} \mathrm{Alerts}(R_{T_j}, L)
$$

où $\equiv_{\epsilon}$ est la relation d'équivalence à tolérance $\epsilon$ sur :
- **Precision** : 1.0 (aucun faux positif différentiel autorisé en mode strict)
- **Recall** : 1.0 (aucun faux négatif différentiel)
- **Delta-timing** : ≤ $\epsilon_{time}$

### 7.2 Architecture du test runner

```
┌─────────────────────────────────────────────────────────┐
│       Equivalence Test Runner (Quarkus JVM)             │
└─────────────────────────────────────────────────────────┘
              │
              ▼
   ┌───────────────────┐
   │  Dataset Loader   │ ◄── Datasets HDFS, BGL, etc.
   │  (Testcontainers) │     + dataset tenant (anonymisé)
   └─────────┬─────────┘
             │
   ┌─────────┼──────────────┬───────────────┐
   ▼         ▼              ▼               ▼
┌──────┐  ┌──────────┐  ┌──────────┐  ┌──────────┐
│Runtime│  │ Sentinel │  │  SecOps  │  │  Other   │
│sandbox│  │  sandbox │  │  sandbox │  │ sandboxes│
│(Java) │  │  (Azure) │  │  (GCP)   │  │          │
└──┬────┘  └──┬───────┘  └──┬───────┘  └──┬───────┘
   │          │             │             │
   └──────────┴─────────────┴─────────────┘
                    │
                    ▼
            ┌──────────────────┐
            │ Alert Collector  │ ── Quarkus, Mutiny streams
            └────────┬─────────┘
                     │
                     ▼
            ┌──────────────────┐
            │ Equivalence      │
            │ Checker          │
            │ • precision      │
            │ • recall         │
            │ • delta-timing   │
            └────────┬─────────┘
                     │
                     ▼
            ┌──────────────────┐
            │ Equivalence      │
            │ Report (HTML+JSON)│
            └──────────────────┘
```

### 7.3 Sandboxes par cible

| Cible | Sandbox |
|---|---|
| Runtime NP4Logs | Container Docker avec Quarkus natif, exécution locale du bytecode |
| Sentinel | Workspace Sentinel sandbox dédié au CI ; déploiement éphémère via API ARM (Azure SDK Java), suppression après test |
| SecOps | Tenant SecOps sandbox dédié ; déploiement via Detection Engine API (Google Cloud Java Client) |

**Coût** : la sandbox Sentinel/SecOps a un coût réel. Le test d'équivalence est exécuté :
- Sur chaque PR (dataset réduit, ~100k logs, ~10 € par run)
- Nightly sur dataset complet (~10M logs, ~100 € par run)
- À la promotion en prod (dataset complet)

### 7.4 Datasets de référence

Le projet maintient une collection de datasets de référence :

| Dataset | Taille | Source | Cas d'usage |
|---|---|---|---|
| **HDFS** | 11M lignes | LogHub (academic) | Anomaly detection sur logs distribués |
| **BGL** | 4.7M lignes | LogHub | Logs supercomputer |
| **Thunderbird** | 211M lignes | LogHub | Logs cluster HPC |
| **OpenStack** | 207k lignes | LogHub | Logs cloud |
| **synth-auth-bruteforce** | 1M lignes | Généré (Java) | Brute-force |
| **synth-exfil-token** | 500k lignes | Généré | Exfil tokens |
| **synth-rgpd-pii** | 100k lignes | Généré | Politiques RGPD |

### 7.5 Implémentation du test runner

```java
@QuarkusTest
@ParityTest
class EquivalenceTestRunner {

    @Inject Compiler compiler;
    @Inject SentinelSandbox sentinelSandbox;
    @Inject SecOpsSandbox secopsSandbox;
    @Inject RuntimeSandbox runtimeSandbox;
    @Inject EquivalenceChecker checker;

    @ParameterizedTest
    @MethodSource("ruleAndDatasetCombinations")
    void verifyEquivalence(String rulePath, String datasetPath) throws Exception {
        var program = compiler.compile(loadRule(rulePath));
        var dataset = loadDataset(datasetPath);

        // Compiler vers les 3 cibles en parallèle
        var sentinelArtifacts = compiler.compileFor(program, "sentinel");
        var secopsArtifacts = compiler.compileFor(program, "secops");
        var bytecodeArtifacts = compiler.compileFor(program, "runtime");

        // Déployer dans les sandboxes
        var sentinelDep = sentinelSandbox.deploy(sentinelArtifacts);
        var secopsDep = secopsSandbox.deploy(secopsArtifacts);
        var runtimeDep = runtimeSandbox.deploy(bytecodeArtifacts);

        // Rejouer le dataset sur les 3 cibles
        var alerts = Multi.createBy().merging().streams(
            sentinelSandbox.replayAndCollect(sentinelDep, dataset),
            secopsSandbox.replayAndCollect(secopsDep, dataset),
            runtimeSandbox.replayAndCollect(runtimeDep, dataset)
        ).collect().asMultiMap(Alert::source);

        var report = checker.compare(alerts.await().atMost(Duration.ofMinutes(30)));

        assertThat(report.precision()).isEqualTo(1.0);
        assertThat(report.recall()).isEqualTo(1.0);
        assertThat(report.deltaTimingMs()).isLessThan(toleranceFor(rulePath));
    }
}
```

### 7.6 Gestion des divergences acceptables

Certaines divergences sont **inhérentes** aux différences entre cibles :

- **Timing** : Sentinel NRT a 1-2 min de latence ; SecOps multi-event ~1 min ; runtime ~ms. La métrique `delta-timing` capture cette différence et la considère acceptable si elle est constante.
- **Granularité de match** : certaines cibles regroupent plusieurs matches en un seul. Normalisation avant comparaison.

Quand des divergences inacceptables sont détectées, un **rapport détaillé** est produit (HTML via Qute) avec :
- Liste des logs où une cible a alerté et l'autre non.
- Diagnostic automatique.
- Suggestions de correction.

---

## 8. Runtime distribué (mode avancé)

### 8.1 Architecture interne d'un nœud runtime

```
┌──────────────────────────────────────────────────────────────┐
│              Node Runtime (Quarkus natif via Mandrel)        │
└──────────────────────────────────────────────────────────────┘
   ▲
   │ OTLP/Syslog/Fluent/JSON/Kafka
   ▼
┌──────────────┐
│ Encapsulator │  ◄── Vert.x event loops (1 par CPU core)
│  (Vert.x)    │      Object pool de records (no-GC pressure)
└──────┬───────┘      Détection format auto
       │ AuthLog (record)
       ▼
┌──────────────┐
│   Parser     │  ◄── Application du header DSL
│   DSL        │      Validation des types
└──────┬───────┘
       │
       ▼
┌──────────────────────────────────────┐
│        MAT Pipeline                  │
│ ┌─────────────────────────────────┐  │
│ │ CompiledRule (bytecode JVM)     │  │
│ │   .evaluate(LogContext ctx)     │  │
│ │   ↓                             │  │
│ │   if/else, register access,     │  │
│ │   sequence matchers, actions    │  │
│ └─────────────────────────────────┘  │
│      ↕                ↕              │
│  Caffeine register stores (sharded)  │
│      ↕                               │
│  Sequence State Machines             │
└──────┬───────────────────────────────┘
       │
       ▼
┌──────────────┐
│   Deparser   │  ◄── Trail INT-log
│              │      Sérialisation Jackson CBOR
└──────┬───────┘
       │
       ▼
┌──────────────────────────────────┐
│     Sink Multiplexer             │
│  (Workers Virtual Threads)       │
│  ┌─────┐ ┌─────┐ ┌─────┐ ┌──────┐│
│  │Sent.│ │SecOp│ │Kafka│ │Webhk.││
│  └─────┘ └─────┘ └─────┘ └──────┘│
└──────────────────────────────────┘
```

### 8.2 Modèle d'exécution

- **Vert.x event loops** sur le data plane CPU-bound (1 event loop par CPU core).
- **Virtual threads** sur les sinks I/O-bound (HTTP vers Sentinel/SecOps, gRPC, Kafka).
- **Sharding par tenant + clé** : un log est routé vers un event loop selon `hash(tenantId, registerKey)`. Garantit que les logs partageant une clé sont traités en série, et que les tenants sont isolés.
- **Object pool** : pour les records de log, pool basé sur Vert.x `RecyclableBuffer` ou implémentation maison avec `MpscArrayQueue` (JCTools). Évite les allocations répétées.

### 8.3 Cheminement type d'un log (chronologie)

```
T0      Log JSON arrive via OTLP/HTTP sur port 4318
T0+300µs   Encapsulator parse et alloue depuis le pool (Jackson Streaming)
           - Détection auto du schéma
           - logId généré, ingestedAt noté
T0+600µs   Parser DSL applique le header AuthLog (record)
T0+1ms     Routing vers event loop selon hash(tenantId, srcIp)
T0+1.5ms   MAT Pipeline : CompiledRule.evaluate(ctx) (bytecode JVM, JIT-compilé)
           - Match exact sur activity_id
           - Update register login_state[srcIp] (Caffeine)
           - Évaluation sequence(...) sur fenêtre 60s
T0+2.5ms   Si pattern matché : action raise_brute_force()
           - emit alert vers webhook signé
           - mirror vers sink incident_realtime
T0+4ms     Deparser construit le _trail final (Jackson CBOR)
T0+6ms     Sink multiplexer envoie vers Sentinel + SecOps (Virtual threads)
T0+250ms   Logs visibles dans Sentinel (Log Ingestion API)
T0+200ms   Logs visibles dans SecOps (UDM ingest)
```

### 8.4 Garanties et tradeoffs

| Garantie | Mécanisme | Tradeoff |
|---|---|---|
| **Ordre par clé** | Sharding par hash de la clé sur event loop | Pas d'ordre global entre clés différentes |
| **At-least-once** | Acks aux sources, retry sur échec sink | Possibilité de duplications en cas de crash |
| **Exactly-once** (Kafka) | Idempotency keys + Kafka transactions | Latence supplémentaire ~5ms |
| **Backpressure** | File bornée (JCTools) + 429 / pause Kafka | Drop possible si saturation, alertable |
| **Isolation tenant** | Workers par tenantId + cgroups en K8s | Léger overhead de routage |

### 8.5 Sharding consistent et rebalancing

Quand un nœud est ajouté ou retiré du cluster runtime, le rebalancing des registers est piloté par le control plane :

1. Le CP annonce le nouveau set de nœuds via gRPC (Quarkus gRPC streaming).
2. Phase de **double-write** : pendant 30s, les nouveaux logs sont écrits dans l'ancien et le nouveau shard.
3. Migration asynchrone des entrées Caffeine via `cache.asMap().forEach(...)`.
4. Phase de **single-write** sur le nouveau shard, lecture sur les deux pendant encore 30s.
5. Cleanup de l'ancien shard.

### 8.6 Persistance optionnelle (warm restart)

Par défaut, l'état des registers est in-memory (Caffeine). En option, persistance sur disque pour permettre les redémarrages à chaud :

- **Implémentation** : RocksDB via `rocksdbjni` (compatible image native avec configuration spécifique), ou alternativement MapDB (pure Java).
- **Snapshot** async toutes les 10s.
- **WAL** pour les updates entre snapshots.
- Récupération en moins de 30s pour un register de 1M entrées.

Tradeoff : 10-15% de perte de débit. Activable par config tenant (off par défaut, on pour Enterprise+).


---

## 9. Control plane et distribution des règles

### 9.1 Modèle de cohérence

Le control plane utilise **Atomix 3.x** (consensus Raft natif Java) pour la cohérence inter-instances. Trois nœuds CP en production, élection automatique du leader, log replicated.

**Alternative envisagée (ADR-002)** : externaliser le consensus à etcd via le client `jetcd`. Plus simple opérationnellement mais ajoute un composant supplémentaire à exploiter.

### 9.2 Workflow de déploiement d'une règle

```
1. Detection Engineer fait un push Git d'une règle modifiée
2. Webhook GitHub → CP ingest service (Quarkus REST)
3. CP : pull du commit (JGit), vérification signature GPG (BouncyCastle)
4. CP : compilation DSL → IR + bytecode + KQL/DCR + YARA-L
5. CP : test d'équivalence sur dataset CI
6. Si pass : promotion ready, sinon : PR comment + fail
7. Operator promote vers staging via console
8. CP :
   a. Déploie KQL/DCR vers Sentinel sandbox staging (Azure SDK Java)
   b. Déploie YARA-L vers SecOps sandbox staging (Google Cloud Java Client)
   c. Pousse bytecode vers nodes runtime staging via gRPC streaming
9. Wait 24h en staging, monitoring drift
10. Promote vers prod (workflow d'approbation)
11. CP : déploiement prod sur les 3 cibles simultanément
12. Drift detection continu en background (job Quarkus Scheduler)
```

### 9.3 Sémantique des timeouts (héritée OpenFlow)

Pour les règles déployées au runtime :

| Timeout | Sémantique | Implémentation |
|---|---|---|
| `idle_timeout = T` | Règle retirée si non matchée pendant T | HashedWheelTimer (Netty), résolution 100 ms |
| `hard_timeout = T` | Règle retirée exactement T après injection | Quarkus Scheduler, résolution 1 s suffisante |

Pour les règles déployées vers SIEM :
- `idle_timeout` : simulé par job Quarkus Scheduler qui désactive la règle si non triggered.
- `hard_timeout` : désactivation programmée via API (Logic App Sentinel, scheduled task SecOps).

### 9.4 Gestion du table-miss

Trois actions disponibles, héritées d'OpenFlow :

- `drop` : log silencieusement écarté (compteur Micrometer incrémenté).
- `forward(default_sink)` : log envoyé tel quel.
- `escalate` : log encapsulé et remonté au control plane (`packet_in` OpenFlow style). Le CP peut alors décider d'injecter une nouvelle règle dynamique.

`escalate` est rate-limité strictement (par défaut 100/s par tenant). Le compilateur émet un warning si une règle utilise `escalate` sans rate limit explicite.

### 9.5 Drift detection

Le CP surveille en continu la conformité des règles déployées dans les SIEM. Implémentation : job Quarkus Scheduler toutes les 10 minutes qui :

1. Récupère via API Sentinel/SecOps l'état des règles déployées.
2. Compare avec l'état attendu en base.
3. Si drift : alerte console + audit log + opportunité de re-déploiement automatique.

### 9.6 API du control plane

Le CP expose une API gRPC interne et une API REST publique.

**gRPC interne (pour data plane)** — défini dans `controlplane.proto` :

```protobuf
service ControlPlane {
  rpc StreamRules(StreamRulesRequest) returns (stream RuleUpdate);
  rpc AckRule(AckRuleRequest) returns (AckRuleResponse);
  rpc ReportMetrics(stream MetricBatch) returns (Empty);
  rpc EscalateLog(LogPacket) returns (EscalateResponse);
}

message RuleUpdate {
  oneof update_type {
    RuleAdd add = 1;
    RuleRemove remove = 2;
    RuleUpdate_ update = 3;
  }
  string tenant_id = 4;
  string version = 5;
}
```

Implémentation Quarkus :

```java
@GrpcService
public class ControlPlaneServiceImpl implements ControlPlaneService {

    @Inject RuleDistributor distributor;

    @Override
    public Multi<RuleUpdate> streamRules(StreamRulesRequest request) {
        UUID nodeId = UUID.fromString(request.getNodeId());
        return distributor.subscribeForUpdates(nodeId)
            .onCancellation().invoke(() -> distributor.unsubscribe(nodeId));
    }

    @Override
    @RunOnVirtualThread
    public Uni<AckRuleResponse> ackRule(AckRuleRequest request) {
        return distributor.acknowledge(request).map(this::toResponse);
    }
}
```

**API REST publique** (extrait OpenAPI 3.1) :

```yaml
paths:
  /v1/tenants/{tenantId}/rules:
    get: { ... }
    post: { ... }
  /v1/tenants/{tenantId}/rules/{ruleKey}:
    get: { ... }
    put: { ... }
    delete: { ... }
  /v1/tenants/{tenantId}/rules/{ruleKey}/versions:
    get: { ... }
  /v1/tenants/{tenantId}/rules/{ruleKey}/deploy:
    post: { ... }
  /v1/tenants/{tenantId}/rules/{ruleKey}/equivalence:
    get: { ... }
  /v1/tenants/{tenantId}/audit/export:
    post: { ... }
```

Implémentation via RESTEasy Reactive + SmallRye OpenAPI (génération doc automatique).

```java
@Path("/v1/tenants/{tenantId}/rules")
@Authenticated
public class RuleResource {

    @Inject SecurityIdentity identity;
    @Inject RuleService ruleService;

    @GET
    @RolesAllowed({"tenant.detection.author", "tenant.detection.lead"})
    @RunOnVirtualThread
    public Uni<List<RuleSummary>> list(@PathParam("tenantId") UUID tenantId) {
        ensureTenantAccess(tenantId);
        return ruleService.listForTenant(tenantId);
    }

    @POST
    @RolesAllowed({"tenant.detection.lead"})
    public Uni<RuleSummary> create(@PathParam("tenantId") UUID tenantId,
                                    @Valid CreateRuleRequest request) {
        ensureTenantAccess(tenantId);
        return ruleService.create(tenantId, request, identity.getPrincipal());
    }
}
```

GraphQL en parallèle pour les UI (introspection, queries imbriquées) via SmallRye GraphQL.

---

## 10. Trail INT-log et audit

### 10.1 Modèle du trail

Inspiré de l'In-band Network Telemetry. Le trail INT-log est l'équivalent pour les logs.

```java
public record Trail(
    UUID logId,
    List<TrailStep> steps,
    Optional<byte[]> signature,    // Ed25519 signature
    byte schemaVersion
) {}

public record TrailStep(
    Instant timestamp,
    String nodeId,
    UUID ruleId,
    SemVer ruleVersion,
    String actionId,
    List<FieldOp> transformations,
    Optional<byte[]> registerStateHash
) {}
```

### 10.2 Sérialisation

- **In-flight** : représentation Java native (records), pas de sérialisation.
- **Vers sink** : CBOR via Jackson CBOR (RFC 8949) pour compacité.
- **Pour audit long terme** : JSON pour lisibilité humaine + signature détachée Ed25519 (BouncyCastle).

### 10.3 Mode léger : trail réduit

En mode léger (compilation pure vers SIEM, pas de runtime), le trail est embarqué dans les enrichissements générés :

```kql
| extend _trail = pack(
    "rule_id", "auth-001-bruteforce",
    "rule_version", "1.2.0",
    "compiled_at", "2026-04-29T10:00:00Z",
    "ir_hash", "a7c3..."
)
```

Cela suffit pour l'audit basique, pas pour le forensic complet.

### 10.4 Stockage et indexation

- **Hot tier** (0-7 jours) : PostgreSQL via Hibernate Reactive Panache, indexé sur `tenant_id, log_id, subject_hash`.
- **Warm tier** (7-90 jours) : object store (S3 via AWS SDK v2 ou Azure Blob via Azure SDK), Parquet via Apache Parquet Java, partitionné par `tenant_id/date/`.
- **Cold tier** (> 90 jours) : Glacier / Archive, accès rare.

Index pour les requêtes RGPD :
- `subject_hash` = SHA-256(tenant_id || canonicalize(user_email)) — permet de retrouver tous les logs d'un utilisateur sans stocker l'email en clair.

### 10.5 Audit log immuable

Toutes les opérations de gestion sont consignées dans un audit log append-only avec hash chaining.

```java
@Entity
@Table(name = "audit_log")
public class AuditEntry extends PanacheEntityBase {

    @Id @GeneratedValue
    public Long seq;                    // numéro de séquence

    @Column(nullable = false)
    public Instant timestamp;

    @Column(name = "tenant_id", nullable = false)
    public UUID tenantId;

    @Embedded
    public ActorRef actor;

    @Enumerated(EnumType.STRING)
    public AuditAction action;

    @Embedded
    public AuditTarget target;

    @Column(name = "before_hash", length = 32)
    public byte[] beforeHash;           // hash de l'entry précédente

    @Column(columnDefinition = "JSONB")
    @JdbcTypeCode(SqlTypes.JSON)
    public JsonNode payload;

    @Column(name = "entry_hash", length = 32, nullable = false)
    public byte[] entryHash;            // SHA-256(seq || timestamp || ... || beforeHash)

    @PrePersist
    public void computeHash() {
        this.entryHash = AuditHasher.compute(seq, timestamp, tenantId, actor, action, target, beforeHash, payload);
    }
}
```

Garantie : si une entrée est modifiée a posteriori, le `beforeHash` de l'entrée suivante ne correspondra plus → manipulation détectable.

L'audit log est réplicable hors du tenant (opt-in Enterprise+) vers le système SIEM du client pour témoignage indépendant.

---

## 11. Multi-tenant SaaS — implémentation

### 11.1 Modèle d'isolation

Trois niveaux d'isolation :

| Niveau | Mécanisme | Tier disponible |
|---|---|---|
| **Logical** | Filtrage par tenantId, namespace partagé | Free/Standard |
| **Namespace** | Namespace Kubernetes dédié, ressources cgroup-limitées | Enterprise |
| **Cluster** | Cluster Kubernetes dédié | Enterprise+ |

### 11.2 Sharding multi-tenant des composants

| Composant | Sharding |
|---|---|
| Console + API publique | Stateless, partagé, filtre par tenantId via SecurityIdentity |
| Compilateur | Stateless, partagé |
| Catalogue PostgreSQL | Schema-per-tenant en Standard ; database-per-tenant en Enterprise+ via Hibernate Multi-Tenancy |
| Audit log | Bucket S3 par tenant en Enterprise+ |
| Data plane runtime | Pool partagé en Standard ; pool dédié en Enterprise ; cluster dédié en Enterprise+ |
| Register store | Sharded par (tenantId, keyHash) |

**Hibernate Multi-Tenancy** : Quarkus supporte nativement via `@TenantId` et `TenantResolver`. Configuration :

```java
@RequestScoped
public class CurrentTenantResolver implements TenantResolver {
    @Inject SecurityIdentity identity;

    @Override
    public String getDefaultTenantId() {
        return identity.getAttribute("tenant_id");
    }
}
```

### 11.3 Isolation cryptographique

- **Chiffrement at-rest** : clé par tenant, dérivée d'une master key (KMS).
- **Chiffrement in-flight** : mTLS entre tous les composants ; identité workload via SPIFFE/SPIRE (intégrable via `quarkus-spiffe`).
- **BYOK** (Enterprise+) : client fournit sa clé via KMS externe (AWS KMS, Azure Key Vault, GCP KMS, HashiCorp Vault). Quarkus a des intégrations natives pour ces 4 backends.

### 11.4 RBAC implémentation

**OpenFGA** retenu (alternative Casbin dans ADR-008) pour la granularité fine.

```java
@ApplicationScoped
public class FgaAuthorizer {

    @Inject FgaClient fgaClient;

    public Uni<Boolean> canDeployRule(UUID userId, UUID ruleId) {
        return fgaClient.check(CheckRequest.builder()
            .user("user:" + userId)
            .relation("deployer")
            .object("rule:" + ruleId)
            .build())
            .map(CheckResponse::allowed);
    }
}
```

Cache des checks RBAC (Caffeine, TTL 5s) pour ne pas saturer OpenFGA sur les chemins chauds.

### 11.5 Quotas et metering

Implémentés via Quarkus Scheduler + Micrometer :
- **Counters** par tenant pour : règles actives, sources, débit, taille trail.
- **Limites soft** : warning à 80%, blocking à 100%.
- **Reset** : selon le quota.

Métriques exportées toutes les heures vers Stripe/Chargebee avec idempotency keys.

### 11.6 Onboarding d'un tenant

```
1. Signup (email, organization name, plan) via Quarkus REST + Keycloak
2. Création tenantId, génération clés cryptographiques
3. Provisioning (workflow Quarkus + Flyway pour schema PostgreSQL):
   - Schema PostgreSQL (Flyway)
   - Bucket trail (S3/Azure Blob)
   - Workspace par défaut
   - User admin
4. Configuration OIDC SSO
5. Création des credentials Sentinel/SecOps (Service Principal Azure / Service Account GCP)
6. Premier deployment (template d'exemple)
7. Tutoriel guidé in-app
```


---

## 12. Sécurité technique

### 12.1 Modèle de menaces (extrait)

| Menace | Asset | Mitigation |
|---|---|---|
| Vol credentials Sentinel/SecOps | API keys, service principals | Stockage dans KMS, rotation 30j, scopes minimaux |
| Injection règle malicieuse | Catalogue, runtime | Signature obligatoire (cosign + GPG via BouncyCastle), CLA + review obligatoire, sandboxing externs |
| Exfiltration via extern | Logs sensibles | Sandboxing WASM (Chicory) ou processus séparé, allowlist destinations |
| Tampering du trail | Audit log | Hash chaining, signature Ed25519 par nœud, réplication externe optionnelle |
| Side-channel multi-tenant | Données client | Isolation cryptographique, séparation workers |
| Supply chain compromise | Binaires runtime | Reproducible builds via Maven Reproducible Builds, SBOM CycloneDX, sigstore |
| Replay attacks API | Endpoints CP | mTLS + nonces + timestamp validation |
| DoS sur control plane | Disponibilité | Rate limiting per tenant via Quarkus rate-limiter |
| Class loading attacks (bytecode dynamique) | Runtime | ClassLoader dédié par règle, pas d'accès au classpath système |

### 12.2 Authentification et autorisation

- **OIDC** : provider obligatoire (Keycloak, Auth0, Okta, Azure AD). Quarkus a une extension OIDC native.
- **MFA** : enforced pour rôles `tenant.admin` et `tenant.platform`. WebAuthn/FIDO2 supporté via Keycloak.
- **Service accounts** : OIDC workload identity (GitHub, GitLab) ou clés API rotationables.
- **mTLS interne** : SPIFFE IDs pour identifier les workloads ; cert-manager pour la rotation auto.

```java
@ConfigProperty(name = "quarkus.oidc.auth-server-url")
String oidcAuthServer;

@Inject SecurityIdentity identity;

@RolesAllowed("tenant.admin")
public Uni<Response> sensitiveOperation() {
    String userId = identity.getPrincipal().getName();
    String tenantId = identity.getAttribute("tenant_id");
    // ...
}
```

### 12.3 Sandboxing des extern functions

Les `extern` du DSL appellent du code utilisateur. Pour éviter qu'un extern compromis ne casse le runtime ou ne fuite des données :

- **Niveau 1 — WASM via Chicory** : par défaut, les externs sont compilés en WebAssembly, exécutés par Chicory (interpréteur WASM pure Java), sandbox capacity-based, accès mémoire borné.
- **Niveau 2 — Process** : exécution dans un process séparé (ProcessBuilder + JNI bridge) avec seccomp + namespaces (sur Linux).
- **Niveau 3 — Container** : exécution dans un container dédié avec API gRPC (Quarkus gRPC client).

**Pourquoi Chicory** : pure Java, pas de dépendance native, supporté en image native GraalVM. Plus lent que wasmtime mais largement suffisant pour les externs (ce sont des fonctions courtes).

### 12.4 Reproducible builds et supply chain

- **Maven Reproducible Builds** : `<project.build.outputTimestamp>` figé, `<plugin reproducible-build>`.
- **SBOM** : CycloneDX généré via `cyclonedx-maven-plugin`.
- **Sigstore** : signature des binaires et images via cosign.
- **SLSA Level 3** visé : provenance attestée.
- **Vulnerability scanning** : OWASP Dependency-Check + Trivy sur images container.

### 12.5 Cryptographie

| Usage | Algorithme | Implémentation Java |
|---|---|---|
| Hash général (audit, ID) | SHA-256 | java.security.MessageDigest |
| Hash mot de passe | Argon2id | argon2-jvm (pour les rares cas où nécessaire) |
| Signature règles | Ed25519 | BouncyCastle |
| Signature audit log | Ed25519 | BouncyCastle |
| Chiffrement at-rest | AES-256-GCM | javax.crypto, JCE |
| Chiffrement in-flight | TLS 1.3 | JDK natif |
| Hash field anonymization | BLAKE3 | blake3-jni ou pure Java (lib `blake3`) |

**Note GraalVM** : BouncyCastle nécessite une configuration spécifique pour le build natif (cf. § 18). Alternative : utiliser `java.security.Security` standard quand possible.

### 12.6 Conformité technique

| Standard | Mécanismes |
|---|---|
| RGPD | Minimisation par invariants statiques ; droit à l'oubli (purge sélective trail) ; DPIA disponible |
| NIS2 | Audit log immuable ; reporting incidents ; reconstitution forensic |
| SOC 2 Type II | Contrôles documentés ; audit annuel ; access reviews trimestriels |
| ISO 27001 | ISMS aligné ; risk assessments réguliers |
| HIPAA (option) | BAA ; chiffrement renforcé ; access logs détaillés |

---

## 13. Standards externes — intégration technique

### 13.1 OpenTelemetry Logs

- **Endpoint OTLP/HTTP** : `POST /v1/logs` (port 4318) — extension `quarkus-opentelemetry`.
- **Endpoint OTLP/gRPC** : port 4317.
- Mapping OTel `LogRecord` → record Java :
  - `time_unix_nano` → `meta.ingestedAt`
  - `severity_number` / `severity_text` → field si déclaré
  - `body` → field principal selon header
  - `attributes` → fields nommés
  - `trace_id` / `span_id` → préservés dans `meta` pour corrélation cross-signal

### 13.2 OCSF v1.3+

- Bibliothèque générée via annotation processor depuis le repo `ocsf-schema`.
- Mise à jour automatisée via PR mensuelle (workflow GitHub Actions).
- Versioning : `io.np4logs.headers.ocsf.v1_3.Authentication`, `io.np4logs.headers.ocsf.v1_4.Authentication` cohabitent.
- Mapping inverse vers UDM pour SecOps.

### 13.3 ECS

- Bibliothèque `io.np4logs.headers.ecs.v8_x.*`.
- Mapping ECS → OCSF pour normalisation interne.
- Compilation vers Sentinel : ECS direct (Sentinel accepte ECS via DCR custom).
- Compilation vers SecOps : ECS → OCSF → UDM.

### 13.4 Sigma (interop)

- **Parser Sigma natif Rust ?** Non : on reste pure Java pour cohérence stack. SnakeYAML Engine 2.x pour parser le YAML, visiteur maison pour la traduction Sigma → DSL.
- Tests d'équivalence : pour chaque règle Sigma, comparer le résultat compilé directement par pySigma (via process séparé) vs NP4Logs.

### 13.5 Microsoft Sentinel (API)

- **Déploiement règles** : API ARM via Azure SDK for Java.
  ```java
  AzureResourceManager azure = AzureResourceManager.authenticate(...).withSubscription(sub);
  azure.genericResources()
       .define("/subscriptions/.../alertRules/" + ruleId)
       .withRegion(...)
       .withExistingResourceGroup(...)
       .withResourceType("Microsoft.SecurityInsights/alertRules")
       .withProperties(armTemplate)
       .create();
  ```
- **DCR creation** : `Microsoft.Insights/dataCollectionRules` via même SDK.
- **Custom logs ingestion** : POST HTTP via Quarkus REST Client Reactive.
- **Auth** : Service Principal Azure AD avec rôles `Monitoring Metrics Publisher` + `Microsoft Sentinel Contributor`.
- **Rate limits** : 50 NRT max ; 1000 scheduled ; ingestion ~100 req/s par DCR.

### 13.6 Google SecOps (API)

- **Déploiement règles** : Detection Engine API via Google Cloud Java Client.
- **UDM ingestion** : `chronicle.googleapis.com/v2/{parent}/events:import` via gRPC.
- **Auth** : Google Cloud Service Account + IAM roles `roles/chronicle.editor`.
- **Rate limits** : 1000/75/125/200 multi-event selon Standard/Enterprise/Enterprise+.

---

## 14. Importateur Sigma

### 14.1 Architecture

```
Sigma YAML  ─┐
             │
             ▼
    ┌─────────────────────┐
    │  Sigma Parser       │  ◄── SnakeYAML Engine 2.x
    │  (pure Java)        │      Validation schema Sigma
    └────────┬────────────┘
             │ Sigma AST (records)
             ▼
    ┌─────────────────────┐
    │  Sigma → DSL        │
    │  Translator         │  ◄── Visitor pattern
    └────────┬────────────┘
             │ DSL AST
             ▼
    ┌─────────────────────┐
    │  DSL pretty-printer │  ◄── Qute templates
    └────────┬────────────┘
             │
             ▼
        .lp file
```

### 14.2 Mapping Sigma → DSL (extrait)

| Sigma | DSL |
|---|---|
| `logsource: { product: windows, service: security }` | `header MyHeader : ocsf.authentication { ... }` (mapping logsource → header) |
| `detection: { selection: { EventID: 4625 } }` | `table classify { key = { activity_id: exact }; actions = { ... }; }` |
| `condition: selection` | `apply(classify);` |
| `condition: selection1 and selection2` | Composition de tables |
| `timeframe: 1h` | `window: 1h` sur le register |
| `correlation` Sigma | `sequence(... within Xs by ...)` DSL |
| `falsepositives:` | `meta.false_positives` |
| `level: high` | `meta.severity: high` |

### 14.3 Couverture cible

- **V1.0** : 80 % des règles SigmaHQ « stable » importables avec équivalence vérifiée.
- **V1.x** : 95 %.
- **Toujours** : signaler explicitement les règles non importables avec motif.

### 14.4 Synchronisation continue

Job Quarkus Scheduler (CronJob) qui pull `SigmaHQ/sigma`, génère les règles DSL équivalentes, et propose une PR sur `np4logs-community-rules` via API GitHub.

---

## 15. Tests, validation et benchmarks

### 15.1 Stratégie de tests

| Niveau | Outil | Couverture cible |
|---|---|---|
| **Unitaire** | JUnit 5 + AssertJ + Mockito | ≥ 80 % sur compilateur, parser, MAT, register store |
| **Property-based** | jqwik | Invariants : terminaison, déterminisme, non-shadowing |
| **Equivalence cross-cibles** | Test runner dédié (cf. § 7) | 100 % des règles `parity-verified` |
| **Intégration** | Quarkus Test + Testcontainers | Pipeline complet sur datasets HDFS, BGL, etc. |
| **End-to-end** | Cypress (UI) + REST Assured | Parcours utilisateurs principaux |
| **Performance** | JMH + benchmark cluster | Débit ≥ 30k logs/s natif, p95 ≤ 80 ms |
| **Chaos** | chaos-mesh sur K8s staging | Tolérance pannes nœud, partition réseau |
| **Fuzzing** | Jazzer (libFuzzer pour JVM) | Parser DSL, parser Sigma |
| **Native image** | Quarkus Native Test | Vérifier que les composants critiques se buildent en natif |

### 15.2 Datasets de référence

Cf. § 7.4. Versionnés et hébergés sur bucket public (gratuit pour OSS).

### 15.3 Vérification formelle (V2/recherche)

À la frontière entre projet et thèse :

- **V1** : implémentation exécutable, tests property-based exhaustifs.
- **V2** : modélisation Coq ou Lean d'un sous-ensemble du DSL ; preuves de propriétés clés.
- **V3** : extraction Coq → Java pour produire un compilateur certifié sur le sous-ensemble formalisé.

### 15.4 Benchmarks publiés

Dashboard public (`benchmarks.np4logs.io`) :
- Débit et latence par release sur dataset standard.
- Comparaison vs Vector, OTel Collector (sur les fonctions communes).
- Régression tracking (alerte si dégradation > 5%).
- Comparaison JVM vs natif pour les composants critiques.


---

## 16. Déploiement et opérations

### 16.1 Cibles de déploiement

| Mode | Cible | Statut V1 |
|---|---|---|
| Single binary natif (Mandrel) | Tests, dev, démo | ✅ |
| Container Docker (multi-stage build) | Pré-prod, prod simple | ✅ |
| Helm chart Kubernetes | Production scale-out, SaaS | ✅ |
| Operator Kubernetes (Quarkus Operator SDK) | SaaS managé (auto-config tenants) | ✅ V1.x |
| Sidecar eBPF/XDP (Rust ou Go, ADR-018) | Recherche perf, edge, stratégie A | V2 — cf. § 18.7 |

### 16.2 Architecture de référence SaaS

```
┌─────────────────────────────────────────────────────────────────┐
│                  Multi-region SaaS deployment                   │
├──────────────────┬──────────────────┬───────────────────────────┤
│   EU (Frankfurt) │   US (Virginia)  │   APAC (Tokyo)            │
│                  │                  │                           │
│ ┌──────────────┐ │ ┌──────────────┐ │ ┌──────────────┐          │
│ │ K8s cluster  │ │ │ K8s cluster  │ │ │ K8s cluster  │          │
│ │              │ │ │              │ │ │              │          │
│ │ Control      │ │ │ Control      │ │ │ Control      │          │
│ │ Plane (3x)   │ │ │ Plane (3x)   │ │ │ Plane (3x)   │          │
│ │ Quarkus JVM  │ │ │ Quarkus JVM  │ │ │ Quarkus JVM  │          │
│ │              │ │ │              │ │ │              │          │
│ │ Data Plane   │ │ │ Data Plane   │ │ │ Data Plane   │          │
│ │ Auto-scaled  │ │ │ Auto-scaled  │ │ │ Auto-scaled  │          │
│ │ (3-50 nodes) │ │ │ (3-50 nodes) │ │ │ (3-30 nodes) │          │
│ │ Quarkus      │ │ │ Quarkus      │ │ │ Quarkus      │          │
│ │ NATIF        │ │ │ NATIF        │ │ │ NATIF        │          │
│ │              │ │ │              │ │ │              │          │
│ │ PostgreSQL   │ │ │ PostgreSQL   │ │ │ PostgreSQL   │          │
│ │ HA (Patroni) │ │ │ HA (Patroni) │ │ │ HA (Patroni) │          │
│ └──────────────┘ │ └──────────────┘ │ └──────────────┘          │
│                  │                  │                           │
│ Object store     │ Object store     │ Object store              │
│ (S3-compat)      │ (S3-compat)      │ (S3-compat)               │
└──────────────────┴──────────────────┴───────────────────────────┘
```

### 16.3 CI/CD

- Repo GitHub public pour le code source.
- **GitHub Actions** pour CI :
  - Lint (Checkstyle, SpotBugs, OWASP DC) + tests unitaires sur chaque push
  - Tests d'intégration Quarkus + Testcontainers sur PR
  - Tests d'équivalence sur PR (sandbox SIEM dédiée)
  - Benchmarks JMH nightly
  - Build natif Mandrel sur tag de release (durée : 15-30 min)
- **Releases** : tag Git + workflow qui produit binaires JVM, binaires natifs, images container, Helm chart, SBOM.
- **Déploiement SaaS** : ArgoCD (GitOps) sur les clusters managés.

### 16.4 Topologie de référence (production tenant Standard)

- 3 control plane nodes (Atomix Raft) — VMs dédiées, 4 vCPU / 8 Go, JVM HotSpot avec ZGC.
- 3 à 20 data plane nodes — autoscale Kubernetes (HPA), 8 vCPU / 16 Go, **Quarkus natif (Mandrel)**.
- 1 cluster PostgreSQL HA (Patroni) pour le catalogue.
- 1 cluster Redis pour cache compilation.
- Object store pour le trail (S3 ou Azure Blob).
- Connexion VNet privée vers Sentinel (Private Link).

### 16.5 Tuning JVM (composants HotSpot)

Pour les composants en JVM HotSpot (control plane, console, compilateur) :

```bash
JAVA_OPTS="-Xms512m -Xmx2g \
  -XX:+UseZGC \                    # GC moderne, pauses < 1ms
  -XX:+ZGenerational \             # Génération ZGC, Java 21
  -XX:+UnlockExperimentalVMOptions \
  -XX:+EnableDynamicAgentLoading \ # pour ByteBuddy
  -Dquarkus.thread-pool.queue-size=10000 \
  --enable-preview \               # si features preview Java 21 utilisées
  -Djava.security.egd=file:/dev/./urandom"
```

### 16.6 Disaster Recovery

- **RPO** : 5 min sur le catalogue (réplication PostgreSQL synchrone).
- **RTO** : 30 min sur le control plane (démarrage rapide même en JVM grâce à Quarkus) ; 1h sur le data plane managé.
- **Backups** : snapshot PostgreSQL toutes les 6h, rétention 30 jours, restauration testée mensuellement.
- **Multi-region failover** : pour Enterprise+, réplication active-active ; pour autres tiers, restore manuel.

---

## 17. Observabilité interne

### 17.1 Métriques exposées (Micrometer + OTLP)

```
# Compilation
np4logs.compilation.total{tenant_id, target, status}      counter
np4logs.compilation.duration{tenant_id, target}           timer

# Runtime data plane
np4logs.input.total{tenant_id, source, node}              counter
np4logs.processed.total{tenant_id, rule_id, action, node} counter
np4logs.dropped.total{tenant_id, reason, node}            counter
np4logs.latency.duration{tenant_id, stage, node}          timer
np4logs.register.size{tenant_id, name, node}              gauge
np4logs.register.evictions{tenant_id, name, node}         counter
np4logs.active.rules{tenant_id, schema, node}             gauge
np4logs.table.miss{tenant_id, table, node}                counter
np4logs.sequence.active{tenant_id, seq_id, node}          gauge
np4logs.sink.send{tenant_id, sink, status}                counter
np4logs.sink.latency{tenant_id, sink}                     timer

# JVM-specific (composants HotSpot)
np4logs.jvm.memory.used                                   gauge
np4logs.jvm.gc.pause                                      timer
np4logs.jvm.threads.live                                  gauge
np4logs.jvm.threads.virtual.mounted                       gauge

# Control plane
np4logs.rule.deploy{tenant_id, target, status}            counter
np4logs.rule.deploy.duration{tenant_id, target}           timer
np4logs.drift.detected{tenant_id, target}                 counter
np4logs.raft.state{node}                                  gauge

# Trail
np4logs.trail.size.bytes{tenant_id}                       gauge
np4logs.audit.export{tenant_id, status}                   counter
```

Configuration Quarkus :
```properties
quarkus.micrometer.export.otlp.enabled=true
quarkus.micrometer.export.otlp.url=http://otel-collector:4318
quarkus.micrometer.binder.jvm=true
quarkus.micrometer.binder.system=true
```

### 17.2 Logs internes structurés

Tous les événements de gestion sont émis sous forme de logs JSON structurés via JBoss Logging + extension Quarkus `quarkus-logging-json`.

Le pipeline peut s'**ingérer lui-même** comme dogfood : « NP4Logs traite les logs de NP4Logs ».

### 17.3 Traces distribuées

- Chaque log peut être tracé via `meta.logId` (servant de span linker).
- Latence par étage mesurable bout-en-bout.
- Export OTLP via `quarkus-opentelemetry` vers Jaeger / Tempo / Grafana.

### 17.4 Dashboards prêts à l'emploi

- **Grafana dashboards** publiés open source : opérations runtime, control plane, performance compilation, équivalence cross-cibles, JVM (mémoire, GC, threads).
- **Console intégrée** : dashboards opérationnels pour les Operators de tenant.

---

## 18. Build natif GraalVM — contraintes et bonnes pratiques

C'est une section nouvelle (vs spec Rust) car le natif Java a des contraintes spécifiques qui doivent être maîtrisées dès le début pour éviter des refactorings coûteux.

### 18.1 Contraintes principales du build natif

| Contrainte | Impact | Mitigation |
|---|---|---|
| **Pas de réflexion runtime non déclarée** | Beaucoup de libs Java en font usage | Configuration `reflect-config.json` ou annotation `@RegisterForReflection` |
| **Pas de proxies dynamiques non déclarés** | Hibernate, Spring, certains usages CDI | Quarkus génère ces proxies au build time (avantage natif) |
| **Pas de `Class.forName` avec classe inconnue** | Plugins, extensions runtime | Toutes les classes plug doivent être référencées au build |
| **Resources doivent être déclarées** | Fichiers de templates, configurations | `quarkus.native.resources.includes=...` |
| **Pas de chargement dynamique de bytecode** par défaut | ByteBuddy, agents | **Spécifique attention requise** (cf. § 18.3) |
| **Time du build long** | Build natif ~15-30 min vs ~1 min JVM | Build natif uniquement sur release, pas sur chaque PR |

### 18.2 Discipline imposée à l'équipe dev

- **Tests Quarkus en mode natif obligatoires** sur les composants déployés en natif. Annotation `@QuarkusIntegrationTest` lance les tests contre le binaire natif.
- **Bibliothèques choisies pour compatibilité native first-class** : Caffeine ✓, Hibernate ✓, Quarkus REST ✓, Vert.x ✓.
- **Bibliothèques à configuration manuelle** : ByteBuddy (cf. § 18.3), BouncyCastle, Jackson (selon usage).
- **Bibliothèques exclues du natif** : pas de Spring (lourde réflexion), pas de Kotlin reflect (sauf KSP).

### 18.3 ByteBuddy en image native — le défi

**Problème** : ByteBuddy génère du bytecode à runtime, ce qui n'est **pas compatible avec le closed-world assumption** de GraalVM Native.

**Solution V1 : génération de bytecode au build time + chargement dynamique au runtime**

```
1. Au compile time (build) :
   - Le compilateur DSL génère les .class une fois pour les règles connues
   - Ces .class sont packagées dans l'image native
2. Au runtime :
   - Pour les règles existantes : chargement direct des .class déjà compilées
   - Pour les nouvelles règles déployées à chaud : limitation
```

**Alternative pragmatique V1 : composants utilisant ByteBuddy en JVM, pas en natif**

Le compilateur DSL (qui utilise ByteBuddy) tourne en mode JVM HotSpot. Le runtime data plane reçoit le bytecode généré (sous forme de bytes) et le charge via un ClassLoader. **Cela fonctionne en image native** car le ClassLoader est configuré dans le natif via `quarkus.native.additional-build-args=-H:+ReflectionConfigurationFiles=...`.

**Architecture concrète** :

```
Control Plane (JVM)                   Data Plane (Natif)
┌──────────────────┐                  ┌──────────────────┐
│ Compiler         │                  │ Runtime          │
│ + ByteBuddy      │ ───gRPC bytes──▶ │ + ClassLoader    │
│ génère .class    │                  │ pour bytes reçus │
│ bytes            │                  │                  │
└──────────────────┘                  └──────────────────┘
```

Le data plane natif **reçoit du bytecode compilé** (suite de bytes JVM valide) et l'instancie via un `URLClassLoader` ou équivalent. Cela **est** supporté par GraalVM en activant `--enable-url-protocols` et en autorisant le class loading dynamique.

**Validation à faire en pré-projet** : prototyper cette mécanique dans un mini-cas pour confirmer que GraalVM exécute correctement du bytecode chargé dynamiquement, avec performance acceptable. C'est l'objet de **ADR-015** (cf. § 19).

### 18.4 Build pipeline natif

```dockerfile
# Multi-stage Dockerfile pour build natif Quarkus
FROM quay.io/quarkus/ubi-quarkus-mandrel-builder-image:23.1-java21 AS build
WORKDIR /code
COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .
RUN ./mvnw -B dependency:go-offline
COPY src src
RUN ./mvnw -B package -Pnative

FROM quay.io/quarkus/quarkus-micro-image:2.0
WORKDIR /work/
COPY --from=build /code/target/*-runner /work/application
RUN chmod 775 /work
EXPOSE 8080 4317 4318
USER 1001
CMD ["./application", "-Dquarkus.http.host=0.0.0.0"]
```

Image résultante : ~80-120 Mo (incluant base UBI), démarrage < 200 ms.

### 18.5 Tradeoffs natif vs JVM (mesurés sur projets similaires)

| Indicateur | JVM HotSpot | Natif (Mandrel) |
|---|---|---|
| Démarrage | 5-15 s | 50-200 ms |
| Empreinte mémoire (idle) | 200-400 Mo | 30-80 Mo |
| Empreinte mémoire (en charge) | 1-4 Go | 200 Mo - 1 Go |
| Débit (warm) | 100 % (référence) | 75-90 % |
| Latence p99 | Variable selon GC | Plus prédictible |
| Build time | ~1 min | ~15-30 min |
| Debugging | Standard | Plus difficile |

**Conclusion** : natif optimal pour le data plane (scale-out, démarrage rapide, latence prédictible) ; JVM HotSpot acceptable pour le control plane et l'API (lourd en réflexion, mais démarrage moins critique).

### 18.6 Note sur eBPF — clarification importante

Une lecture rapide de la doc Quarkus à `quarkus.io/guides/native-reference#rss-ebpf` pourrait laisser penser que Quarkus utilise ou supporte eBPF dans un contexte applicatif. **Ce n'est pas le cas.** La section concernée mentionne `bcc/eBPF` uniquement comme **outil de profiling de la consommation mémoire des exécutables natifs**, en alternative à `perf`. C'est de l'observabilité du runtime Quarkus pour les développeurs, pas un canal d'exécution applicatif.

**Pourquoi eBPF ne peut pas être piloté depuis Java directement** :
1. Les programmes eBPF doivent être compilés vers le **bytecode eBPF** spécifique. Aucun toolchain n'existe pour générer ce bytecode depuis Java.
2. Le **verifier eBPF du noyau Linux** impose des contraintes (terminaison prouvée, pile ≤ 512 octets, pas d'allocation dynamique, sous-ensemble d'instructions très restreint) incompatibles avec tout modèle d'exécution Java, même GraalVM natif.
3. **GraalVM Native compile vers x86/ARM user-space**, pas vers du bytecode eBPF kernel-space.

**Conséquence architecturale pour NP4Logs V2** : le module eBPF/XDP est **un sidecar séparé**, pas une extension Quarkus. Sa spécification figure ci-dessous.

### 18.7 Spécification du sidecar eBPF (V2)

Le sidecar eBPF est un composant optionnel, déployé aux côtés du data plane Quarkus, qui permet de placer une partie du pipeline DSL **dans le noyau Linux** au plus près de l'interface réseau. Il matérialise la « stratégie A » mentionnée dans le document de thèse d'origine (encapsulation P4-like via eBPF).

**Statut V1** : non livré. **Statut V2** : à livrer.

#### 18.7.1 Choix de langage du sidecar — à déterminer (ADR-018)

Deux candidats sérieux pour l'implémentation du sidecar :

| Candidat | Atouts | Faiblesses |
|---|---|---|
| **Rust + Aya** | Sûreté mémoire native, performance proche du C, écosystème eBPF moderne (Aya est le framework Rust de référence pour eBPF), bibliothèques `libbpf-rs` et `aya` matures, compilation cross-platform aisée | Skill Rust dans l'équipe à confirmer |
| **Go + cilium/ebpf** | Bibliothèque la plus mature et la plus utilisée en production (Cilium, Pixie, Falco s'en servent), garbage collection acceptable côté contrôle, productivité, communauté importante | Léger overhead GC sur le binaire de contrôle (mais pas dans le programme eBPF lui-même qui s'exécute en kernel) |

**À noter** : le choix Rust ou Go ne concerne **que le binaire user-space de pilotage** (charge les programmes eBPF dans le noyau, lit les maps eBPF, communique avec le data plane Quarkus). Les programmes eBPF eux-mêmes sont écrits en :
- **C restreint** dans les deux cas (compilés par Clang vers le bytecode eBPF) — voie historique standard,
- ou **Rust** uniquement dans la voie Aya (qui sait compiler du Rust vers eBPF).

**Décision déléguée à l'ADR-018**, qui sera tranchée au démarrage de la phase V2 sur la base de :
- L'expérience accumulée par l'équipe à ce moment-là (recrutement Rust ou Go).
- L'évolution de la maturité des deux écosystèmes (les deux progressent rapidement).
- Le besoin de cohérence avec d'éventuels autres modules natifs du projet.

#### 18.7.2 Périmètre fonctionnel du sidecar

Le sidecar **ne réimplémente pas** tout le DSL en eBPF (ce serait impossible compte tenu des contraintes du verifier). Il prend en charge **un sous-ensemble** des constructions DSL pour lesquelles l'eBPF apporte un gain mesurable :

| Construction DSL | Géré par sidecar eBPF ? | Justification |
|---|---|---|
| Filtrage stateless (drop par champ exact) | ✅ | Gain massif : drop avant allocation user-space |
| Comptage par clé (eBPF maps) | ✅ | Compteurs hash-map natifs eBPF |
| Anonymisation simple (hash, redact) | ✅ | Cryptographie BLAKE3 disponible en eBPF |
| Match exact + ternary | ✅ | Tables match-action triviales en eBPF |
| Match regex | ❌ | Trop coûteux pour le verifier eBPF |
| Sequence avec fenêtre | ❌ | État temporel complexe, mieux en user-space |
| Registers complexes (records imbriqués) | ❌ | Limites de pile eBPF, types complexes inadaptés |
| Trail INT-log complet | ⚠️ Partiel | Trail réduit (rule_id, action) seulement ; trail détaillé en user-space |
| Sinks externes (HTTP Sentinel/SecOps) | ❌ | I/O réseau sortant complexe, non adapté à eBPF |

**Règle générale** : le compilateur DSL produit un **plan d'exécution hybride** — tout ce qui peut être placé en eBPF y est placé, le reste reste en user-space dans le runtime Quarkus.

#### 18.7.3 Architecture du sidecar

```
┌──────────────────────────────────────────────────────────┐
│  Espace user                                             │
│                                                          │
│  ┌───────────────────────────┐    ┌────────────────────┐ │
│  │  NP4Logs Data Plane       │    │  eBPF Sidecar      │ │
│  │  (Quarkus natif, Java)    │    │  (Rust ou Go,      │ │
│  │                           │◄──►│   ADR-018)         │ │
│  │  • Pipeline complet       │UDS │                    │ │
│  │  • Pilote runtime         │gRPC│  • libbpf-rs ou    │ │
│  │  • Sinks SIEM             │    │    cilium/ebpf     │ │
│  │  • Trail INT-log          │    │  • Charge progs    │ │
│  │                           │    │  • Lit eBPF maps   │ │
│  └───────────────────────────┘    │  • Stream events   │ │
│                                   └─────────┬──────────┘ │
│                                             │ libbpf     │
└─────────────────────────────────────────────┼────────────┘
                                              ↕ bpf() syscall
┌─────────────────────────────────────────────┼────────────┐
│  Espace noyau (Linux 5.10+)                 │            │
│                                             ▼            │
│  ┌───────────────────────────────────────────────────┐   │
│  │  Programmes eBPF (C ou Rust → bytecode eBPF)      │   │
│  │                                                   │   │
│  │  • Hook XDP (eXpress Data Path) sur eth0          │   │
│  │  • Filtres MAT compilés depuis IR DSL             │   │
│  │  • Maps eBPF : counters, hash maps, ringbuf       │   │
│  └───────────────────────────────────────────────────┘   │
└──────────────────────────────────────────────────────────┘
```

#### 18.7.4 Communication sidecar ↔ data plane Quarkus

| Canal | Usage | Protocole |
|---|---|---|
| **Unix Domain Socket (UDS)** | Communication chaude (logs filtrés remontés depuis l'eBPF ringbuf) | Protocole binaire compact (CBOR ou Protobuf) |
| **gRPC sur UDS** | Commandes de contrôle (charger/décharger un programme eBPF, ajuster une map) | Protobuf, schéma versionné |
| **eBPF maps partagées (mémoire mappée)** | Lecture rapide des compteurs et statistiques | Accès direct mémoire via libbpf |

#### 18.7.5 Backend de compilation supplémentaire

Pour livrer le sidecar, le compilateur DSL doit produire un nouvel artefact en plus de KQL/YARA-L/bytecode JVM : **du code C eBPF (ou Rust eBPF, selon ADR-018)** pour la portion de la règle qui peut s'exécuter en eBPF.

```
Compilateur DSL (control plane Quarkus)
    │
    ├──► Backend Bytecode JVM       (toujours, pour user-space)
    ├──► Backend Sentinel KQL/DCR   (mode léger ou avancé)
    ├──► Backend SecOps YARA-L      (mode léger ou avancé)
    └──► Backend eBPF (V2)          (uniquement si sidecar déployé)
            │
            └──► Code C ou Rust eBPF + verifier-friendly
                 + Map definitions
                 + Plan de bascule eBPF ↔ user-space
```

Le backend eBPF analyse l'IR et **partitionne** le pipeline :
- Tout ce qui est exprimable en eBPF (cf. § 18.7.2) → code eBPF.
- Le reste → reste sur le data plane Quarkus en user-space.
- Le runtime user-space reçoit les logs **déjà filtrés et pré-traités** par eBPF, et applique les règles restantes.

#### 18.7.6 Garanties d'équivalence sémantique

Le test runner d'équivalence (cf. § 7) doit être étendu en V2 pour valider que la chaîne **eBPF + user-space** produit le même résultat que **user-space seul** pour une règle donnée. Cela ajoute une 4ᵉ cible aux 3 existantes (Sentinel, SecOps, runtime user-space).

#### 18.7.7 Contraintes opérationnelles

- **Linux only** : Windows et macOS ne supportent pas eBPF. Le sidecar n'est pas déployé sur ces plateformes (le runtime Quarkus continue de fonctionner sans).
- **Noyau Linux 5.10+ recommandé**, 5.15+ pour les fonctionnalités modernes (CO-RE, BTF).
- **Privilèges** : `CAP_BPF` + `CAP_NET_ADMIN` + `CAP_PERFMON` requis pour charger les programmes eBPF. En Kubernetes, configurer un `SecurityContext` adapté.
- **Pas de SaaS managé en V2.0** : le sidecar n'est offert qu'en édition self-hosted dans un premier temps. Le déploiement SaaS multi-tenant avec eBPF demande un travail d'isolation supplémentaire (un programme eBPF voit potentiellement tout le trafic réseau de la machine, ce qui est incompatible avec le multi-tenant strict — sauf à utiliser des **eBPF cgroup-attached programs** par namespace, ce qui est l'objet de la V3).


---

## 19. ADR à produire et roadmap technique

### 19.1 Architecture Decision Records (ADR)

Liste prioritaire à formaliser en pré-projet :

| ID | Sujet | Statut |
|---|---|---|
| ADR-001 | Java 21 + Quarkus 3.x retenu (déjà tranché) | ✅ Acté |
| ADR-002 | Raft : Atomix 3.x vs etcd externe (jetcd) | À étudier |
| ADR-003 | Génération bytecode : ByteBuddy retenu (déjà tranché) | ✅ Acté |
| ADR-004 | Sandboxing extern : Chicory (WASM Java) en V1, Process en option | Proposé |
| ADR-005 | Sérialisation IR : Jackson CBOR vs Avro vs Protobuf | Proposé : Jackson CBOR |
| ADR-006 | Sharding registers : Caffeine + hash consistent | Proposé |
| ADR-007 | Trail : CBOR + S3 vs JSON + Parquet | À étudier |
| ADR-008 | RBAC : OpenFGA vs Casbin Java | Proposé : OpenFGA |
| ADR-009 | Multi-tenancy DB : Hibernate Multi-Tenancy schema-per-tenant en Standard, DB-per-tenant en Enterprise+ | Proposé |
| ADR-010 | Sigma parser : pure Java (SnakeYAML) | Proposé |
| ADR-011 | LLM assistant : modèle, hébergement, prompts | À étudier |
| ADR-012 | Choix CLA et infrastructure (CLA Assistant, EasyCLA) | À étudier |
| ADR-013 | Dual-licensing futur | À étudier |
| ADR-014 | Build : Maven vs Gradle | Proposé : Maven (cohérence Quarkus) |
| ADR-015 | **Validation ByteBuddy en image native** — POC obligatoire pré-projet | **Critique** |
| ADR-016 | Pool d'objets pour records de log : implémentation custom vs lib | À étudier |
| ADR-017 | Choix object store SDK : AWS SDK v2 + Azure SDK + GCS (3 SDK) ou wrapper unifié | À étudier |
| ADR-018 | **Sidecar eBPF V2 : Rust + Aya vs Go + cilium/ebpf** (cf. § 18.7) | À trancher au démarrage V2 |

### 19.2 Roadmap technique

| Phase | Périmètre | Durée indicative |
|---|---|---|
| **V0 — Prototype** | DSL minimal (header, table, action, register), compilateur → KQL Sentinel seul, runtime mono-nœud Quarkus JVM, **ADR-015 validé** | 3-4 mois |
| **V1.0 — MVP commercial + OSS** | Tout périmètre des specs, mode léger + avancé, parité Sentinel + SecOps, IDE, console, multi-tenant SaaS, **build natif Mandrel pour data plane** | 12-15 mois |
| **V1.x — Itérations** | Splunk ES + Elastic Security, plus de connecteurs, optimisations, plus de règles communautaires | 6-12 mois post V1.0 |
| **V2 — Extensions** | Sidecar eBPF/XDP (Rust ou Go, ADR-018) avec backend de compilation eBPF associé, classifieur ML embarqué, vérification formelle Coq/Lean fragments | 12-18 mois post V1.0 |
| **V3 — Recherche** | Stratégie A (P4 réel via module externe), compilateur certifié, protocole de routage adaptatif | aligné thèse |

### 19.3 Composants tiers prévus

| Composant | Rôle | Licence | Notes |
|---|---|---|---|
| Quarkus 3.x | Framework | Apache 2.0 | Compatible AGPLv3 (permissive) |
| Vert.x 4.x | Reactive runtime | Apache 2.0 | Standard Quarkus |
| Mutiny | Reactive types | Apache 2.0 | Standard Quarkus |
| Hibernate ORM Reactive | ORM | LGPL 2.1 | Compatible AGPLv3 |
| ANTLR4 | Parser generator | BSD 3-Clause | Compatible |
| ByteBuddy | Bytecode generation | Apache 2.0 | Compatible |
| Caffeine | Cache | Apache 2.0 | Compatible |
| Atomix 3.x | Raft (option) | Apache 2.0 | Compatible |
| jqwik | Property-based testing | Eclipse 2.0 | Compatible |
| Testcontainers | Integration tests | MIT | Compatible |
| JMH | Benchmarks | GPL 2.0 + classpath exception | Compatible |
| Micrometer | Metrics | Apache 2.0 | Compatible |
| OpenTelemetry SDK | Tracing/metrics | Apache 2.0 | Compatible |
| BouncyCastle | Crypto | Bouncy Castle license (MIT-like) | Compatible |
| Jackson | Serialization | Apache 2.0 | Compatible |
| SnakeYAML Engine | YAML parser | Apache 2.0 | Compatible |
| Chicory | WASM runtime Java | Apache 2.0 | Compatible |
| GraalVM Mandrel | Native compiler | GPL 2.0 + classpath exception | Compatible |
| Next.js | Frontend | MIT | Console |
| Grafana | Dashboards | AGPLv3 | Compatible (même licence) |
| OpenFGA | RBAC | Apache 2.0 | Compatible |

**Note importante AGPLv3** : toutes les dépendances sont compatibles AGPLv3 (Apache 2.0, BSD, MIT, LGPL, EPL). À vérifier en continu via `license-maven-plugin` en CI.

---

## 20. Risques techniques et mitigations

| Risque | Impact | Probabilité | Mitigation |
|---|---|---|---|
| **ByteBuddy + image native incompatibles** | Perte de l'option natif data plane | Moyenne | **POC obligatoire pré-projet** (ADR-015) ; fallback : data plane en JVM HotSpot tuné ZGC |
| Latence GC sur data plane JVM | Latence sub-seconde non tenue | Moyenne | ZGC ou Shenandoah ; image native pour les composants critiques |
| Build natif trop long pour CI | Frein dev | Élevée | Build natif uniquement sur release ; cache Maven + GraalVM |
| Latence Log Ingestion API Sentinel > 1s | UC-02 dégradé | Moyenne | Webhook SOAR direct ; multi-DCE |
| Backpressure non maîtrisée | Perte de logs | Moyenne | File bornée (JCTools), échantillonnage, alerting |
| Bug compilateur produit KQL/YARA-L incorrect | Filtres erronés en prod | Élevée | Property-based testing (jqwik), equivalence en CI, dry-run obligatoire |
| Plafond 50 NRT Sentinel saturé | Détections en attente | Élevée | Factorisation par compilateur ; règles scheduled pour le moins urgent |
| Désynchro register après partition réseau | Faux négatifs/positifs | Moyenne | Fenêtres courtes ; reconvergence à la réunification |
| Croissance non bornée register | OOM | Moyenne | Limite Caffeine + LRU ; alerting |
| Évolution API SIEM (breaking changes) | Régression compilateur | Élevée | Tests intégration nightly ; multi-version support |
| Dépendance Java mal maintenue compromise | Supply chain | Faible | Versions pinnées ; audit régulier ; SBOM ; OWASP DC |
| Saturation Atomix Raft du control plane | Indisponibilité CP | Faible | Sizing prudent ; data plane survit sans CP |
| Régression OCSF/ECS dans nouvelle version | Compatibilité | Moyenne | Tests cross-version ; politique 2 versions de support |
| Perte de cohérence multi-region SaaS | Incohérences vues client | Faible | Réplication asynchrone bornée ; UI mentionne le lag |
| **GraalVM Mandrel update casse compilation native** | Build broken | Faible | Versions Mandrel pinnées ; tests natifs en CI |

---

## Annexe A — Bibliographie technique

- **Bosshart P. et al. (2014)** — *P4: Programming Protocol-Independent Packet Processors*, ACM SIGCOMM CCR 44(3).
- **Kohler T. et al. (2018)** — *P4CEP: Towards In-Network Complex Event Processing*, NetCompute@SIGCOMM, arXiv 1806.04385.
- **Doenges R., Arashloo M.T., Bautista S., Chang A., Ni N., Parkinson S., Peterson R., Solko-Breslin A., Xu A., Foster N. (POPL 2021)** — *Petr4: Formal Foundations for P4 Data Planes*, arXiv 2011.05948.
- **McKeown N. et al. (2008)** — *OpenFlow: Enabling Innovation in Campus Networks*, ACM SIGCOMM CCR 38(2).
- **Ali S. et al. (2025)** — *A comprehensive study of machine learning techniques for log-based anomaly detection*, Empirical Software Engineering 30, DOI 10.1007/s10664-025-10669-3.
- **Gupta A. et al. (SIGCOMM 2018)** — *Sonata: Query-Driven Streaming Network Telemetry*.
- **Kim C. et al. (2015)** — *In-band Network Telemetry via Programmable Dataplanes*.
- **OCSF (2024)** — *Open Cybersecurity Schema Framework v1.3*, hébergé Linux Foundation.
- **OpenTelemetry (2024)** — *Logs Data Model Specification*.
- **Sigma (2025)** — *pySigma Framework*, SigmaHQ.

---

## Annexe B — Différences vs version Rust

Pour mémoire, points clés de divergence avec la spec ST-NP4Logs-v2.0 (Rust) :

| Aspect | Rust v2.0 | Java/Quarkus v3.0 |
|---|---|---|
| Langage cœur | Rust | Java 21 + Quarkus 3.x |
| Déploiement | Binaire natif Rust | Quarkus natif (data plane) + JVM HotSpot (control plane) |
| Async runtime | Tokio | Vert.x event loops + Loom virtual threads |
| Sérialisation | serde | Jackson |
| ORM | sqlx | Hibernate Reactive Panache |
| Raft | openraft | Atomix 3.x ou etcd jetcd |
| gRPC | tonic | Quarkus gRPC (Vert.x grpc) |
| Bytecode runtime | VM custom (instructions Rust) | **Bytecode JVM via ByteBuddy + JIT HotSpot** |
| Sandboxing extern | wasmtime | Chicory (WASM pure Java) |
| Sigma parser | Rust natif | SnakeYAML Engine pure Java |
| Build natif | rustc | GraalVM Mandrel |
| Cibles débit | 50 k logs/s/node | 30 k logs/s/node natif |
| Cibles latence p95 | 50 ms | 80 ms |
| eBPF/XDP V2 | Possible (mais inhabituel pour Rust user-space) | **Sidecar séparé Rust ou Go** (ADR-018), pas dans Quarkus |
| Productivité équipe | Faible (skill rare) | Élevée (skill mainstream) |
