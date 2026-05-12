# Documentation NP4Logs

Index de navigation entre les documents du projet.

---

## Spécifications

| Référence | Fichier | Contenu |
|-----------|---------|---------|
| SF-NP4Logs-v2.0 | [specs/specs_fonctionnelles_NP4Logs_v2.md](specs/specs_fonctionnelles_NP4Logs_v2.md) | Vision produit, cas d'usage, exigences fonctionnelles, personas, parcours utilisateurs, parité Sentinel/SecOps |
| ST-NP4Logs-v3.0-java | [specs/specs_techniques_NP4Logs_v3_java.md](specs/specs_techniques_NP4Logs_v3_java.md) | Architecture Java/Quarkus, modèle de données, compilateur, runtime distribué, sécurité, ADRs, déploiement |
| SA-NP4Logs-Agent-v1.0 | [specs/specs_agent_NP4Logs_v1.md](specs/specs_agent_NP4Logs_v1.md) | Agent V1 standalone : connecteurs, sinks, pipeline match-action, modes de fonctionnement, critères d'acceptation |

### Relations entre specs

```
SF-NP4Logs-v2.0  ←── vision et exigences fonctionnelles
        │
        ▼ implémentation Java/Quarkus
ST-NP4Logs-v3.0-java  ←── plateforme complète (V1 + V2 + V3)
        │
        ▼ focus V1 agent standalone
SA-NP4Logs-Agent-v1.0  ←── périmètre de livraison prioritaire
```

---

## Migration

| Document | Fichier | Contenu |
|----------|---------|---------|
| Plan de migration | [migration/PLAN.md](migration/PLAN.md) | Phases 0→5 de la migration EventFlow→NP4Logs, état d'avancement, décisions d'architecture |

---

## Documentation à créer (par phase)

Les répertoires suivants n'existent pas encore et seront créés au fil du développement :

- `docs/connectors/` — un fichier par connecteur d'entrée (REST, Kafka, OTLP, Syslog) — Phase 3
- `docs/sinks/` — un fichier par sink de sortie — Phase 3
- `docs/adr/` — Architecture Decision Records (ADR-001 à ADR-018 listés dans ST-NP4Logs-v3.0-java §19.1) — à extraire des specs
- `docs/dsl/` — grammaire et exemples du DSL NP4Logs — Phase 2

Les CLAUDE.md de sous-projet (`np4logs-agent/CLAUDE.md`, `np4logs-compiler/CLAUDE.md`, etc.) seront créés au début de chaque phase correspondante.
