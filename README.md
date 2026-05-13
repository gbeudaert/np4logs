# NP4Logs

NP4Logs (Networks Protocols for Logs) est un PoC né d'une réflexion personnelle sur le traitement des logs. Ce n'est pas une solution prête pour la production : c'est l'exploration en code d'une idée simple — **et si on traitait les logs exactement comme des paquets réseau ?**

---

## À qui s'adresse NP4Logs ?

**Si vous connaissez les SIEM**, pensez à NP4Logs comme un *switch de logs programmable* : vous écrivez des règles de traitement une fois, et le compilateur les déploie sur Sentinel, SecOps, ou en natif sur un agent autonome.

Les SIEM du marché (Sentinel, Splunk, Elastic, SecOps) fonctionnent tous sur le même paradigme : ingérer massivement, indexer, interroger *après coup*. Ça marche bien pour le forensique et le hunting, mais ça génère les mêmes frictions partout — des coûts d'ingestion qui explosent avec le volume, une latence qui se compte en minutes entre la production d'un log et la détection d'un incident, des règles qui se contredisent silencieusement, et un format propriétaire par plateforme qui rend chaque migration douloureuse. NP4Logs est une tentative de s'attaquer à ces frictions en empruntant les modèles du monde réseau.

---

## L'idée

Un log structuré ressemble à un paquet réseau : un en-tête typé (source, timestamp, sévérité), un payload, une chaîne de traitement. Les architectures SDN ont résolu ce problème pour les paquets. NP4Logs les transpose aux logs, en s'appuyant sur deux modèles complémentaires.

### P4 — le modèle de traitement

[P4](https://p4.org/) est un langage dédié aux plans de données réseau. Sa structure se transpose naturellement aux logs : un parser déclaratif extrait les champs, des tables *match-action* stateful appliquent les règles par priorité, des *registers* accumulent l'état entre logs partageant une même clé (une IP, un utilisateur, une session). Le tout sans boucle et sans récursion — ce qui garantit la terminaison et rend l'analyse statique possible.

NP4Logs s'en inspire pour définir un **DSL formel** (fichiers `.lp`) : on décrit le traitement souhaité de façon déclarative, et le compilateur se charge de le traduire vers les cibles souhaitées.

### OpenFlow — le modèle d'orchestration

[OpenFlow](https://opennetworking.org/sdn-resources/openflow/) apporte ce que P4 ne couvre pas nativement : la dynamique. Un contrôleur pousse et retire des règles à chaud sur les agents, sans redémarrage. Les règles ont des timeouts explicites — pratique pour une détection ad-hoc pendant un incident en cours. Un log qui ne matche aucune règle est remonté au contrôleur (*table-miss* / *packet-in*), qui peut décider d'en créer une à la volée. Ce mécanisme, naturel dans le monde réseau, n'existe pas dans les SIEM actuels.

---

## Architecture

```
  Sources (REST · Kafka · OTLP · Syslog)
          │
          ▼
  ┌───────────────────────────────────────┐
  │         Agent NP4Logs (V1)            │
  │                                       │
  │  ┌────────────────────────────────┐   │
  │  │  Pipeline match-action         │   │
  │  │  ┌──────────┐  ┌────────────┐  │   │
  │  │  │ Table 1  │→ │  Table 2   │→ │   │──► Sinks
  │  │  │ (filtre) │  │(enrichiss.)│  │   │    (Sentinel · SecOps
  │  │  └──────────┘  └────────────┘  │   │     Kafka · fichier · OTLP)
  │  │         Registers stateful     │   │
  │  └────────────────────────────────┘   │
  │          ↑ règles compilées           │
  └──────────┼────────────────────────────┘
             │
  ┌──────────┴────────────────────────────┐
  │         Compilateur DSL               │
  │  .lp ──► bytecode JVM                 │
  │  .lp ──► KQL / DCR  (Sentinel)        │
  │  .lp ──► YARA-L 2.0 (Google SecOps)  │
  └───────────────────────────────────────┘
```

En V1, l'agent est **standalone** : il charge un fichier de règles compilées et traite les logs entrants de façon autonome. Le control plane distribué (push de règles depuis un contrôleur central, plusieurs agents) est prévu en V2.

---

## Un exemple de règle

Détecter trois échecs de connexion suivis d'un succès depuis la même IP en moins de 60 secondes :

```lp
header AuthLog {
  ts:     timestamp;
  event:  enum { AuthFailure, AuthSuccess };
  src_ip: ipv4;
  user:   string<128>;
}

register login_attempts {
  key:    ipv4;
  value:  record { fail_count: counter; first_ts: timestamp; };
  window: 60s;
}

table classify_auth {
  key     = { event: exact; };
  actions = { track_failure; raise_brute_force; pass_through; };
}

pipeline auth_detect(input AuthLog) {
  apply(classify_auth);
  sequence(
    [event == AuthFailure] then [event == AuthFailure] then
    [event == AuthFailure] then [event == AuthSuccess]
    within 60s by src_ip
    => raise_brute_force()
  );
}
```

La même règle compilée vers Sentinel devient une *NRT analytics rule* KQL. Compilée vers SecOps, elle devient une règle YARA-L 2.0 multi-event.

---

## Structure du projet

```
np4logs-parent
├── np4logs-core                    # types communs (UUID, Instant, FieldPath…)
├── np4logs-dsl                     # AST et IR du DSL
├── np4logs-compiler/
│   ├── np4logs-compiler-frontend   # grammaire ANTLR4 + analyse statique
│   ├── np4logs-compiler-ir         # IR + optimiseur
│   ├── np4logs-compiler-bytecode   # backend JVM (ByteBuddy)
│   ├── np4logs-compiler-sentinel   # backend KQL/DCR/ARM
│   └── np4logs-compiler-secops     # backend YARA-L 2.0
├── np4logs-agent                   # agent autonome Quarkus (cœur V1)
├── np4logs-importer-sigma          # import de règles Sigma existantes → DSL
└── np4logs-deployment              # Dockerfiles, docker-compose
```

---

## Stack technique

| Élément | Choix |
|---------|-------|
| Langage | Java 21 — records, sealed interfaces, virtual threads |
| Framework | Quarkus 3.x |
| Grammaire DSL | ANTLR4 |
| Génération bytecode | ByteBuddy |
| Data plane | Vert.x event loops (CPU-bound) |
| I/O (sinks, persistence) | Virtual threads Loom (`@RunOnVirtualThread`) |
| Persistence | Hibernate Reactive + Panache (Postgres) |
| Build natif (optionnel) | GraalVM Mandrel |

---

## Statut

Travail en cours — **non production-ready**.

| Composant | État |
|-----------|------|
| DSL — grammaire | 🚧 En cours |
| Compiler frontend (ANTLR4) | 🚧 En cours |
| Compiler bytecode JVM | 🚧 En cours |
| Compiler Sentinel | 📋 Prévu V1 |
| Compiler SecOps | 📋 Prévu V1 |
| Agent standalone | 🚧 En cours |
| Importer Sigma | 🚧 En cours |
| Control plane distribué | 🗓️ V2 — non démarré |

---

## Licence

AGPLv3