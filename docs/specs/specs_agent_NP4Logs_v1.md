# Spécification de l'agent NP4Logs v1.0

**Switch OpenFlow logiciel pour les logs — implémentation Quarkus standalone**

| | |
|---|---|
| **Référence projet** | SA-NP4Logs-Agent-v1.0 |
| **Date** | Avril 2026 |
| **Auteur** | Product Owner IT |
| **Documents compagnons** | [SF-NP4Logs-v2.0](specs_fonctionnelles_NP4Logs_v2.md) (spécifications fonctionnelles), [ST-NP4Logs-v3.0-java](specs_techniques_NP4Logs_v3_java.md) (spécifications techniques de la plateforme complète) |
| **Plan de migration** | [docs/migration/PLAN.md](../migration/PLAN.md) — phases de réalisation et état d'avancement |
| **Périmètre** | Agent autonome Quarkus, cœur du produit V0/V1 |
| **Stack** | Java 21 + Quarkus 3.x + GraalVM Mandrel (binaire natif) |
| **Distribution** | AGPLv3 (édition Community) |
| **Mode opératoire** | Hybride : démarrage standalone avec fichier de règles, connexion optionnelle à un contrôleur |

---

## Sommaire

1. Vision et analogie OpenFlow
2. Positionnement dans la roadmap NP4Logs
3. Périmètre fonctionnel
4. Architecture interne de l'agent
5. Connecteurs d'entrée
6. Connecteurs de sortie (sinks)
7. Pipeline d'exécution interne
8. Mode opératoire — standalone vs piloté
9. Configuration de l'agent
10. Sécurité de l'agent isolé
11. Observabilité
12. Déploiement
13. Cas d'usage typiques
14. Critères d'acceptation V1
15. Roadmap et évolutions vers V2

---

## 1. Vision et analogie OpenFlow

### 1.1 Le concept

L'agent NP4Logs est **un switch OpenFlow logiciel pour les logs**. Il reçoit des logs sur des connecteurs d'entrée (à la manière des « ports » d'un switch), les fait traverser un pipeline programmable de tables match-action (compilées depuis le DSL NP4Logs), et les achemine vers des connecteurs de sortie (sinks). Comme un switch OpenFlow, il peut fonctionner :

- **En mode autonome** avec une configuration statique chargée au démarrage,
- **En mode piloté** par un contrôleur distant qui pousse, modifie et retire les règles à chaud.

L'analogie n'est pas seulement esthétique : elle est **structurante** pour la sémantique du produit. Elle permet de réutiliser deux décennies de littérature SDN (OpenFlow, P4, BMv2) pour résoudre les questions classiques : atomicité des updates de tables, gestion des conflits de priorité, fairness, etc.

### 1.2 Mapping OpenFlow ↔ Agent NP4Logs

| OpenFlow (réseau) | Agent NP4Logs (logs) |
|---|---|
| Switch reçoit des paquets sur des **ports physiques** | Agent reçoit des logs sur des **connecteurs d'entrée** (REST, Kafka, OTLP, Syslog) |
| Pipeline de **flow tables** match-action | Pipeline de **tables DSL** compilées en bytecode JVM |
| Actions : `forward`, `drop`, `modify`, `mirror` | Actions : `forward to sink`, `drop`, `hash/redact`, `mirror` |
| Sortie sur **ports physiques** | Sortie sur **connecteurs de sortie** (Sentinel API, SecOps API, Kafka, fichier, webhook) |
| **Contrôleur OpenFlow** distant | **Control plane NP4Logs** central (V2) |
| Canal de contrôle (protocole OpenFlow sur TCP) | gRPC + mTLS pour les règles |
| `OFPT_FLOW_MOD` (add/remove/modify flow) | gRPC `RuleAdd` / `RuleRemove` / `RuleModify` |
| `OFPT_PACKET_IN` (escalation au contrôleur) | gRPC `EscalateLog` (sur table-miss avec action `escalate`) |
| `OFPT_PACKET_OUT` (contrôleur injecte un paquet) | gRPC `InjectLog` (utile pour test/debug) |
| `OFPT_FLOW_REMOVED` (notif d'expiration) | gRPC `RuleExpired` (après `idle_timeout` / `hard_timeout`) |
| `OFPT_PORT_STATUS` (état d'un port) | gRPC `ConnectorStatus` (état d'un connecteur) |
| Statistiques de flow (`OFPMP_FLOW`) | Métriques Micrometer par règle |
| `idle_timeout` / `hard_timeout` | Mêmes primitives, sémantique identique |
| **Table-miss** action | **Table-miss** action (drop / forward / escalate) |
| Multiple flow tables | Pipeline multi-tables chaîné dans le DSL |
| Group tables (mirror, broadcast) | Sinks multiples avec action `mirror` |
| Meters (rate limiting) | Throttle par règle, exprimé dans le DSL |

### 1.3 Ce que cette filiation change concrètement

- **Sémantique opérationnelle empruntée à OpenFlow 1.5** : règles claires sur l'atomicité des updates, sur l'ordre d'évaluation des tables, sur le comportement en table-miss. Pas besoin de réinventer ces choix.
- **Modèle de déploiement reconnu** : un agent par nœud (à la Cilium), ou un agent par site, ou un agent en sidecar applicatif — tous ces patterns sont familiers à toute équipe SDN.
- **Crédibilité scientifique** : le DSL n'est pas inventé ex nihilo, il étend un standard mature avec 17 ans de retour d'expérience. La filiation P4 → P4CEP → DSL NP4Logs (cf. document de thèse d'origine) reste cohérente.

---

## 2. Positionnement dans la roadmap NP4Logs

### 2.1 Stratégie en deux phases

```
┌─────────────────────────────────────────────────────────────┐
│  V0/V1 — Agent autonome (CŒUR DU PRODUIT)                   │
│                                                             │
│  • Binaire Quarkus natif (~80 Mo)                          │
│  • Standalone strict ou pilotable optionnellement           │
│  • DSL complet, runtime à débit ligne                      │
│  • Connecteurs : REST, Kafka, OTLP, Syslog                 │
│  • Sinks : Sentinel, SecOps, Kafka, fichier, webhook       │
│  • Compilation optionnelle des règles vers Sentinel/SecOps │
│  • Trail INT-log embarqué                                  │
│  • OSS AGPLv3, déploiement self-hosted                     │
└─────────────────────────────────────────────────────────────┘
                            │
                            │ (12-18 mois)
                            ▼
┌─────────────────────────────────────────────────────────────┐
│  V2 — Plateforme SaaS (extension)                           │
│                                                             │
│  • Control plane central (Atomix Raft)                     │
│  • Multi-tenant fort (cluster ou namespace)                 │
│  • Console web, IDE complet, RBAC OpenFGA                  │
│  • Audit log centralisé, conformité par tenant             │
│  • Vérification d'équivalence cross-cibles automatisée     │
│  • Édition SaaS commerciale en plus de l'OSS Community     │
└─────────────────────────────────────────────────────────────┘
                            │
                            │ (post V2)
                            ▼
┌─────────────────────────────────────────────────────────────┐
│  V3 — Sidecar eBPF (recherche, stratégie A)                 │
│                                                             │
│  • Sidecar Rust ou Go (ADR-018)                            │
│  • Programmes eBPF en C ou Rust                            │
│  • Backend de compilation eBPF supplémentaire              │
└─────────────────────────────────────────────────────────────┘
```

### 2.2 Justification de la stratégie

**Pourquoi commencer par l'agent** :
- **Livrable simple et utile dès la V0** : un agent peut déjà apporter de la valeur en standalone (filtrage, anonymisation, mirror) sans nécessiter le control plane.
- **Adoption progressive** : un client peut tester l'agent en POC sur une machine, sans engagement architectural lourd.
- **Modèle OSS éprouvé** : Grafana, Prometheus, Vector, Fluent Bit, OpenTelemetry Collector — tous ont commencé par l'agent autonome avant de bâtir une plateforme commerciale autour.
- **Communauté avant SaaS** : on construit une base d'utilisateurs, on stabilise le DSL, on récolte du feedback, **avant** d'investir dans le SaaS multi-tenant.
- **Risque réduit** : le multi-tenant SaaS est complexe et coûteux à développer ; le repousser à V2 protège le projet d'un échec coûteux en cas de mauvais cadrage.

**Pourquoi le control plane reste nécessaire à terme** :
- Détection à grande échelle (un contrôleur orchestrant N agents).
- Audit centralisé et conformité par tenant.
- Tests d'équivalence cross-cibles automatisés (qui demandent une infrastructure dédiée).
- Modèle SaaS pour les clients qui ne veulent pas exploiter l'agent eux-mêmes.

### 2.3 Compatibilité ascendante

L'agent V1 est **forward-compatible** avec le control plane V2 : un agent V1 peut se connecter à un contrôleur V2 sans modification. C'est l'objet de la sémantique OpenFlow-like : le contrôleur est optionnel, mais quand il existe, l'interaction est standardisée.

---

## 3. Périmètre fonctionnel

### 3.1 Inclus dans l'agent V1

- **Pipeline DSL complet** : header, register, table, action, pipeline, sequence, policy.
- **Compilation locale du DSL** : parser ANTLR4 + générateur ByteBuddy embarqué dans l'agent.
- **Connecteurs d'entrée** : REST, Kafka, OTLP (gRPC + HTTP), Syslog (UDP + TCP).
- **Sinks** : Sentinel Log Ingestion API, Google SecOps UDM, Kafka, fichier local, webhook signé, OTLP relay.
- **Trail INT-log** : embarqué dans chaque log sortant.
- **Anonymisation** : `hash`, `redact`, `truncate`, `geo_drop` natives.
- **Compilation optionnelle vers Sentinel/SecOps** : l'agent peut produire les règles natives KQL/YARA-L pour les utilisateurs qui veulent doubler exécution agent + exécution SIEM.
- **Hot reload de règles** depuis fichier (watch) ou depuis contrôleur (gRPC).
- **Mode dégradé** : si le contrôleur tombe, les règles déjà chargées continuent.
- **Métriques OTLP** + logs structurés + traces.
- **Mono-tenant** : un agent = un tenant (le multi-tenant arrive en V2 avec le control plane).

### 3.2 Exclu de l'agent V1 (reporté à V2)

- Multi-tenant strict (un agent ne sert qu'un client).
- Console web (UI graphique).
- IDE intégré (extension VS Code reste valable mais hors agent).
- RBAC fin OpenFGA.
- Audit log centralisé hors agent.
- Vérification d'équivalence cross-cibles automatisée (test runner).
- Distribution Raft du control plane.
- Sidecar eBPF (V3).

### 3.3 Modes de fonctionnement supportés

L'agent fonctionne dans **trois modes** au choix de l'opérateur :

| Mode | Description | Cas d'usage |
|---|---|---|
| **Local-only** | L'agent exécute lui-même les règles via son runtime bytecode JVM | Détection sub-seconde, réduction de coût SIEM, anonymisation au plus près des sources |
| **Compiler-only** | L'agent ne traite pas les logs ; il compile les règles DSL vers Sentinel/SecOps et les déploie | Pas de runtime à exploiter, on garde uniquement le bénéfice « DSL portable multi-SIEM » |
| **Hybride** | L'agent traite localement certaines règles (typiquement sub-seconde et anonymisation), compile et déploie les autres vers les SIEM | Recommandé en production : on combine les forces des deux approches |

Ces trois modes existent déjà dans la spec fonctionnelle. L'agent V1 les implémente tous.

---

## 4. Architecture interne de l'agent

### 4.1 Vue d'ensemble

```
┌─────────────────────────────────────────────────────────────┐
│           Agent NP4Logs (un seul binaire Quarkus natif)     │
└─────────────────────────────────────────────────────────────┘
       ▲                                                  │
       │ logs entrants                                    │ logs sortants
       │                                                  ▼
┌──────┴──────────┐                            ┌──────────────────┐
│  Connecteurs    │                            │  Connecteurs     │
│  d'entrée       │                            │  de sortie       │
│  (Vert.x EL)    │                            │  (Virtual threads)│
│                 │                            │                  │
│  ┌──────────┐   │                            │  ┌──────────┐    │
│  │  REST    │   │                            │  │ Sentinel │    │
│  │  Kafka   │   │                            │  │ SecOps   │    │
│  │  OTLP    │   │                            │  │ Kafka    │    │
│  │  Syslog  │   │                            │  │ File     │    │
│  └──────────┘   │                            │  │ Webhook  │    │
└────────┬────────┘                            │  │ OTLP     │    │
         │                                     │  └──────────┘    │
         │ logs typés (records Java)           └─────────▲────────┘
         ▼                                               │
┌────────────────────────────────────────────────────────┴────────┐
│                   Pipeline d'exécution                          │
│                                                                 │
│  ┌──────────────┐   ┌──────────────┐   ┌──────────────────┐    │
│  │ Encapsulator │──▶│  Parser DSL  │──▶│  MAT pipeline    │    │
│  │ (parsing)    │   │  (header)    │   │  (bytecode JVM)  │    │
│  └──────────────┘   └──────────────┘   └──────┬───────────┘    │
│                                                │                │
│                                                ▼                │
│                              ┌─────────────────────────┐        │
│                              │  Register store         │        │
│                              │  (Caffeine sharded)     │        │
│                              │  + Sequence matchers    │        │
│                              └────────────┬────────────┘        │
│                                           │                     │
│                                           ▼                     │
│                              ┌─────────────────────────┐        │
│                              │  Deparser + Trail       │        │
│                              │  INT-log builder        │        │
│                              └─────────────────────────┘        │
└─────────────────────────────────────────────────────────────────┘
                  ▲                                  ▲
                  │                                  │
                  │              gRPC/mTLS           │
                  │                                  │
       ┌──────────┴──────────────────────┐           │
       │                                 │           │
       │  ┌──────────────────────────┐   │           │
       │  │  Compilateur DSL         │   │           │
       │  │  (embarqué)              │   │           │
       │  │  • ANTLR4 parser         │   │           │
       │  │  • Validateur statique   │   │           │
       │  │  • IR builder            │   │           │
       │  │  • Backend ByteBuddy     │   │           │
       │  │  • Backend Sentinel      │   │           │
       │  │  • Backend SecOps        │   │           │
       │  └──────────────────────────┘   │           │
       │                                 │           │
       │  ┌──────────────────────────┐   │           │
       │  │  Rule loader             │   │           │
       │  │  • File watcher          │   │           │
       │  │  • gRPC client (control) │───┼───────────┘
       │  │  • Hot swap atomique     │   │
       │  └──────────────────────────┘   │
       │                                 │
       │  Module Maven : np4logs-agent   │
       └─────────────────────────────────┘
```

### 4.2 Composants principaux

| Composant | Rôle | Stack |
|---|---|---|
| **Connecteurs d'entrée** | Parsing logs depuis sources externes | Quarkus extensions natives (REST, Kafka, OTLP, Syslog) |
| **Pipeline d'exécution** | Encapsulator → Parser → MAT → Deparser | Vert.x event loops (CPU-bound) |
| **MAT pipeline** | Exécution des règles compilées | Bytecode JVM via ByteBuddy + ClassLoader dédié |
| **Register store** | Mémoire d'état partagée par clé | Caffeine (sharded par hash) |
| **Sequence matchers** | Détection de motifs temporels (CEP) | State machine custom + HashedWheelTimer |
| **Compilateur DSL** | DSL → IR → bytecode/KQL/YARA-L | ANTLR4 + ByteBuddy + Qute (templates) |
| **Rule loader** | Charge les règles (fichier ou contrôleur) | File watcher Java NIO + Quarkus gRPC client |
| **Trail builder** | Construit le trail INT-log | Jackson CBOR pour sérialisation |
| **Connecteurs de sortie** | Envoi vers SIEM/sinks | Quarkus REST Client Reactive, Kafka, etc., sur virtual threads |
| **Métriques** | Observabilité | Micrometer + OTLP exporter |

### 4.3 Module Maven

```
np4logs-agent/
├── pom.xml                      # Quarkus parent, profil native
├── src/main/java/io/np4logs/agent/
│   ├── AgentApplication.java    # Point d'entrée Quarkus
│   ├── connectors/
│   │   ├── rest/                # Connecteur REST
│   │   ├── kafka/               # Connecteur Kafka
│   │   ├── otlp/                # Connecteur OTLP gRPC + HTTP
│   │   └── syslog/              # Connecteur Syslog UDP/TCP
│   ├── pipeline/
│   │   ├── Encapsulator.java
│   │   ├── DslParser.java
│   │   ├── MatPipeline.java
│   │   ├── RegisterStore.java
│   │   ├── SequenceMatcher.java
│   │   └── Deparser.java
│   ├── compiler/                # Compilateur embarqué
│   │   ├── frontend/
│   │   ├── ir/
│   │   └── backends/
│   │       ├── bytecode/        # ByteBuddy
│   │       ├── sentinel/        # KQL + DCR + ARM
│   │       └── secops/          # YARA-L 2.0
│   ├── ruleloader/
│   │   ├── FileRuleLoader.java
│   │   ├── ControllerRuleLoader.java  # gRPC vers control plane V2
│   │   └── RuleSet.java         # ConcurrentHashMap des règles actives
│   ├── sinks/
│   │   ├── SentinelSink.java
│   │   ├── SecOpsSink.java
│   │   ├── KafkaSink.java
│   │   ├── FileSink.java
│   │   ├── WebhookSink.java
│   │   └── OtlpSink.java
│   ├── trail/
│   │   └── TrailBuilder.java
│   ├── observability/
│   │   └── AgentMetrics.java
│   └── config/
│       └── AgentConfig.java     # Quarkus config mapping
├── src/main/resources/
│   ├── application.properties
│   ├── application-dev.properties
│   ├── application-prod.properties
│   └── templates/               # Qute templates pour KQL/YARA-L
├── src/main/antlr4/
│   └── io/np4logs/dsl/NP4LogsDsl.g4
└── src/test/
    ├── java/...                 # JUnit 5 + Quarkus Test
    └── resources/
        └── samples/             # Règles d'exemple, datasets
```

### 4.4 Empreinte attendue

| Indicateur | Cible |
|---|---|
| Taille du binaire natif | ≤ 100 Mo |
| Taille de l'image Docker | ≤ 150 Mo (base UBI micro) |
| Mémoire au démarrage | ≤ 80 Mo |
| Mémoire en charge nominale | ≤ 1 Go |
| Démarrage | ≤ 200 ms |
| Débit nominal (mono-instance) | ≥ 30 000 logs/s à 1 KB |
| Latence p95 traversée | ≤ 80 ms |
| Latence détection sub-seconde | ≤ 500 ms |


---

## 5. Connecteurs d'entrée

Quatre connecteurs sont prioritaires pour la V0 de l'agent. Tous suivent une **interface commune** `LogConnector` qui produit un `Multi<LogPacket>` consommé par le pipeline.

### 5.1 Interface commune

```java
public interface LogConnector {
    String name();
    ConnectorStatus status();
    Multi<LogPacket> stream();
    Uni<Void> start();
    Uni<Void> stop();
}

public record LogPacket(
    byte[] rawPayload,             // payload brut
    SourceFormat format,           // OTLP, JSON, CBOR, SYSLOG_5424...
    Map<String, String> headers,   // headers de transport (HTTP, Kafka, etc.)
    SourceRef source,              // identification du connecteur source
    Instant receivedAt             // horodatage de réception par l'agent
) {}
```

Chaque connecteur :
- Émet sur un `Multi<LogPacket>` (Mutiny) avec backpressure native.
- Expose son état via `status()` (compatible avec le `OFPT_PORT_STATUS` OpenFlow).
- Peut être démarré/arrêté à chaud par le rule loader.

### 5.2 Connecteur REST

**Cas d'usage** : applications qui poussent leurs logs via HTTP POST simple, ou intégrations cloud-to-cloud.

**Implémentation** : `quarkus-rest` (RESTEasy Reactive) avec endpoint dédié :

```java
@Path("/v1/logs")
@ApplicationScoped
public class RestConnector implements LogConnector {

    private final BroadcastProcessor<LogPacket> processor = BroadcastProcessor.create();

    @POST
    @Consumes({MediaType.APPLICATION_JSON, "application/cbor"})
    @RunOnVirtualThread
    public Response ingest(
        @HeaderParam("Content-Type") String contentType,
        @HeaderParam("X-NP4Logs-Source") String source,
        byte[] body
    ) {
        SourceFormat fmt = SourceFormat.fromContentType(contentType);
        processor.onNext(new LogPacket(body, fmt, ..., source, Instant.now()));
        return Response.accepted().build();
    }

    @Override
    public Multi<LogPacket> stream() {
        return Multi.createFrom().publisher(processor);
    }
}
```

**Caractéristiques** :
- Endpoint `POST /v1/logs` accepte JSON ou CBOR (négocié par Content-Type).
- Endpoint `POST /v1/logs/batch` accepte un tableau JSON ou newline-delimited JSON (ND-JSON) pour l'ingestion en lot.
- Auth : mTLS, ou API key, ou OIDC bearer token (configurable).
- Rate limiting via Quarkus rate limiter par source.
- Backpressure : retour HTTP 429 si l'agent est saturé.

**Configuration** :
```properties
np4logs.connector.rest.enabled=true
np4logs.connector.rest.path=/v1/logs
np4logs.connector.rest.max-batch-size=1000
np4logs.connector.rest.auth.mode=mtls       # mtls | apikey | oidc | none
```

### 5.3 Connecteur Kafka

**Cas d'usage** : applications qui publient sur Kafka (très répandu en environnement enterprise), data pipelines existants.

**Implémentation** : Quarkus Reactive Messaging avec Smallrye Kafka.

```java
@ApplicationScoped
public class KafkaConnector implements LogConnector {

    @Incoming("logs-in")
    public Uni<Void> consume(KafkaRecord<String, byte[]> record) {
        LogPacket packet = new LogPacket(
            record.getPayload(),
            SourceFormat.fromKafkaHeader(record.getHeaders()),
            kafkaHeadersAsMap(record.getHeaders()),
            new SourceRef("kafka:" + record.getTopic()),
            Instant.now()
        );
        return processor.send(packet);
    }
}
```

**Caractéristiques** :
- Consumer group dédié pour permettre le scale-out (plusieurs agents partagent le travail sur un topic partitionné).
- Auto-commit désactivé : commit manuel après envoi vers les sinks (at-least-once).
- Support de la compression (gzip, snappy, lz4, zstd) au niveau Kafka.
- Format payload : JSON, CBOR, Avro, Protobuf (configuration).

**Configuration** :
```properties
mp.messaging.incoming.logs-in.connector=smallrye-kafka
mp.messaging.incoming.logs-in.bootstrap.servers=kafka.example.com:9093
mp.messaging.incoming.logs-in.topic=raw-logs
mp.messaging.incoming.logs-in.group.id=np4logs-agent
mp.messaging.incoming.logs-in.value.deserializer=org.apache.kafka.common.serialization.ByteArrayDeserializer
mp.messaging.incoming.logs-in.security.protocol=SASL_SSL
mp.messaging.incoming.logs-in.sasl.mechanism=SCRAM-SHA-512
np4logs.connector.kafka.format=json         # json | cbor | avro | protobuf
```

### 5.4 Connecteur OTLP (gRPC + HTTP)

**Cas d'usage** : applications instrumentées OpenTelemetry — standard de fait pour la télémétrie applicative moderne.

**Implémentation** : Quarkus implémente nativement le serveur OTLP via `quarkus-opentelemetry-exporter-otlp` (côté client) et `quarkus-grpc` (côté serveur). Le connecteur expose les endpoints standards OTLP.

```java
@GrpcService
public class OtlpGrpcConnector implements LogsServiceGrpc.LogsService, LogConnector {

    @Override
    public Uni<ExportLogsServiceResponse> export(ExportLogsServiceRequest request) {
        for (ResourceLogs resourceLogs : request.getResourceLogsList()) {
            for (ScopeLogs scopeLogs : resourceLogs.getScopeLogsList()) {
                for (LogRecord record : scopeLogs.getLogRecordsList()) {
                    LogPacket packet = otlpToLogPacket(resourceLogs, scopeLogs, record);
                    processor.onNext(packet);
                }
            }
        }
        return Uni.createFrom().item(ExportLogsServiceResponse.getDefaultInstance());
    }
}

@Path("/v1/logs")  // OTLP/HTTP path
public class OtlpHttpConnector { ... }
```

**Caractéristiques** :
- gRPC sur port 4317 (standard OTLP).
- HTTP/protobuf sur port 4318 (standard OTLP).
- Mapping OTel `LogRecord` → `LogPacket` préservant `traceId`, `spanId`, `attributes`, `body`.
- Support de la compression gRPC et des `traceparent` W3C.
- Auth : mTLS (recommandé pour OTLP en production).

**Configuration** :
```properties
quarkus.grpc.server.port=4317
quarkus.http.port=4318          # même port que REST, ou différent
np4logs.connector.otlp.grpc.enabled=true
np4logs.connector.otlp.http.enabled=true
np4logs.connector.otlp.preserve-trace-context=true
```

### 5.5 Connecteur Syslog (RFC 5424, UDP + TCP)

**Cas d'usage** : équipements réseau, serveurs Linux, appliances de sécurité historiques. Reste très répandu.

**Implémentation** : Vert.x Net (TCP) et Vert.x Datagram (UDP) avec parser Syslog RFC 5424 maison.

```java
@ApplicationScoped
public class SyslogConnector implements LogConnector {

    @ConfigProperty(name = "np4logs.connector.syslog.tcp.port")
    int tcpPort;

    @ConfigProperty(name = "np4logs.connector.syslog.udp.port")
    int udpPort;

    void onStart(@Observes StartupEvent event, Vertx vertx) {
        // TCP server
        vertx.createNetServer()
            .connectHandler(socket -> {
                RecordParser parser = RecordParser.newDelimited("\n", socket);
                parser.handler(buffer -> {
                    LogPacket packet = parseSyslog5424(buffer);
                    processor.onNext(packet);
                });
            })
            .listen(tcpPort);

        // UDP server
        vertx.createDatagramSocket()
            .listen(udpPort, "0.0.0.0", asyncResult -> {
                if (asyncResult.succeeded()) {
                    asyncResult.result().handler(packet -> {
                        LogPacket lp = parseSyslog5424(packet.data());
                        processor.onNext(lp);
                    });
                }
            });
    }
}
```

**Caractéristiques** :
- Parser RFC 5424 (priority, version, timestamp, hostname, app-name, procid, msgid, structured-data, message).
- Fallback RFC 3164 (« BSD syslog ») pour compatibilité legacy.
- TCP avec délimiteur newline (recommandé pour la fiabilité).
- UDP pour les sources qui ne supportent que ça (équipements réseau).
- TLS sur TCP (RFC 5425) supporté optionnellement.

**Configuration** :
```properties
np4logs.connector.syslog.tcp.enabled=true
np4logs.connector.syslog.tcp.port=6514       # 6514 = TLS, 514 = clair (privilégié = root)
np4logs.connector.syslog.tcp.tls.enabled=true
np4logs.connector.syslog.udp.enabled=true
np4logs.connector.syslog.udp.port=514
np4logs.connector.syslog.fallback-rfc3164=true
```

### 5.6 Stratégie d'extensibilité

Les quatre connecteurs ci-dessus sont **les premiers livrés**. L'architecture étant basée sur l'interface `LogConnector`, ajouter un connecteur supplémentaire (Fluent Forward, S3 polling, fichier tail, JMS, AMQP) consiste à :

1. Implémenter `LogConnector`.
2. Ajouter une dépendance Quarkus appropriée.
3. Configurer via `application.properties`.

Liste des connecteurs envisagés en **V1.x** (post-V1.0) : Fluent Forward, fichiers locaux (tail), webhook entrant signé, S3/Azure Blob/GCS polling, AMQP/RabbitMQ, IBM MQ, JMS générique.


---

## 6. Connecteurs de sortie (sinks)

Les sinks sont symétriques aux connecteurs d'entrée mais avec une différence importante : **ils sont I/O-bound** (HTTP, gRPC, Kafka push) et tournent donc sur des **virtual threads** Loom plutôt que sur les event loops Vert.x du pipeline.

### 6.1 Interface commune

```java
public interface LogSink {
    String name();
    SinkStatus status();
    Uni<Void> send(LogRecord record);
    Uni<Void> sendBatch(List<LogRecord> batch);
    Uni<Void> close();
}
```

Tous les sinks supportent :
- **Envoi unitaire** ou **batch** (le pipeline préfère le batch pour la performance).
- **At-least-once** par défaut (retry sur échec).
- **Backoff exponentiel** sur erreur transitoire.
- **Circuit breaker** (via SmallRye Fault Tolerance) si le sink devient inaccessible.

### 6.2 Sink Microsoft Sentinel

**Implémentation** : Quarkus REST Client Reactive vers le Log Ingestion API.

```java
@RegisterRestClient(configKey = "sentinel-ingestion")
@Path("/dataCollectionRules/{dcrImmutableId}/streams/{streamName}")
public interface SentinelIngestionClient {
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @ClientHeaderParam(name = "Authorization", value = "{getBearerToken}")
    Uni<Void> ingest(
        @PathParam("dcrImmutableId") String dcrId,
        @PathParam("streamName") String stream,
        @QueryParam("api-version") String apiVersion,
        List<LogRecord> records
    );
    default String getBearerToken() { /* via Azure Identity SDK */ }
}
```

**Caractéristiques** :
- Auth : Service Principal Azure AD (rôle `Monitoring Metrics Publisher`).
- Endpoint : Data Collection Endpoint (DCE) régional.
- Format : JSON aligné sur le DCR (transformations KQL appliquées par Azure).
- Batching : lots de 1 Mo max (limite Azure), 100 records max.
- Retry : 3 tentatives avec backoff exponentiel sur 429/5xx.
- Configuration via Azure SDK Quarkus extension.

### 6.3 Sink Google SecOps

**Implémentation** : gRPC client via Google Cloud Java Client.

```java
@ApplicationScoped
public class SecOpsSink implements LogSink {

    @Inject ChronicleClient chronicleClient;

    @Override
    @RunOnVirtualThread
    public Uni<Void> sendBatch(List<LogRecord> batch) {
        ImportEventsRequest request = ImportEventsRequest.newBuilder()
            .setParent("organizations/" + orgId)
            .addAllEvents(toUdmEvents(batch))
            .build();
        return Uni.createFrom().future(chronicleClient.importEvents(request));
    }
}
```

**Caractéristiques** :
- Auth : Google Cloud Service Account.
- API : Chronicle / SecOps `events:import`.
- Format : UDM (Unified Data Model) — mapping automatique depuis le header DSL.
- Batching : 1000 events max par requête.

### 6.4 Sink Kafka

**Implémentation** : Quarkus Reactive Messaging (Smallrye Kafka).

```java
@ApplicationScoped
public class KafkaSink implements LogSink {

    @Inject @Channel("logs-out")
    Emitter<LogRecord> emitter;

    @Override
    public Uni<Void> send(LogRecord record) {
        return Uni.createFrom().completionStage(emitter.send(record));
    }
}
```

**Caractéristiques** :
- Producer idempotent (recommandé pour exactly-once).
- Compression configurable (snappy par défaut).
- Topic et partitionnement configurables (par tenant_id ou clé applicative).
- Format de sérialisation : JSON, CBOR, Avro avec Schema Registry, Protobuf.

### 6.5 Sink fichier local

**Implémentation** : écriture asynchrone via Vert.x AsyncFile, rotation par taille ou par durée.

```properties
np4logs.sink.file.path=/var/log/np4logs/output.log
np4logs.sink.file.format=ndjson           # ndjson | cbor | parquet
np4logs.sink.file.rotation.max-size=100MB
np4logs.sink.file.rotation.max-age=24h
np4logs.sink.file.rotation.compress=gzip
```

**Cas d'usage** :
- Debug et tests.
- Backup local en cas de panne du sink principal.
- Forwarding vers un autre agent (qui lirait en mode tail).

### 6.6 Sink webhook signé

**Implémentation** : Quarkus REST Client avec signature HMAC-SHA-256 ou Ed25519 dans un header.

**Cas d'usage** :
- Alerting immédiat vers SOAR (PagerDuty, Opsgenie, Logic Apps, Cortex XSOAR).
- Intégrations sur mesure.

```properties
np4logs.sink.webhook.url=https://soar.example.com/incidents
np4logs.sink.webhook.signature.algorithm=ed25519
np4logs.sink.webhook.signature.private-key-path=/etc/np4logs/webhook-signing.key
```

### 6.7 Sink OTLP (relay)

**Implémentation** : Quarkus OpenTelemetry exporter, pour relayer vers un autre agent NP4Logs ou un OpenTelemetry Collector.

**Cas d'usage** :
- Fédération de pipelines (un agent edge → un agent agrégateur).
- Migration progressive depuis/vers un OTel Collector existant.

### 6.8 Configuration multi-sinks

Une règle DSL peut envoyer un log à **plusieurs sinks simultanément** via l'action `mirror` :

```text
action raise_brute_force(log: AuthLog) {
  emit alert {
    severity: high;
    title: "Brute-force réussi";
  };
  mirror to sink "sentinel";
  mirror to sink "secops";
  mirror to sink "incident_realtime";  // webhook
}
```

L'agent envoie en parallèle aux trois sinks. Si l'un échoue, le log est retenté (selon la politique du sink) sans bloquer les autres.

---

## 7. Pipeline d'exécution interne

### 7.1 Cheminement type d'un log dans l'agent (chronologie)

```
T0      Log arrive sur connecteur (REST/Kafka/OTLP/Syslog)
T0+200µs Connecteur produit un LogPacket (raw bytes + format)
         Packet émis sur Multi<LogPacket> (Mutiny)
T0+400µs Encapsulator parse selon le format détecté
         (Jackson Streaming pour JSON, parser custom pour Syslog, etc.)
T0+600µs Allocation depuis object pool (record AuthLog)
         logId généré, ingestedAt noté
T0+800µs Parser DSL applique le header (ex. AuthLog : ocsf.authentication)
         Validation des types, rejet si non conforme
T0+1ms   Routing vers event loop Vert.x selon hash(srcIp)
         (clé du register principal)
T0+1.2ms MAT pipeline : appel à CompiledRule.evaluate(ctx)
         - Bytecode JVM compilé par ByteBuddy
         - JIT-compilé après warmup → vitesse native
         - Match exact, register update, sequence append
T0+2ms   Si pattern matché : action raise_brute_force()
         - emit alert (LogContext.alerts.add)
         - mirror to sink "incident_realtime"
T0+3ms   Deparser construit le _trail INT-log (Jackson CBOR)
         Sérialise le record final
T0+4ms   Sink multiplexer dispatche vers sinks configurés
         Workers virtual threads (Loom) — non bloquant pour le pipeline
T0+250ms Logs visibles dans Sentinel (Log Ingestion API latency)
T0+200ms Logs visibles dans SecOps (UDM ingest latency)
T0+5ms   Webhook SOAR appelé pour l'alerte sub-seconde
```

### 7.2 Garanties d'ordre

- **Logs partageant la même clé de register** : traités en série par le même event loop. Garantit la cohérence des registers.
- **Logs de clés différentes** : traités en parallèle sur event loops distincts. Ordre global non garanti (et non utile).
- **Sinks** : envoi parallèle, ordre par destination préservé via FIFO queues internes.

### 7.3 Backpressure

L'agent gère la backpressure de bout en bout via Mutiny et Vert.x :

- File d'entrée bornée par connecteur (par défaut 100 000 LogPackets).
- En cas de saturation :
  - REST → HTTP 429 retourné au producteur.
  - Kafka → pause de la consommation (le consumer group lag augmente, alertable).
  - OTLP → status `RESOURCE_EXHAUSTED` retourné.
  - Syslog UDP → drop avec compteur `np4logs.dropped.udp.backpressure` incrémenté (pas de backpressure UDP).
  - Syslog TCP → ralentissement de la lecture du socket.

L'agent peut aussi appliquer un **échantillonnage adaptatif** piloté par règle DSL (« en cas de débit > X, drop les logs de sévérité < N »).

### 7.4 Gestion des erreurs dans le pipeline

| Type d'erreur | Comportement |
|---|---|
| Parsing échoué (JSON malformé) | Log envoyé vers `dead_letter_sink` configurable, métrique `np4logs.parse.errors` |
| Header DSL ne matche pas | Log routé selon `table_miss` (drop / forward / escalate) |
| Sink échoue temporairement | Retry avec backoff exponentiel ; après N échecs, circuit breaker ouvert |
| Sink échoue durablement | Logs accumulés dans buffer disque (option), alerting opérateur |
| Compilation de règle échoue | Règle rejetée, ancienne version reste active, log d'erreur émis |
| Bytecode généré crash en exécution | Règle isolée et désactivée automatiquement, logs envoyés en table-miss |


---

## 8. Mode opératoire — standalone vs piloté

L'agent supporte un **mode hybride** : il démarre toujours avec une configuration locale (fichier de règles), et peut **optionnellement** se connecter à un contrôleur central qui prend la main pour la gestion dynamique des règles.

### 8.1 Cycle de vie de l'agent

```
┌────────────────────────────────────────────────────────────┐
│  1. STARTUP                                                │
│     • Lecture application.properties                       │
│     • Chargement du fichier de règles initial (rules.lp)   │
│     • Compilation locale via le compilateur embarqué       │
│     • Activation des connecteurs configurés                │
│     • Activation des sinks configurés                      │
│     ► État : RUNNING (mode standalone)                     │
└────────────────────────────────────────────────────────────┘
                          │
                          ▼
┌────────────────────────────────────────────────────────────┐
│  2. CONTROLLER DISCOVERY (optionnel, V2 actif)             │
│     • Si controller.endpoint configuré :                   │
│       - Tentative de connexion gRPC (mTLS)                 │
│       - Hello + capabilities exchange                      │
│       - Si succès : passage en mode piloté                 │
│     • Sinon : reste en mode standalone                     │
└────────────────────────────────────────────────────────────┘
                          │
                          ▼
┌────────────────────────────────────────────────────────────┐
│  3. RUNNING                                                │
│     Mode standalone :                                      │
│     • File watcher sur rules.lp → hot reload               │
│     • Aucune communication réseau de contrôle              │
│                                                            │
│     Mode piloté :                                          │
│     • Stream gRPC bidirectionnel avec le contrôleur        │
│     • Réception de RuleAdd, RuleRemove, RuleModify         │
│     • Émission de RuleExpired, EscalateLog, métriques      │
│     • Heartbeat toutes les 30s                             │
│     • Sur perte de connexion : retry avec backoff          │
│       Pendant la coupure : règles déjà chargées actives    │
└────────────────────────────────────────────────────────────┘
                          │
                          ▼
┌────────────────────────────────────────────────────────────┐
│  4. SHUTDOWN                                               │
│     • Drain des connecteurs (laisser finir les en-cours)   │
│     • Flush des buffers vers les sinks                     │
│     • Notification au contrôleur (Bye message)             │
│     • Arrêt propre                                         │
└────────────────────────────────────────────────────────────┘
```

### 8.2 Mode standalone — détails

**Configuration minimale** :

```yaml
# application.yaml
np4logs:
  agent:
    mode: standalone
    rules-file: /etc/np4logs/rules.lp
    rules-watch: true                    # hot reload sur modification
  connector:
    rest:
      enabled: true
      port: 8443
  sink:
    sentinel:
      enabled: true
      tenant-id: "..."
      dcr-id: "..."
```

**Hot reload** : l'agent watch le fichier `rules.lp` via Java NIO `WatchService`. À chaque modification :
1. Validation du nouveau fichier (parser + analyseur statique).
2. Si valide : compilation et swap atomique du `RuleSet` actif.
3. Si invalide : ancien `RuleSet` reste actif, log d'erreur émis.

**Résilience** : aucune dépendance réseau de contrôle. L'agent peut tourner indéfiniment sans connectivité externe (à condition que les sinks restent atteignables).

### 8.3 Mode piloté — détails (V2)

Le mode piloté implémente fidèlement la sémantique OpenFlow.

**Protocol gRPC** :

```protobuf
service AgentControl {
  // Hello : agent → controller, capabilities exchange
  rpc Hello(AgentHello) returns (ControllerHello);

  // Stream principal : règles, status, heartbeats
  rpc Channel(stream AgentMessage) returns (stream ControllerMessage);
}

message ControllerMessage {
  oneof type {
    RuleAdd rule_add = 1;
    RuleRemove rule_remove = 2;
    RuleModify rule_modify = 3;
    QueryRequest query = 4;          // controller demande info à l'agent
    InjectLog inject_log = 5;        // controller injecte un log de test
  }
}

message AgentMessage {
  oneof type {
    RuleAck rule_ack = 1;
    RuleExpired rule_expired = 2;    // notification d'expiration
    EscalateLog escalate = 3;        // packet_in OpenFlow style
    QueryResponse query_response = 4;
    Heartbeat heartbeat = 5;
    ConnectorStatus connector_status = 6;
    Bye bye = 7;                     // shutdown propre
  }
}
```

**Démarrage en mode piloté** :

```yaml
np4logs:
  agent:
    mode: hybrid
    rules-file: /etc/np4logs/rules.lp    # règles initiales (fallback)
    controller:
      endpoint: controller.np4logs.example.com:8443
      tls:
        enabled: true
        client-cert: /etc/np4logs/agent.crt
        client-key: /etc/np4logs/agent.key
        ca-cert: /etc/np4logs/ca.crt
      reconnect:
        initial-delay: 1s
        max-delay: 60s
        multiplier: 2
```

**Sémantique du fallback** :

- Au démarrage : l'agent charge ses règles locales et démarre le pipeline.
- En parallèle, il tente la connexion au contrôleur.
- Si connexion réussie : le contrôleur peut **remplacer**, **compléter** ou **modifier** le `RuleSet` local.
- Si connexion perdue après acquisition : les règles déjà chargées **restent actives** (mode dégradé OpenFlow).
- Si reconnexion : resync avec le contrôleur (delta des règles).

**Atomicité des updates** :

L'ajout/retrait d'une règle est atomique au niveau du `RuleSet` (swap d'une `Arc<RuleSet>` immuable, équivalent d'un `AtomicReference` en Java). Aucun log n'est traité avec un mix d'anciennes et nouvelles règles.

### 8.4 Comparaison des trois sous-modes

| Caractéristique | Standalone strict | Hybride (recommandé) | Piloté strict |
|---|---|---|---|
| Démarre sans contrôleur | ✅ | ✅ | ❌ (fail si contrôleur down) |
| Hot reload depuis fichier | ✅ | ✅ | ❌ |
| Hot reload depuis contrôleur | ❌ | ✅ | ✅ |
| Mode dégradé sur perte contrôleur | N/A | ✅ règles actives | ❌ refuse de continuer |
| Cas d'usage typique | Edge isolé, IoT, déploiement minimaliste | Production standard | Multi-tenant SaaS strict |

L'agent V1 supporte les **trois sous-modes** via la config `np4logs.agent.mode = standalone | hybrid | strict-controller`.

---

## 9. Configuration de l'agent

### 9.1 Fichier de configuration principal

L'agent utilise le système de configuration unifié de Quarkus (MicroProfile Config), avec support YAML, properties, variables d'environnement et secrets.

**Exemple complet `application.yaml`** :

```yaml
quarkus:
  http:
    port: 8443
    ssl:
      certificate:
        files: /etc/np4logs/server.crt
        key-files: /etc/np4logs/server.key
  grpc:
    server:
      port: 4317

np4logs:
  agent:
    mode: hybrid
    node-id: ${HOSTNAME}              # identifiant unique de l'agent
    rules-file: /etc/np4logs/rules.lp
    rules-watch: true

    controller:
      endpoint: controller.example.com:8443
      tls:
        enabled: true
        client-cert: /etc/np4logs/agent.crt
        client-key: /etc/np4logs/agent.key
        ca-cert: /etc/np4logs/ca.crt
      heartbeat-interval: 30s

  connector:
    rest:
      enabled: true
      path: /v1/logs
      auth:
        mode: mtls

    kafka:
      enabled: true
      topic: raw-logs
      group-id: np4logs-agent

    otlp:
      grpc:
        enabled: true
        port: 4317
      http:
        enabled: true
        path: /v1/logs

    syslog:
      tcp:
        enabled: true
        port: 6514
        tls: true
      udp:
        enabled: true
        port: 514

  sink:
    sentinel:
      enabled: true
      tenant-id: ${SENTINEL_TENANT_ID}
      dcr-id: ${SENTINEL_DCR_ID}
      stream-name: Custom-NP4Logs_CL
      auth:
        client-id: ${AZURE_CLIENT_ID}
        client-secret: ${AZURE_CLIENT_SECRET}

    secops:
      enabled: true
      org-id: ${SECOPS_ORG_ID}
      service-account-key: /etc/np4logs/secops-sa.json

    file:
      enabled: false

  pipeline:
    workers: ${CPU_COUNT:auto}        # nombre d'event loops
    queue-size: 100000

  observability:
    metrics:
      otlp-endpoint: http://otel-collector:4318
    tracing:
      otlp-endpoint: http://jaeger:4318
    logs:
      level: INFO
      format: json
```

### 9.2 Profils Quarkus

L'agent supporte les profils Quarkus standard (`dev`, `test`, `prod`) plus des profils spécifiques :

- `application-dev.yaml` : log level DEBUG, sinks fichier, pas de sécurité forte.
- `application-prod.yaml` : log level INFO, sinks Sentinel/SecOps, mTLS partout.
- `application-edge.yaml` : profil pour déploiement edge (mémoire limitée).

### 9.3 Secrets management

L'agent supporte plusieurs backends de secrets :
- Variables d'environnement (par défaut).
- Fichiers montés (Kubernetes Secrets via volumes).
- HashiCorp Vault via `quarkus-vault` extension.
- Azure Key Vault via Azure SDK.
- AWS Secrets Manager via AWS SDK.

```yaml
quarkus:
  vault:
    url: https://vault.example.com:8200
    authentication:
      kubernetes:
        role: np4logs-agent
```

### 9.4 Règles dynamiques sans redémarrage

Sans contrôleur, le hot reload du fichier `rules.lp` permet de modifier les règles sans redémarrer l'agent. Workflow type :

```bash
# Edit rules locally
vim /etc/np4logs/rules.lp

# Validate before deploy
np4logs-cli validate /etc/np4logs/rules.lp

# Deploy (just write the file, the agent picks it up)
cp /tmp/rules.lp /etc/np4logs/rules.lp

# Watch the metric
curl http://localhost:9090/metrics | grep np4logs_active_rules
```


---

## 10. Sécurité de l'agent isolé

L'agent doit être **sûr en standalone** sans s'appuyer sur une infrastructure SaaS centralisée. Cette section détaille les mécanismes spécifiques.

### 10.1 Authentification des connecteurs entrants

Chaque connecteur d'entrée supporte plusieurs modes d'authentification :

| Connecteur | Modes supportés |
|---|---|
| REST | mTLS, API key, OIDC bearer token, signed payload (HMAC) |
| Kafka | SASL_SSL (SCRAM, PLAIN), mTLS |
| OTLP gRPC | mTLS |
| OTLP HTTP | mTLS, OIDC bearer token |
| Syslog TCP | TLS RFC 5425 (sans auth client) ou mTLS |
| Syslog UDP | Aucune auth (limite intrinsèque UDP) — restreindre par network policy |

### 10.2 Signature des règles à charger

Pour qu'un agent accepte une règle (depuis fichier ou contrôleur), elle **doit être signée**. L'agent vérifie la signature avant compilation.

**Sources de signatures supportées** :

- **GPG** : signature détachée par l'auteur de la règle (compatible workflow Git signé).
- **Cosign / Sigstore** : signature transparente avec attestation publique.
- **Ed25519** : clé publique configurée localement, signature inline dans le fichier.

```yaml
np4logs:
  agent:
    rules-signature:
      mode: required                  # required | optional | disabled
      verifiers:
        - type: gpg
          public-key: /etc/np4logs/keys/team.gpg
        - type: ed25519
          public-key: /etc/np4logs/keys/controller.pub
```

Si la signature ne valide pas : la règle est rejetée, ancienne version reste active, alerte émise.

### 10.3 Chiffrement at-rest

L'agent chiffre les éléments suivants :

| Élément | Chiffrement | Justification |
|---|---|---|
| Fichier de règles | Optionnel (config) | Les règles peuvent contenir des secrets (signing keys, API keys) |
| Buffer disque (sinks en panne) | AES-256-GCM | Logs en attente d'envoi peuvent être sensibles |
| Trail INT-log persisté localement | AES-256-GCM | Conformité RGPD/NIS2 |
| Snapshot des registers (warm restart) | AES-256-GCM | Peut contenir des données utilisateur |

Clés gérées via Vault, Key Vault, ou fichier local protégé selon la config.

### 10.4 Hardening

- **Capabilities Linux minimales** : pas besoin de `CAP_SYS_ADMIN`. Pour Syslog port 514 (privilégié), utiliser `CAP_NET_BIND_SERVICE` ou redirection iptables.
- **Read-only filesystem** : l'agent peut tourner avec un FS root en read-only sauf `/var/log/np4logs`, `/etc/np4logs` (rules), `/run/np4logs` (sockets).
- **Pas d'accès réseau sortant non listé** : config `egress allowlist` (Sentinel endpoint, SecOps endpoint, contrôleur, NTP).
- **User non-root** : l'image Docker tourne en UID 1001 par défaut.
- **No-shell image** : image distroless ou UBI micro sans shell.

### 10.5 Audit local

Même sans contrôleur central, l'agent maintient un **audit log local** des opérations sensibles :

- Chargement/déchargement de règle.
- Échec de signature.
- Connexion/déconnexion contrôleur.
- Erreurs de sink dépassant le seuil.
- Modifications de configuration.

Format JSONL append-only, avec hash chaining (chaque entrée référence le hash de la précédente). Stockage : `/var/log/np4logs/audit.jsonl`.

Cet audit local est lui-même envoyable en sink (vers SIEM, centralisation, etc.).

---

## 11. Observabilité

### 11.1 Métriques exposées

L'agent expose ses métriques via Micrometer + OTLP exporter. Endpoint Prometheus disponible sur `/q/metrics` (Quarkus standard).

**Métriques principales** :

```
# Pipeline
np4logs.input.total{connector, source}                    counter
np4logs.processed.total{rule_id, action}                  counter
np4logs.dropped.total{reason}                             counter
np4logs.latency.duration{stage}                           timer (p50, p95, p99)
np4logs.register.size{name}                               gauge
np4logs.register.evictions{name}                          counter
np4logs.active.rules                                      gauge
np4logs.table.miss{table}                                 counter
np4logs.sequence.active{seq_id}                           gauge

# Connecteurs (un set par connecteur)
np4logs.connector.rest.requests{status}                   counter
np4logs.connector.kafka.lag                               gauge
np4logs.connector.otlp.received{protocol}                 counter
np4logs.connector.syslog.received{protocol}               counter

# Sinks
np4logs.sink.send{sink, status}                           counter
np4logs.sink.latency{sink}                                timer
np4logs.sink.batch.size{sink}                             histogram
np4logs.sink.circuit-breaker{sink}                        gauge

# Contrôleur (mode hybride)
np4logs.controller.connected                              gauge (0 ou 1)
np4logs.controller.heartbeats.sent                        counter
np4logs.controller.rule.updates.received                  counter
np4logs.controller.escalations.sent                       counter

# JVM (composants HotSpot internes - cf. Quarkus dev mode)
# En natif, métriques système classiques
```

### 11.2 Logs internes structurés

Tous les événements de gestion sont émis sous forme de logs JSON structurés via JBoss Logging.

```json
{
  "ts": "2026-04-29T10:23:45.123Z",
  "level": "INFO",
  "logger": "io.np4logs.agent.ruleloader",
  "msg": "Rule deployed",
  "context": {
    "rule_id": "auth-001-bruteforce",
    "rule_version": "1.2.0",
    "node_id": "agent-eu-west-1",
    "actor": "controller://controller.example.com",
    "compilation_ms": 145
  }
}
```

L'agent peut s'**ingérer lui-même** comme dogfood : envoyer ses propres logs via un sink configuré (vers le SIEM client, ou vers un agent central).

### 11.3 Traces

- Chaque log peut être tracé via `meta.logId`.
- Chaque étape du pipeline est une span OpenTelemetry.
- Export OTLP vers Jaeger / Tempo / Grafana Tempo.
- Préservation des trace contexts entrants (W3C `traceparent`).

### 11.4 Healthchecks

Endpoints standards Quarkus :
- `/q/health` : agrège tout.
- `/q/health/live` : l'agent est vivant.
- `/q/health/ready` : l'agent est prêt à recevoir des logs (connecteurs UP, sinks healthy).
- `/q/health/started` : démarrage terminé (règles chargées, contrôleur connecté si configuré).

### 11.5 Dashboards Grafana

Le projet fournit **trois dashboards** prêts à l'emploi :

1. **Operations** : débit, latence, erreurs, état des connecteurs et sinks.
2. **Rules** : top des règles déclenchées, table-miss, sequences actives.
3. **JVM/Native** : mémoire, GC (en JVM), uptime, threads.

Format : JSON Grafana exportable, importable via API Grafana.

---

## 12. Déploiement

### 12.1 Format de distribution

L'agent est distribué sous **5 formats** :

| Format | Description | Cas d'usage |
|---|---|---|
| **Binaire natif Linux x86_64** | Single file ~80 Mo | Bare metal, VM, debug |
| **Binaire natif Linux ARM64** | Single file ~80 Mo | Raspberry Pi, ARM servers, AWS Graviton |
| **Binaire JVM** (jar + run-script) | Pour debug ou environnements sans GraalVM | Dev, debug avancé |
| **Image Docker (multi-arch)** | Image `ghcr.io/np4logs/agent:vX.Y.Z` | Production K8s, Docker Compose |
| **Helm chart** | Chart `np4logs/agent` | Déploiement K8s déclaratif |

### 12.2 Image Docker

Multi-stage build avec image native finale très compacte :

```dockerfile
FROM quay.io/quarkus/ubi-quarkus-mandrel-builder-image:23.1-java21 AS build
WORKDIR /code
COPY --chown=quarkus:quarkus mvnw .
COPY --chown=quarkus:quarkus .mvn .mvn
COPY --chown=quarkus:quarkus pom.xml .
RUN ./mvnw -B dependency:go-offline
COPY --chown=quarkus:quarkus src src
RUN ./mvnw -B package -Pnative

FROM registry.access.redhat.com/ubi9/ubi-micro:9.4
WORKDIR /work/
COPY --from=build /code/target/*-runner /work/agent
EXPOSE 8443 4317 4318 6514 514/udp 9090
USER 1001
CMD ["./agent", "-Dquarkus.http.host=0.0.0.0"]
```

Image finale : ~120 Mo (UBI micro + binaire natif).

### 12.3 Déploiement Kubernetes

**Pattern recommandé : DaemonSet** (un agent par nœud K8s) pour les déploiements bord de réseau, ou **Deployment** classique scale-out pour les déploiements centralisés.

**Helm chart** (extrait `values.yaml`) :

```yaml
agent:
  mode: hybrid
  replicas: 3                       # Deployment

  image:
    repository: ghcr.io/np4logs/agent
    tag: 1.0.0

  resources:
    requests:
      cpu: 1
      memory: 512Mi
    limits:
      cpu: 4
      memory: 2Gi

  rules:
    fromConfigMap: np4logs-rules    # règles montées via ConfigMap

  controller:
    enabled: false                  # standalone par défaut

  connectors:
    rest:
      enabled: true
      service:
        type: ClusterIP
        port: 8443
    kafka:
      enabled: true
      bootstrapServers: kafka.kafka.svc.cluster.local:9093
    otlp:
      enabled: true
    syslog:
      enabled: true
      service:
        type: LoadBalancer
        ports:
          tcp: 6514
          udp: 514

  sinks:
    sentinel:
      enabled: true
      secretRef: sentinel-credentials
    secops:
      enabled: true
      secretRef: secops-credentials

  observability:
    metrics:
      enabled: true
      serviceMonitor: true          # Prometheus Operator
    tracing:
      enabled: true
      otlpEndpoint: http://jaeger-collector:4318
```

### 12.4 Déploiement Docker Compose

Pour les déploiements simples ou la démo :

```yaml
version: "3.8"
services:
  np4logs-agent:
    image: ghcr.io/np4logs/agent:1.0.0
    ports:
      - "8443:8443"      # REST
      - "4317:4317"      # OTLP gRPC
      - "4318:4318"      # OTLP HTTP
      - "6514:6514"      # Syslog TCP
      - "514:514/udp"    # Syslog UDP
    volumes:
      - ./rules.lp:/etc/np4logs/rules.lp:ro
      - ./application.yaml:/etc/np4logs/application.yaml:ro
      - ./tls:/etc/np4logs/tls:ro
    environment:
      - SENTINEL_TENANT_ID=...
      - AZURE_CLIENT_ID=...
      - AZURE_CLIENT_SECRET=...
    restart: unless-stopped
```

### 12.5 Topologies de déploiement recommandées

| Topologie | Description | Cas d'usage |
|---|---|---|
| **Edge** | Un agent par site (datacenter, succursale) | Pré-traitement local, réduction bande passante vers le SIEM cloud |
| **Per-node** (DaemonSet) | Un agent sur chaque nœud K8s | Logs des pods consolidés localement avant envoi |
| **Sidecar** | Un agent sidecar par application critique | Latence minimale, isolation par app |
| **Centralized** | Pool d'agents derrière LoadBalancer | Volume très élevé, scale-out horizontal |
| **Federated** | Agents edge → agents agrégateurs → SIEM | Multi-région, multi-cloud |


---

## 13. Cas d'usage typiques

### 13.1 « Sentinel cost reducer » (réduction coût SIEM)

**Contexte** : un client utilise Microsoft Sentinel et est facturé à l'octet ingéré. 80 % des logs sont du bruit (healthchecks, debug, événements répétitifs).

**Solution** : déploiement d'un agent NP4Logs entre les sources et Sentinel. Règles DSL pour :
- Drop des healthchecks répétés (agrégation par compteur).
- Drop des debug logs sauf si précédés d'une erreur.
- Compression / déduplication des événements similaires.

**Résultat** : 70-80 % de réduction du volume Sentinel, économies directes sur la facture Azure.

### 13.2 « Sub-second alerter » (détection sub-seconde)

**Contexte** : un SOC veut détecter les exfiltrations de tokens en moins d'une seconde, mais Sentinel (latence 2-5 min) et SecOps (latence ~1 min) sont trop lents.

**Solution** : agent NP4Logs sur le chemin des logs d'authentification, règle DSL avec `sequence` qui détecte le pattern en sub-seconde, action `emit alert` qui pousse directement vers le SOAR via webhook signé.

**Résultat** : alerte en moins de 500 ms, action de remédiation possible avant que l'attaquant n'utilise le token.

### 13.3 « RGPD enforcer » (anonymisation systématique)

**Contexte** : DPO doit garantir que les emails et IPs précises ne sortent jamais de l'UE, y compris pour le traitement par les SIEM cloud.

**Solution** : agent déployé en EU, règle DSL avec policy globale qui hash les emails et tronque les IPs avant tout sink externe. Vérification statique par le compilateur : aucun champ `@pii` ne peut atteindre un sink externe sans transformation.

**Résultat** : conformité RGPD by design, preuve via le trail INT-log de chaque transformation appliquée.

### 13.4 « Multi-SIEM portability » (compilateur seul)

**Contexte** : équipe de détection veut porter ses règles entre Sentinel et SecOps sans réécrire en KQL et YARA-L deux fois.

**Solution** : agent en mode `compiler-only`. Les règles DSL sont compilées vers KQL/DCR Sentinel et YARA-L SecOps. L'agent ne traite pas les logs ; il ne fait que produire et déployer les règles natives sur les deux SIEM.

**Résultat** : une équipe maintient un seul code base, déploie sur deux SIEM simultanément, vérifie automatiquement l'équivalence sémantique.

### 13.5 « Federated edge » (agents fédérés)

**Contexte** : entreprise multi-sites avec des contraintes de souveraineté locale et un SIEM central cloud.

**Solution** : agent NP4Logs par site qui pré-traite les logs (anonymisation, agrégation, drop selon politique locale), puis envoie le résultat à un agent central qui consolide et envoie au SIEM.

**Résultat** : conformité locale garantie, optimisation bande passante, résilience (un site peut continuer à fonctionner si la connexion centrale tombe).

### 13.6 « Sigma migrator » (migration depuis Sigma)

**Contexte** : équipe utilise actuellement des règles Sigma déployées sur plusieurs SIEM via pySigma. Elle veut moderniser vers le DSL NP4Logs.

**Solution** : importateur Sigma intégré à l'agent. Les règles Sigma sont converties en DSL, validées, déployées via l'agent. Migration progressive règle par règle.

**Résultat** : pas de big bang, montée en compétence DSL progressive, valeur ajoutée immédiate sur les règles converties (statefulness, sequences riches, sub-seconde possible).

---

## 14. Critères d'acceptation V1

### 14.1 Critères fonctionnels

- [ ] Les 6 cas d'usage prioritaires (§ 13) sont opérationnels en pré-production.
- [ ] Les 4 connecteurs d'entrée (REST, Kafka, OTLP, Syslog) fonctionnent et sont documentés.
- [ ] Les 6 sinks (Sentinel, SecOps, Kafka, file, webhook, OTLP) fonctionnent.
- [ ] Le hot reload depuis fichier fonctionne sans interruption de service.
- [ ] Le mode hybride (fallback fichier puis contrôleur) fonctionne quand le contrôleur V2 est disponible (test stub).
- [ ] La compilation DSL → bytecode JVM + Sentinel + SecOps fonctionne pour la suite de règles de référence.
- [ ] L'importateur Sigma traite avec succès au moins 90 % des règles SigmaHQ « stable ».
- [ ] Le trail INT-log est complet sur 100 % des logs sortants.
- [ ] Les invariants RGPD sont vérifiés statiquement.

### 14.2 Critères de performance

- [ ] L'agent atteint ≥ 30 000 logs/s/instance sur le scenario de référence.
- [ ] Latence p95 traversée pipeline ≤ 80 ms.
- [ ] Latence détection sub-seconde ≤ 500 ms p95.
- [ ] Démarrage de l'agent ≤ 200 ms (binaire natif).
- [ ] Empreinte mémoire ≤ 1 Go en charge nominale.

### 14.3 Critères de qualité

- [ ] Couverture de tests unitaires ≥ 80 % sur le compilateur, parser, MAT.
- [ ] Tests property-based (jqwik) sur les invariants formels.
- [ ] Tests d'intégration Quarkus (Testcontainers) couvrant tous les connecteurs et sinks.
- [ ] Suite de tests de référence sur datasets HDFS, BGL, OpenStack.
- [ ] Image native testée via `@QuarkusIntegrationTest` (composants critiques).

### 14.4 Critères OSS

- [ ] Repo public sur GitHub avec README, CONTRIBUTING, CODE_OF_CONDUCT, SECURITY.
- [ ] CLA en place via CLA Assistant.
- [ ] Pipeline CI public sur GitHub Actions.
- [ ] SBOM publié à chaque release (CycloneDX).
- [ ] Documentation officielle (Docusaurus) en ligne.
- [ ] Release v1.0.0 publié sous AGPLv3 sur Maven Central + GitHub Releases + ghcr.io.
- [ ] Slack ou Discord public actif avec premiers utilisateurs.

### 14.5 Critères de documentation

- [ ] Guide « Démarrage en 10 minutes » (Docker Compose, fichier de règles d'exemple).
- [ ] Référence du DSL complète.
- [ ] Tutoriel pas-à-pas : « Ma première règle brute-force ».
- [ ] Tutoriel : « Migration depuis Sigma ».
- [ ] Tutoriel : « Déploiement Kubernetes en production ».
- [ ] Référence de tous les connecteurs avec exemples de configuration.
- [ ] Guide de l'opérateur (monitoring, troubleshooting, capacity planning).

---

## 15. Roadmap et évolutions vers V2

### 15.1 Roadmap par version

| Version | Périmètre | Durée indicative |
|---|---|---|
| **V0.1 — Prototype interne** | DSL minimal, 1 connecteur (REST), 1 sink (file), runtime mono-thread | 2-3 mois |
| **V0.5 — Alpha publique** | DSL complet, 2 connecteurs (REST + OTLP), 3 sinks (Sentinel + file + Kafka), mode standalone seulement, pas de contrôleur | 3-4 mois |
| **V1.0 — Première release stable** | Tout le périmètre de cette spec : 4 connecteurs, 6 sinks, mode hybride, importateur Sigma, binaire natif, Helm chart | 6-9 mois |
| **V1.x — Itérations** | Connecteurs additionnels (Fluent Forward, JMS, S3, files), plus de règles communautaires, optimisations performance | 6-12 mois post V1.0 |
| **V2 — Plateforme SaaS** | Control plane central, multi-tenant, console web, audit centralisé, conformité par tenant — cf. SF-NP4Logs-v2.0 et ST-NP4Logs-v3.0-java | 12-18 mois post V1.0 |
| **V3 — Sidecar eBPF** | Stratégie A : programmes eBPF C/Rust, sidecar Rust/Go (ADR-018), backend de compilation eBPF | aligné thèse, post V2 |

### 15.2 Que faut-il pour passer de V1 à V2

L'agent V1 est conçu pour être **forward-compatible** avec le control plane V2 qui sera développé ensuite. Pour passer de V1 à V2, il faudra :

**Côté agent (V1.x)** :
- Stabiliser le protocole gRPC AgentControl (`controlplane.proto`).
- Ajouter le support multi-tenant côté agent (header `tenant-id` sur les logs).
- Tests d'interop avec le control plane V2.

**Côté control plane (V2 nouveau)** :
- Implémenter le contrôleur Quarkus avec Atomix Raft.
- Console web (Quinoa + Next.js).
- Catalogue PostgreSQL + Hibernate Multi-Tenancy.
- Test runner d'équivalence cross-cibles.
- RBAC OpenFGA.
- Audit log centralisé.
- Module de facturation.

**Compatibilité** : un agent V1 reste utilisable sans control plane V2 ; un agent V1 connecté à un contrôleur V2 fonctionne en mode piloté.

### 15.3 Ce que l'agent V1 prépare implicitement

Plusieurs choix d'architecture V1 facilitent la transition vers V2 :

- **Quarkus partout** : la stack du control plane V2 sera la même que celle de l'agent V1. Pas de réapprentissage.
- **Compilateur embarqué** : peut être extrait en composant standalone réutilisable par le control plane V2.
- **gRPC AgentControl** : le protocole est défini dès V1, le control plane V2 l'implémente côté serveur.
- **Métriques OTLP standard** : compatibles avec n'importe quelle plateforme d'observabilité, pas de couplage à un système propriétaire.
- **Multi-cibles** : les backends Sentinel et SecOps existent déjà côté agent ; le control plane V2 les réutilise.

---

## Annexe A — Différences avec la spec ST-NP4Logs-v3.0 (plateforme complète)

Pour mémoire, ce que la **spec agent V1** retire ou simplifie par rapport à la spec plateforme complète :

| Aspect | Plateforme complète (ST-v3) | Agent V1 |
|---|---|---|
| Control plane | Atomix Raft (3 nœuds) | Absent (V2) ; agent peut se connecter à un futur contrôleur |
| Multi-tenant | Hibernate Multi-Tenancy, isolation forte | Absent (mono-tenant) |
| Console web | Quinoa + Next.js | Absente (V2) |
| RBAC | OpenFGA | Absent (V2) |
| Audit centralisé | PostgreSQL + S3, hash-chained | Audit local seul (JSONL append-only) |
| Catalogue de règles | PostgreSQL versionné | Fichier local |
| Test runner d'équivalence | Sandboxes Sentinel + SecOps automatisées | Test runner manuel via CLI |
| Importateur Sigma | Synchronisation continue avec SigmaHQ | Importateur one-shot via CLI |
| IDE | Extension VS Code | Extension VS Code reste utilisable mais hors agent |
| Conformité multi-tenant | RGPD/NIS2/HIPAA par tenant | Conformité au niveau de l'instance entière |
| Modèle de distribution | SaaS commercial + OSS | OSS seul (V1) |

L'agent V1 représente environ **40 %** du périmètre de la plateforme complète, mais **80 %** de la valeur immédiate pour l'utilisateur final.

---

## Annexe B — Bibliographie et références

- **OpenFlow Switch Specification 1.5.1** — Open Networking Foundation, 2015.
- **Bosshart P. et al. (2014)** — *P4: Programming Protocol-Independent Packet Processors*, ACM SIGCOMM CCR 44(3).
- **BMv2 (Behavioral Model version 2)** — switch software de référence pour P4, P4 Language Consortium.
- **Kohler T. et al. (2018)** — *P4CEP: Towards In-Network Complex Event Processing*, NetCompute@SIGCOMM.
- **McKeown N. et al. (2008)** — *OpenFlow: Enabling Innovation in Campus Networks*, ACM SIGCOMM CCR 38(2).
- **Quarkus 3.x documentation** — quarkus.io/guides
- **OpenTelemetry Logs Data Model** — opentelemetry.io/docs/specs/otel/logs
- **OCSF v1.3+** — schema.ocsf.io
- **Sigma project** — sigmahq.io
- **RFC 5424** — The Syslog Protocol
- **RFC 5425** — Transport Layer Security (TLS) Transport Mapping for Syslog
