# Spécifications fonctionnelles — Plateforme NP4Logs

**Pipeline programmable de logs avec DSL P4-inspiré, multi-SIEM**

| | |
|---|---|
| **Référence projet** | SF-NP4Logs-v2.0 |
| **Date** | Avril 2026 |
| **Auteur** | Product Owner IT |
| **Document compagnon** | [ST-NP4Logs-v3.0-java](specs_techniques_NP4Logs_v3_java.md) (spécifications techniques) |
| **Plan de migration** | [docs/migration/PLAN.md](../migration/PLAN.md) — phases de réalisation et état d'avancement |
| **Document source** | *synthèse_generale_v2.docx — Traiter les logs et traces applicatives comme des paquets réseau* (avril 2026) |
| **Périmètre** | Plateforme complète : DSL + compilateur multi-SIEM + runtime + control plane + audit |
| **Stratégie d'implémentation** | Option C — Hybride compilateur/runtime (runtime optionnel, compilateur toujours présent) |
| **Cibles SIEM** | Microsoft Sentinel et Google SecOps en stricte parité |
| **Modèle de distribution** | SaaS multi-tenant + open source AGPLv3 |
| **Standards d'alignement** | OpenTelemetry Logs, OCSF v1.3+, ECS, Sigma (import) |

---

## Sommaire

1. Contexte, vision et cadrage
2. Positionnement face aux solutions existantes
3. Acteurs et personas
4. Cohabitation runtime/SIEM — étude et recommandation
5. Cas d'usage prioritaires
6. Description fonctionnelle du DSL
7. Parité SecOps ↔ Sentinel — règles de portabilité
8. Compatibilité avec Sigma, OTel, OCSF, ECS
9. Exigences fonctionnelles détaillées
10. Multi-tenant SaaS — isolation, quotas, conformité
11. Gouvernance open source AGPLv3
12. Exigences non fonctionnelles
13. Parcours utilisateurs
14. Critères d'acceptation
15. Risques fonctionnels
16. Glossaire et références

---

## 1. Contexte, vision et cadrage

### 1.1 Le problème adressé

Les architectures SIEM/SOAR actuelles imposent un paradigme « ingest first, query later » dont découlent trois frictions structurelles, identifiées dans l'étude bibliographique source et confirmées sur les quatre SIEM majeurs (Sentinel, Splunk ES, Elastic Security, Google SecOps) :

- **Coût d'ingestion linéaire** au volume brut. Toutes les plateformes facturent à l'octet ingéré ou imposent des plafonds de licence proportionnels au volume.
- **Latence cumulée** de plusieurs minutes : ingestion (1 à 10 min selon la source), évaluation des règles planifiées (5 min minimum sur Sentinel scheduled, 1 min pour SecOps multi-event, jamais sub-seconde nativement), playbook SOAR (secondes à minutes).
- **Plafonds de règles structurels** : Sentinel impose 50 règles NRT maximum ; Google SecOps impose 1 000 single-event + 75/125/200 multi-event selon le tier (Standard/Enterprise/Enterprise+).
- **Absence de garanties formelles** sur les règles : conflits non détectés, terminaison non prouvée, invariants RGPD non vérifiables statiquement, équivalence cross-SIEM non garantie.

### 1.2 Vision produit

NP4Logs est une **plateforme de traitement de logs programmable**, intercalée entre les sources et les SIEM. Elle apporte trois choses qui n'existent dans aucun produit aujourd'hui :

1. **Un DSL doté d'une sémantique formelle**, inspiré de P4 (parser + match-action + state) et OpenFlow (priorités explicites, timeouts, table-miss, contrôle dynamique). Une règle écrite une fois est portable, vérifiable, et auditable.
2. **Un compilateur multi-cibles** qui produit, à partir de la même règle DSL, les artefacts natifs des SIEM : KQL + DCR pour Sentinel, YARA-L 2.0 pour Google SecOps, et le bytecode du runtime NP4Logs lui-même.
3. **Un runtime distribué optionnel** qui exécute les règles à débit ligne, en amont des SIEM, pour les cas où la latence du SIEM est insuffisante (sub-seconde) ou le coût d'ingestion prohibitif.

### 1.3 Positionnement scientifique

L'étude source identifie un point de convergence rare entre quatre champs (observabilité moderne, CEP, plans de données programmables, ML pour l'anomaly detection) sans qu'aucun cadre théorique ne les unifie. La plateforme NP4Logs matérialise ce cadre, en s'appuyant sur :

- P4 (Bosshart et al., 2014) pour le modèle de pipeline match-action ;
- P4CEP (Kohler et al., 2018) pour la transposition des opérateurs CEP ;
- Petr4 (Doenges et al., POPL 2021) pour les fondations sémantiques formelles ;
- OpenFlow (McKeown et al., 2008) pour les primitives de contrôle dynamique.

### 1.4 Bénéfices attendus

| Bénéfice | Cible quantitative | Mesure |
|---|---|---|
| Réduction du volume ingéré dans les SIEM | 70 % à 90 % | Volume comparé avant/après pipeline sur 30 j |
| Latence de détection sub-seconde | ≤ 500 ms p95 | Brute-force, exfil tokens, lateral movement |
| Auditabilité RGPD / NIS2 | 100 % des logs traçables | Trail INT-log présent sur tous les sinks |
| Portabilité des règles | 1 règle DSL → 2+ cibles | Compilation simultanée Sentinel + SecOps + runtime |
| Densité de règles | × 10 vs SIEM seul | Une règle DSL → plusieurs règles natives factorisées |

### 1.5 Ce qui est dans le périmètre

- DSL complet avec sémantique formelle.
- Compilateur multi-cibles : Sentinel (KQL/DCR + NRT/Scheduled rules), Google SecOps (YARA-L 2.0 single-event + multi-event + composite), runtime NP4Logs (bytecode).
- Runtime distribué multi-nœuds.
- Control plane avec injection/retrait de règles à chaud.
- Trail INT-log auditable embarqué dans chaque log.
- Catalogue de règles versionné (Git + base).
- Console web, IDE (extension VS Code).
- Multi-tenant SaaS avec isolation forte.
- Importateur de règles Sigma.
- Conformité RGPD/NIS2 par tenant.

### 1.6 Ce qui n'est pas dans le périmètre

- Remplacement du SIEM (les SIEM restent maîtres des hunts, dashboards, règles à fenêtre longue, SOAR de haut niveau).
- Implémentation matérielle P4 (SmartNIC, switch programmable) — réservée à une variante recherche « Stratégie A ».
- Détection ML par modèles pré-entraînés inclus en standard (extensible via `extern`, mais pas de catalogue ML embarqué).
- SOAR complet (orchestration, playbooks complexes) — délégué aux SOAR des SIEM cibles.
- Stockage long terme des logs bruts (le pipeline reste un transformateur, pas un datalake).

---

## 2. Positionnement face aux solutions existantes

### 2.1 Matrice de comparaison

| Solution | Nature | Forces | Limites pour notre besoin |
|---|---|---|---|
| **Sigma** | Format YAML déclaratif, communauté > 3000 règles | Adoption massive, écosystème pySigma + 48 backends, gratuit | Pas de runtime, pas d'état, pas de fenêtre temporelle riche, pas de garanties formelles, simples détections atomiques |
| **OTel Collector + OTTL** | Pipeline de transformation OpenTelemetry | Standard de fait, multi-signaux | Pas de detection-as-code, pas de CEP, pas multi-SIEM compilable |
| **Vector + VRL** | Pipeline observability haute performance | Très performant, expressif | Privé Datadog, pas de focus détection, pas multi-SIEM |
| **Cribl Stream** | Pipeline d'observabilité commercial | Mature, multi-cibles | Propriétaire, pas de DSL formel, pas de garanties |
| **SIEM natif (KQL, YARA-L)** | Langage de requête vendor | Mature, intégré | Lock-in, pas de portabilité, pas de garanties cross-SIEM |
| **NP4Logs (proposé)** | DSL formel + runtime + compilateur multi-SIEM | Formalité, portabilité, runtime optionnel sub-seconde, OSS | Nouveau, communauté à construire |

### 2.2 Positionnement vis-à-vis de Sigma — complémentarité, pas concurrence

Sigma reste une référence. Notre stratégie est de **ne pas le concurrencer mais de l'absorber et de l'étendre** :

- **Import Sigma → DSL** : un compilateur Sigma → DSL est fourni dès la V1 pour permettre la migration des règles communautaires existantes.
- **Sigma comme sous-ensemble** : toute règle Sigma valide doit être exprimable dans le DSL (mais l'inverse n'est pas vrai — le DSL exprime des choses que Sigma ne peut pas : sequences, registers stateful, sémantique formelle).
- **Compatibilité descendante** : le DSL peut, à l'inverse, exporter les règles atomiques vers Sigma pour partage avec la communauté (export DSL → Sigma quand la règle est exprimable en Sigma).

### 2.3 Positionnement vis-à-vis de OCSF, OTel Logs, ECS

Ce sont des **modèles de données**, pas des langages de règles. La plateforme s'aligne sur eux pour les schémas d'entrée :

- **OpenTelemetry Logs Data Model** : format d'ingestion natif principal (OTLP).
- **OCSF v1.3+** : modèle sémantique privilégié pour les `header { ... }` du DSL. Le projet fournit une bibliothèque de headers OCSF prédéfinis.
- **ECS (Elastic Common Schema)** : compatibilité par mapping (header ECS → header DSL canonique).
- **UDM (Google)** : nécessaire côté SecOps en sortie ; mapping automatique réalisé par le compilateur.

Le DSL n'impose **aucun schéma propriétaire** : les utilisateurs peuvent travailler dans le standard de leur choix et le compilateur fait les mappings nécessaires vers chaque cible.

---

## 3. Acteurs et personas

| Persona | Rôle | Volume d'utilisation typique | Préoccupations principales |
|---|---|---|---|
| **Detection Engineer** | Écrit, teste, déploie les règles DSL | Quotidien | Productivité, qualité, non-régression, portabilité |
| **SOC Analyst — Tier 1/2** | Investigue les alertes | Quotidien | Contexte, drill-down, faux positifs |
| **SOC Analyst — Tier 3 / Threat Hunter** | Hunt, investigation approfondie | Hebdomadaire | Accès aux logs détaillés, custom queries, réinjection rapide de règles ad-hoc |
| **Operator / SRE NP4Logs** | Exploite la plateforme | Quotidien | Disponibilité, performance, capacité, déploiements |
| **Platform Admin** (côté tenant) | Administre l'instance NP4Logs du tenant | Hebdomadaire | RBAC, intégrations, quotas internes |
| **DPO / Compliance Officer** | Vérifie la conformité RGPD/NIS2 | Mensuel + ad-hoc | Auditabilité, minimisation, droit d'accès, droit à l'oubli |
| **CISO / Security Manager** | Pilotage, ROI, conformité réglementaire | Mensuel | Visibilité métier, coût SIEM, métriques de couverture |
| **Source applicative** | Émet les logs | Continu | Aucune (système non humain) |
| **SIEM cible** | Reçoit les logs traités et les alertes | Continu | Aucune (système non humain) |
| **Communauté OSS** | Contribue au projet, écrit des règles, signale des bugs | Variable | Documentation, gouvernance, accessibilité |


---

## 4. Cohabitation runtime/SIEM — étude et recommandation

C'est la décision architecturale la plus structurante du produit. Trois options ont été identifiées :

### 4.1 Option A — Compilateur seul (le DSL ne fait que compiler vers les SIEM)

```
┌──────┐    ┌──────────┐    ┌────────────────────────┐
│Source│───▶│  Agent   │───▶│  SIEM (Sentinel/SecOps)│
│ logs │    │ (existant)│    │  ← règles compilées    │
└──────┘    └──────────┘    │    depuis DSL          │
                            └────────────────────────┘
            Pas de runtime NP4Logs en amont.
```

**Avantages** : déploiement minimal, aucune perturbation de l'architecture existante, pas de NIH (« not invented here »), évangélisation facile.

**Inconvénients majeurs** :
- Latence sub-seconde inatteignable (héritée du SIEM cible : 5 min Sentinel scheduled, 1 min SecOps multi-event au mieux).
- Coût d'ingestion non réduit (les logs entrent toujours dans le SIEM).
- Plafonds de règles SIEM non contournés (50 NRT Sentinel, 1000 single-event SecOps).
- L'argument scientifique principal du projet (traiter le log comme un paquet à débit ligne) disparaît.

### 4.2 Option B — Runtime amont obligatoire (le pipeline DSL traite tout)

```
┌──────┐    ┌─────────────────────┐    ┌──────────────┐
│Source│───▶│  Runtime NP4Logs    │───▶│  SIEM        │
│ logs │    │  (data plane)       │    │  alertes +   │
└──────┘    │  • parse, filter    │    │  logs filtrés│
            │  • CEP, anonymize   │    └──────────────┘
            │  • alert immediate  │
            └──────────┬──────────┘
                       │ alertes sub-seconde
                       └──▶ Webhook / SOAR
```

**Avantages** :
- Latence sub-seconde possible (alertes envoyées directement, sans passer par l'évaluation SIEM).
- Réduction massive du coût d'ingestion (filtrage, agrégation, drop avant SIEM).
- Plafonds SIEM contournés (les règles tournent dans le runtime).
- Trail INT-log natif et complet.

**Inconvénients** :
- Composant supplémentaire à exploiter (plateforme NP4Logs).
- Adhérence au runtime NP4Logs : si le runtime est down, les logs ne passent plus.
- Adoption progressive impossible : il faut prendre la plateforme entière.

### 4.3 Option C — Modèle hybride à deux modes

```
                          ┌─────────────────────┐
                          │  Mode 1 (léger) :   │
                          │  Compilation pure   │
                          │  DSL → SIEM         │
                          └─────────────────────┘
DSL ───▶ Compilateur ────┤
                          │  Mode 2 (avancé) :  │
                          │  Runtime amont +    │
                          │  Compilation SIEM   │
                          │  pour règles longues│
                          └─────────────────────┘
```

Le client choisit selon ses contraintes :
- **Mode léger** : adoption progressive, pas de runtime à exploiter, gain immédiat sur la portabilité multi-SIEM et la formalité des règles. Le DSL devient simplement un meta-langage qui produit du KQL et du YARA-L cohérents.
- **Mode avancé** : runtime déployé pour les use cases qui le requièrent (latence sub-seconde, réduction de coût). Le runtime traite ce qu'il sait faire, et **délègue au SIEM ce qui demande des fenêtres longues** ou du hunting historique.

### 4.4 Recommandation

**Adopter le modèle hybride (Option C) avec runtime optionnel par défaut désactivé.**

Raisons :
1. **Adoption** : un client peut commencer en mode léger, voir la valeur de la portabilité multi-SIEM et de la formalité, puis activer le runtime quand il a un besoin spécifique.
2. **Cohérence sémantique** : que le client active ou non le runtime, c'est le même DSL et le même compilateur. Aucune divergence de sémantique.
3. **Honnêteté sur les limites** : on n'oblige pas à déployer un composant supplémentaire si le besoin ne le justifie pas. Cela renforce la crédibilité du produit.
4. **Modèle économique SaaS aligné** : le mode léger peut être proposé à un prix réduit ou gratuit en édition communautaire AGPLv3 ; le mode avancé (avec runtime managé) est la principale source de revenus du SaaS.
5. **Recherche académique** : le mode léger sert pour la dimension « formalité, portabilité » ; le mode avancé pour la dimension « pipeline programmable ». Les deux apports scientifiques annoncés dans la thèse sont préservés.

### 4.5 Conséquences sur les specs

- Le compilateur est le **composant central et obligatoire** ; le runtime est un sous-système optionnel.
- Le DSL doit avoir une sémantique exécutable indépendante du backend (formellement définie sur Petr4 étendu) — c'est ce qui permet de garantir l'équivalence entre runtime et compilation SIEM.
- Le **trail INT-log** n'est intégralement disponible qu'en mode avancé (runtime). En mode léger, un trail réduit (« règles déclenchées + version ») est embarqué dans les enrichissements KQL/YARA-L, mais sans la finesse du runtime.
- Toutes les exigences fonctionnelles spécifient explicitement leur mode d'application : `[léger]`, `[avancé]`, `[les deux]`.


---

## 5. Cas d'usage prioritaires

### UC-01 — Détection portable multi-SIEM (mode léger ou avancé)

**Acteur principal** : Detection Engineer
**Préconditions** : tenant configuré avec au moins une cible SIEM (Sentinel ou SecOps) ; permissions d'auteur de règle.

**Scénario nominal** :
1. Le Detection Engineer écrit une règle DSL exprimant « 3 échecs d'auth suivis d'un succès depuis la même IP en moins de 60s ».
2. La règle est validée statiquement (typage, terminaison, non-shadowing, exprimabilité dans les deux SIEM cibles).
3. Le compilateur produit simultanément :
   - une règle YARA-L 2.0 pour Google SecOps (multi-event avec match `src_ip` over 60s),
   - une règle KQL NRT pour Microsoft Sentinel (avec join sur fenêtre),
   - le bytecode runtime NP4Logs (utilisé seulement si mode avancé activé).
4. Le système exécute une **vérification d'équivalence sémantique** sur un jeu de logs de référence : les trois cibles doivent produire les mêmes alertes (à l'ordre près).
5. La règle est promue en production simultanément sur toutes les cibles.

**Critères d'acceptation** :
- Une seule règle DSL pour deux SIEM en parité stricte.
- Si la règle n'est pas exprimable dans une des cibles, le compilateur le signale **avant promotion**, jamais après.

### UC-02 — Détection sub-seconde (mode avancé)

**Acteur principal** : SOC Analyst tier 3
**Préconditions** : tenant en mode avancé, runtime NP4Logs déployé.

**Scénario nominal** :
1. Une attaque par exfiltration de tokens d'API démarre.
2. Le runtime NP4Logs détecte le motif (3 récupérations de token + 1 utilisation depuis IP étrangère en moins de 5s) en moins de 500 ms.
3. Une alerte est envoyée immédiatement vers le SOAR (webhook signé) et vers le SIEM (pour incident Sentinel ou case SecOps).
4. Le runtime exécute en parallèle l'action `mirror` qui copie tous les logs liés à ce token vers un sink temps réel pour investigation.

### UC-03 — Réduction massive du coût d'ingestion (mode avancé)

**Acteur principal** : Operator
**Préconditions** : runtime déployé, SIEM cible configuré.

**Scénario nominal** :
1. L'Operator constate que 80 % des logs ingérés dans Sentinel sont des healthchecks et debug logs sans valeur.
2. Il déploie une règle DSL qui : (a) drop tous les `debug` non précédés d'une erreur dans les 5 minutes ; (b) agrège les healthchecks identiques sur 60s en gardant le premier événement + un compteur.
3. Le runtime applique la règle ; le volume envoyé à Sentinel chute de ~70 %.
4. Le compilateur produit aussi une DCR transformation Sentinel équivalente (en mode léger, cette même règle compile vers KQL d'ingestion mais sans l'agrégation stateful — limitation documentée à l'utilisateur).

### UC-04 — Application d'une politique RGPD globale

**Acteur principal** : DPO
**Préconditions** : tenant avec module conformité activé.

**Scénario nominal** :
1. Le DPO définit une politique : tous les champs `email`, `user_agent`, `ip_geoloc.precise` doivent être hashés ou tronqués selon la juridiction de l'utilisateur.
2. La politique est compilée en règle DSL avec actions `hash`, `truncate`, `geo_drop`.
3. La règle est validée statiquement : tout champ marqué `pii` qui ne passe pas par une de ces actions provoque une erreur de compilation (invariant RGPD vérifié à la compile).
4. La règle est appliquée sur tous les flux entrants ; chaque log porte dans son trail INT-log la preuve que la transformation a été appliquée.
5. Le DPO peut interroger le trail à tout moment depuis la console.

### UC-05 — Injection à chaud d'une règle ad-hoc pendant un incident

**Acteur principal** : SOC Analyst tier 3 + Operator (validation)
**Préconditions** : mode avancé avec runtime, RBAC permettant injection ad-hoc.

**Scénario nominal** :
1. Pendant un incident actif, le SOC Analyst identifie un IoC (hash, IP suspecte).
2. Il pousse via la console une règle ad-hoc : « mirror tout log mentionnant ce hash pendant 4h ».
3. Le control plane signe la règle, la valide, la propage à tous les nœuds en moins de 5 secondes.
4. La règle a un `hard_timeout = 4h` : elle expire seule, sans intervention.
5. Tous les logs déclenchés sont mirrorés vers un sink dédié à l'incident.
6. Le SOC Analyst voit en temps réel le flux de matches dans la console.

**Note** : ce cas d'usage n'est possible que dans aucun SIEM majeur sans cycle dev/test/déploiement (typiquement plusieurs heures à plusieurs jours).

### UC-06 — Audit RGPD / réponse à un droit d'accès

**Acteur principal** : DPO
**Préconditions** : trail INT-log activé.

**Scénario nominal** :
1. Un utilisateur final exerce son droit d'accès auprès du DPO.
2. Le DPO lance `POST /audit/export?subject={user_email}&from=...&to=...` depuis la console.
3. Le système retourne un dossier signé contenant :
   - tous les logs concernant cet utilisateur sur la période,
   - les transformations subies (avec preuves cryptographiques),
   - les politiques appliquées,
   - les versions de règles utilisées,
   - les destinations finales (sinks) atteintes.
4. Le dossier est conforme aux obligations RGPD article 15 et NIS2.

### UC-07 — Migration depuis Sigma

**Acteur principal** : Detection Engineer arrivant d'un environnement Sigma
**Préconditions** : tenant configuré, accès à un repo Sigma source.

**Scénario nominal** :
1. Le Detection Engineer pointe l'importateur sur un repo Sigma (SigmaHQ ou repo interne).
2. L'importateur convertit chaque règle Sigma en règle DSL équivalente.
3. Pour les règles que Sigma exprime mais le DSL ne sait pas exprimer en V1 (rare) : warning explicite avec proposition manuelle.
4. Pour les règles Sigma trop simples (le DSL apporte zéro valeur) : la règle est importée mais flaggée « peut rester en Sigma natif ».
5. Le Detection Engineer revue, ajuste, déploie. Les règles sont désormais portables Sentinel + SecOps.

### UC-08 — Vérification de couverture MITRE ATT&CK

**Acteur principal** : CISO ou Detection Engineer lead
**Préconditions** : règles déployées, métadonnées MITRE renseignées.

**Scénario nominal** :
1. Le CISO ouvre le dashboard « MITRE Coverage » de la console.
2. Le système affiche, par tactique et technique, le nombre de règles déployées et leur statut sur chaque SIEM cible.
3. Les techniques non couvertes sont surlignées ; un assistant propose des règles candidates depuis la bibliothèque communautaire.


---

## 6. Description fonctionnelle du DSL

### 6.1 Principes de conception

Le DSL respecte cinq principes hérités de P4 et complétés par OpenFlow et YARA-L 2.0 :

1. **Déclarativité** : on décrit *ce qui doit être fait*, pas *comment*. Le compilateur prend les décisions d'optimisation et de placement (data plane vs SIEM).
2. **Typage strict** : tout champ de header est typé (timestamp, ipv4, ipv6, string borné, enum, counter…). Les champs non typés sont rejetés.
3. **Sections explicites** : à la manière de YARA-L 2.0 (`meta`, `events`, `match`, `condition`, `outcome`), une règle DSL est structurée en blocs nommés.
4. **Compositionnalité** : un pipeline est une composition de tables match-action. Chaque table est testable isolément. Les pipelines peuvent être composés.
5. **Absence de boucles non bornées** : pas de `while`, pas de récursion. Garantit la terminaison à débit ligne (héritage P4) et facilite la traduction vers KQL/YARA-L (qui n'ont pas de boucles).

### 6.2 Constructions du DSL

| Construction | Rôle | Inspiration | Disponible mode léger ? |
|---|---|---|---|
| `header { ... }` | Schéma typé d'un log entrant | P4 | Oui |
| `register { key, value, window }` | Mémoire d'état partagée | P4 + extension fenêtre | Partiellement (limité par cible SIEM) |
| `extern` | Appel à une fonction externe | P4 | Avancé seulement (mode léger : extern non supporté) |
| `table { key, actions, priority, timeout }` | Règle match-action | P4 + OpenFlow | Oui (avec limitations sur timeout en mode léger) |
| `action { ... }` | Effet appliqué | P4 | Oui |
| `pipeline { ... }` | Composition de tables | P4 | Oui |
| `sequence([e1] then [e2] within Xs by key)` | Détection d'un motif temporel | P4CEP, EQL Elastic | Oui (compilé vers EQL Sentinel ou multi-event YARA-L) |
| `table-miss` | Action par défaut | OpenFlow | Oui |
| `idle_timeout / hard_timeout` | Expiration de règle | OpenFlow | Avancé seulement |
| `policy { ... }` | Politique transverse (RGPD…) | NP4Logs | Oui |
| `import sigma "path"` | Import d'une règle Sigma existante | NP4Logs | Oui |

### 6.3 Exemple normatif — détection brute-force avec parité Sentinel + SecOps

```text
// Métadonnées MITRE ATT&CK
meta {
  id: "auth-001-bruteforce";
  version: "1.2.0";
  author: "soc-team@example.com";
  mitre: { tactic: "TA0006"; technique: "T1110"; };
  severity: high;
  description: "Brute-force réussi : 3 échecs puis succès même IP en 60s";
  targets: [sentinel, secops, runtime];  // requis : parité stricte
}

// Schéma OCSF v1.3 — authentication event class (3002)
header AuthLog : ocsf.authentication {
  // Tous les champs OCSF authentication sont disponibles
  // On n'expose que ceux utilisés par la règle
  use: { time, activity_id, src_endpoint.ip, user.email, status };
}

// État partagé par IP source, fenêtre 60s
register login_state {
  key:    AuthLog.src_endpoint.ip;
  value:  record { fail_count: counter; first_ts: timestamp; };
  window: 60s;
}

// Table de classification primaire
table classify_auth {
  key      = { AuthLog.activity_id: exact };
  actions  = { track_failure; raise_brute_force; pass_through };
  priority = 100;
  table_miss = forward;
}

// Pipeline complet
pipeline auth_detect(input AuthLog as log) {
  apply(classify_auth);

  sequence(
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthFailure] then
    [log.activity_id == AuthSuccess]
    within 60s
    by log.src_endpoint.ip
    => raise_brute_force(log)
  );
}

// Action : alerter, mirror, enrichir
action raise_brute_force(log: AuthLog) {
  emit alert {
    severity: high;
    title:    "Brute-force réussi";
    entities: { ip: log.src_endpoint.ip; user: log.user.email };
  };
  mirror to sink "incident_realtime";
}
```

Le compilateur produit à partir de cette règle :
- Pour Sentinel : un `NRT analytics rule` avec une requête KQL utilisant `make_list()` et un détecteur de séquence.
- Pour SecOps : une `multi-event rule` YARA-L 2.0 avec `match $src_ip over 60m` et conditions d'ordre temporel sur `$e1.metadata.event_timestamp < $e2.metadata.event_timestamp`.
- Pour le runtime : un bytecode optimisé exécuté directement.

### 6.4 Sémantique attendue (vue utilisateur)

- **Déterminisme** : pour un même log et un même état, la pipeline produit toujours la même sortie.
- **Priorités explicites** : si deux règles peuvent matcher, c'est celle de priorité la plus haute qui s'applique. En cas d'égalité, l'ordre de déclaration départage **avec un avertissement statique**.
- **Expiration native** : `hard_timeout = 4h` retire la règle exactement 4h après son injection (mode avancé seulement ; en mode léger, le timeout est traduit en TTL de la règle SIEM, sans garantie de précision).
- **Table-miss explicite** : aucun log ne disparaît silencieusement. L'auteur choisit explicitement `drop`, `forward_default`, `escalate_to_control_plane`.
- **Équivalence cross-cibles** : si la règle est validée comme « portable », ses comportements sur Sentinel, SecOps et runtime sont équivalents au sens d'une relation de bisimulation observable (cf. spec technique).


---

## 7. Parité SecOps ↔ Sentinel — règles de portabilité

### 7.1 Le défi de la parité stricte

Les deux SIEM cibles ont des sémantiques différentes sur des points cruciaux. La plateforme garantit la parité stricte par trois mécanismes :

1. **Sous-ensemble portable du DSL** : seules les constructions exprimables dans les deux SIEM sont marquées `portable`. Les autres sont marquées `runtime-only` ou `target-specific`.
2. **Vérification statique de portabilité** : à la compilation, si une règle est tagguée `targets: [sentinel, secops]` mais utilise une construction non portable, c'est une erreur fatale.
3. **Tests d'équivalence** : pour chaque règle, un harnais compare les alertes produites par les deux compilations sur un dataset de référence.

### 7.2 Matrice des capacités SecOps vs Sentinel vs DSL

| Capacité | Sentinel (KQL/NRT) | Google SecOps (YARA-L 2.0) | DSL portable |
|---|---|---|---|
| Match exact sur champ | ✅ | ✅ | ✅ |
| Match regex | ✅ | ✅ | ✅ |
| Match avec listes de référence | ✅ (`watchlist`) | ✅ (`%reference_list`) | ✅ (mappé sur les deux) |
| Agrégation simple (count, sum, avg) | ✅ (`summarize`) | ✅ (`outcome` aggregations) | ✅ |
| Multi-event correlation par clé | ✅ (`join`) | ✅ (`match` section) | ✅ |
| Fenêtre temporelle | ✅ (paramètre rule) | ✅ (`over Xm`) | ✅ |
| Fenêtre temporelle longue (> 7 jours) | ⚠️ NRT limité, scheduled OK | ⚠️ Multi-event 2 jours max ; composite 14 jours | ⚠️ Marqué `long-window` |
| Sequence avec ordre temporel strict | ⚠️ EQL via Defender XDR ou KQL custom | ✅ Via condition d'ordre `$e1.ts < $e2.ts` | ✅ Portable |
| Sequence sans ordre (pattern set) | ✅ | ✅ | ✅ |
| Sliding window | ⚠️ Custom KQL | ✅ Native | ⚠️ Marqué `sliding-window` (compilation custom KQL) |
| Sub-second latence | ❌ NRT min 2 min | ❌ Multi-event min 1 min | ✅ Runtime only |
| State stateful par clé (registers) | ⚠️ Limité (KQL n'a pas d'état) | ⚠️ Limité (multi-event à fenêtre) | ✅ Runtime only |
| Action immédiate (drop, mirror, throttle) | ❌ | ❌ | ✅ Runtime only |
| Drop d'un log (filtrage à l'ingestion) | ✅ (DCR) | ✅ (data pipeline) | ✅ Portable |
| Anonymisation de champ | ✅ (DCR) | ⚠️ (parser custom) | ✅ Portable (mappé) |
| Plafond strict de règles | ⚠️ 50 NRT | ⚠️ 1000 single + 75/125/200 multi | ✅ Factorisation par compilateur |
| Composite detections (chainage) | ❌ Non natif | ✅ Composite rules | ⚠️ Marqué `composite` |

**Légende** : ✅ supporté nativement et de façon équivalente · ⚠️ supporté avec différences à gérer · ❌ non supporté

### 7.3 Règles de compilation pour les divergences

Quand une construction n'a pas d'équivalent natif dans une cible, le compilateur applique des **règles d'émulation documentées** :

| Construction DSL | Émulation Sentinel | Émulation SecOps |
|---|---|---|
| `sequence(... then ... within Xs)` | KQL avec `make_list` + extracteur de séquence | Multi-event rule avec contraintes `$e1.ts < $e2.ts < ...` |
| `register { window: 60s }` léger | Stateless réémulation via `summarize` | Multi-event sur même fenêtre |
| `idle_timeout / hard_timeout` léger | Désactivation manuelle de la règle après TTL via Logic App | Désactivation via API SecOps Detection |
| Une règle DSL qui dépasse la fenêtre Sentinel NRT | Bascule automatique vers Scheduled rule + warning | Bascule vers composite rule (14j max) + warning |

Dans tous les cas où l'émulation introduit une divergence sémantique mesurable (ex. latence ≠, taux de faux négatifs ≠), le compilateur **émet un warning** explicite à l'auteur.

### 7.4 Cas où la parité est impossible

Certaines constructions du DSL n'ont aucune émulation acceptable dans certaines cibles :

- **Sub-second alerting** : impossible dans les deux SIEM (latence d'évaluation > 60s). Ces règles sont `runtime-only` et ne peuvent être taguées `targets: [sentinel, secops]`.
- **Action `mirror`, `throttle`** : impossibles dans les deux SIEM. `runtime-only`.
- **Registers à très haute fréquence** (> 1000 ops/s par clé) : non supportés en mode SIEM.

Le compilateur refuse de compiler une règle qui demande une cible incompatible et propose explicitement la bascule en `runtime-only`.

### 7.5 Stratégie de tests d'équivalence

Pour chaque règle compilée vers ≥ 2 cibles, le système exécute un harnais de test d'équivalence :

1. Un dataset de logs synthétiques + dataset de logs réels du tenant (échantillonnés et anonymisés) est rejoué dans une sandbox.
2. Les alertes produites par chaque compilation sont collectées.
3. La métrique de parité est calculée : `precision`, `recall`, `delta(timing)`.
4. Si `precision == 1.0 && recall == 1.0 && delta(timing) < tolérance`, la règle est étiquetée `parity-verified`.
5. Sinon, l'auteur reçoit un rapport de divergence détaillé.


---

## 8. Compatibilité avec Sigma, OTel, OCSF, ECS

### 8.1 OpenTelemetry Logs Data Model — ingestion native

Le **format d'entrée principal** de la plateforme est OTLP (gRPC ou HTTP/protobuf), qui transporte le modèle OpenTelemetry Logs Data Model.

- Les champs OTel sont mappés directement aux champs DSL via la bibliothèque `@np4logs/headers/otel`.
- Toute application instrumentée OpenTelemetry envoie ses logs sans transformation.
- Les `traceId` et `spanId` OTel sont préservés à travers le pipeline et présents dans le trail INT-log pour corrélation cross-signal.

### 8.2 OCSF — modèle de référence sémantique

L'**OCSF v1.3+** est le modèle sémantique privilégié pour les `header` du DSL. Le projet maintient une bibliothèque de headers OCSF prédéfinis :

- `@np4logs/headers/ocsf/authentication` (event class 3002)
- `@np4logs/headers/ocsf/network_activity` (event class 4001)
- `@np4logs/headers/ocsf/file_activity` (event class 1001)
- … (toutes les event classes OCSF v1.3 supportées)

Le Detection Engineer écrit `header MyAuthLog : ocsf.authentication { use: { ... } }` et hérite automatiquement du schéma normalisé.

### 8.3 ECS — compatibilité par mapping

Pour les utilisateurs venant de l'écosystème Elastic, un **mapping ECS → headers DSL canoniques** est fourni. Les règles peuvent être écrites sur des headers ECS-compatibles, et compilées vers les schémas natifs des SIEM (UDM côté SecOps, custom logs côté Sentinel).

### 8.4 Sigma — import et inspiration

L'importateur Sigma fait partie du périmètre V1 :

- **Couverture cible** : 100 % des règles SigmaHQ « stable » importables avec une équivalence sémantique vérifiée.
- **Limitations connues et documentées** : certaines extensions Sigma propriétaires (`correlation` Roota, agrégations spécifiques) ne sont pas supportées en V1.
- **Préservation des métadonnées** : ID Sigma, MITRE tags, sources, références sont conservés dans la règle DSL générée pour traçabilité.
- **Mécanisme de mise à jour** : un job hebdomadaire peut re-synchroniser un repo Sigma source vers le catalogue DSL.

### 8.5 Politique de versioning des standards externes

Quand OCSF, ECS, OTel ou Sigma publient une nouvelle version :
- Une PR automatique est ouverte sur le repo OSS pour intégrer les nouveaux schémas.
- Les anciens schémas sont conservés au moins 2 versions majeures (politique de dépréciation).
- Les tenants SaaS migrent automatiquement après 30 jours de période transitoire.

---

## 9. Exigences fonctionnelles détaillées

Notation : **Must** (obligatoire MVP) · **Should** (souhaité MVP) · **Could** (post-MVP) · `[mode]` indique si l'exigence s'applique au mode léger, avancé ou les deux.

### 9.1 Authoring & validation des règles

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-01 | Le système doit fournir un IDE (extension VS Code) avec coloration syntaxique, autocomplétion, navigation dans les schémas OCSF/ECS/OTel. | Les deux | Must |
| FR-02 | Le système doit valider statiquement chaque règle : typage, terminaison, non-shadowing, exprimabilité dans les cibles déclarées. | Les deux | Must |
| FR-03 | Le système doit refuser une règle dont la priorité crée un conflit non résolu. | Les deux | Must |
| FR-04 | Le système doit permettre la simulation (« replay ») d'une règle sur un dataset d'échantillons. | Les deux | Must |
| FR-05 | Le système doit versionner chaque règle (sémantique, signature, auteur). | Les deux | Must |
| FR-06 | Le système doit permettre l'ajout de métadonnées MITRE ATT&CK, sévérité, tags. | Les deux | Must |
| FR-07 | Le système doit fournir un assistant LLM pour traduire une description en langage naturel vers une ébauche DSL. | Les deux | Should |
| FR-08 | L'IDE doit afficher en temps réel la compilation vers KQL/YARA-L pour aide à la compréhension. | Les deux | Should |

### 9.2 Compilation multi-cibles

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-10 | Le compilateur doit produire du KQL valide + DCR Sentinel à partir d'une règle DSL portable. | Les deux | Must |
| FR-11 | Le compilateur doit produire du YARA-L 2.0 valide à partir d'une règle DSL portable. | Les deux | Must |
| FR-12 | Le compilateur doit produire un bytecode runtime à partir de toute règle DSL. | Avancé | Must |
| FR-13 | Le compilateur doit signaler explicitement les divergences sémantiques entre cibles. | Les deux | Must |
| FR-14 | Le compilateur doit refuser une compilation vers une cible non supportée par la règle (`runtime-only`). | Les deux | Must |
| FR-15 | Le compilateur doit factoriser plusieurs règles DSL similaires en une seule règle SIEM pour respecter les plafonds. | Les deux | Must |
| FR-16 | Le compilateur doit produire un rapport de couverture indiquant ce qui s'exécute dans le runtime, ce qui est délégué au SIEM, et ce qui est hybride. | Avancé | Should |

### 9.3 Vérification d'équivalence cross-cibles

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-20 | Le système doit exécuter un test d'équivalence sur un dataset de référence pour chaque règle multi-cibles. | Les deux | Must |
| FR-21 | Le rapport d'équivalence doit indiquer precision, recall, delta-timing par cible. | Les deux | Must |
| FR-22 | Le système doit étiqueter chaque règle déployée comme `parity-verified` ou `parity-degraded` avec le motif. | Les deux | Must |
| FR-23 | Le tenant doit pouvoir refuser le déploiement de règles `parity-degraded` via une politique. | Les deux | Should |

### 9.4 Déploiement & exécution (mode avancé)

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-30 | Le système doit déployer une nouvelle règle sur tous les nœuds du runtime en moins de 5 secondes. | Avancé | Must |
| FR-31 | Le système doit retirer une règle expirée (`hard_timeout`) sans redémarrage. | Avancé | Must |
| FR-32 | Le système doit garantir l'ordre d'évaluation `priorité décroissante` au sein d'une table. | Avancé | Must |
| FR-33 | Le système doit traiter en ordre les logs partageant la même clé de register. | Avancé | Must |
| FR-34 | Le système doit appliquer les règles de table-miss configurées par défaut. | Avancé | Must |
| FR-35 | Le système doit fonctionner en mode dégradé : si le control plane est injoignable, les règles déployées continuent. | Avancé | Must |

### 9.5 Déploiement vers SIEM (mode léger et avancé)

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-40 | Le système doit déployer une règle compilée vers Sentinel via l'API ARM (Microsoft.SecurityInsights). | Les deux | Must |
| FR-41 | Le système doit déployer une règle compilée vers Google SecOps via l'API Detection Engine. | Les deux | Must |
| FR-42 | Le système doit suivre la mise à jour des règles déployées sur les SIEM (drift detection). | Les deux | Must |
| FR-43 | Le système doit pouvoir rollback automatique sur erreur de déploiement SIEM. | Les deux | Must |
| FR-44 | Le système doit suivre l'utilisation des quotas SIEM (50 NRT Sentinel, X multi-event SecOps) et alerter avant saturation. | Les deux | Must |

### 9.6 Sources et destinations (mode avancé)

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-50 | Le pipeline doit accepter en entrée : OTLP/HTTP, OTLP/gRPC, Syslog 5424, Fluent Forward, JSON sur HTTP, Kafka. | Avancé | Must |
| FR-51 | Le pipeline doit pouvoir router en sortie vers : Sentinel (Log Ingestion API + DCR), SecOps (UDM API), Kafka, OTLP, fichier. | Avancé | Must |
| FR-52 | Le pipeline doit garantir la livraison « at-least-once » par défaut. | Avancé | Must |
| FR-53 | Le pipeline doit pouvoir dupliquer un flux vers plusieurs sinks (mirror). | Avancé | Must |
| FR-54 | Le pipeline doit gérer le backpressure avec échantillonnage configurable. | Avancé | Must |

### 9.7 Trail INT-log et audit

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-60 | Chaque log sortant du runtime doit porter un champ `_trail` listant règles, transformations, horodatages. | Avancé | Must |
| FR-61 | Le trail réduit (« règles déclenchées + version ») doit être inclus dans les enrichissements KQL/YARA-L en mode léger. | Léger | Must |
| FR-62 | Le trail doit être interrogeable depuis la console et depuis les SIEM (fonctions KQL/YARA-L fournies). | Les deux | Must |
| FR-63 | Le système doit fournir un export auditable signé pour une période donnée. | Les deux | Must |
| FR-64 | Le système doit garantir l'intégrité du trail (signatures, hash chain). | Les deux | Must |

### 9.8 Anonymisation et conformité RGPD

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-70 | Le DSL doit fournir des actions natives `hash`, `redact`, `truncate`, `geo_drop`. | Les deux | Must |
| FR-71 | Le système doit garantir, par vérification statique, qu'aucun champ marqué `pii` ne quitte le pipeline sans transformation autorisée. | Les deux | Must |
| FR-72 | La politique RGPD applicable doit dépendre de la juridiction de l'utilisateur. | Les deux | Should |
| FR-73 | Le système doit supporter un workflow « droit à l'oubli » : suppression sélective des entrées du trail concernant un utilisateur. | Les deux | Must |

### 9.9 Observabilité de la plateforme

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-80 | Le système doit exposer des métriques OTLP : débit, latence p50/p95/p99 par étage, taux de table-miss. | Les deux | Must |
| FR-81 | Le système doit exposer des logs structurés sur ses propres opérations. | Les deux | Must |
| FR-82 | Le système doit fournir une console web de supervision en temps réel. | Les deux | Must |
| FR-83 | La console doit afficher la couverture MITRE ATT&CK actuelle. | Les deux | Should |

### 9.10 Import Sigma

| ID | Exigence | Mode | Priorité |
|---|---|---|---|
| FR-90 | Le système doit importer des règles Sigma YAML et les convertir en DSL. | Les deux | Must |
| FR-91 | L'importateur doit signaler les règles non convertibles avec motif explicite. | Les deux | Must |
| FR-92 | Le système doit supporter la synchronisation périodique d'un repo Sigma source. | Les deux | Should |
| FR-93 | Le système doit pouvoir exporter une règle DSL atomique vers Sigma quand c'est exprimable. | Les deux | Could |


---

## 10. Multi-tenant SaaS — isolation, quotas, conformité

### 10.1 Modèle de tenants

Trois niveaux de hiérarchie :

```
Organization
   └─ Tenant
        └─ Workspace
             └─ Resources (rules, headers, sinks, dashboards)
```

- **Organization** : entité de facturation. Une organization a 1 à N tenants.
- **Tenant** : isolation forte (logs, règles, RBAC). Correspond à un environnement client : « Production EU », « Staging US », etc.
- **Workspace** : sous-division logique d'un tenant pour des équipes (« Cloud SOC », « SOC Industrial »).

### 10.2 Isolation forte

| Niveau | Garantie | Mécanisme |
|---|---|---|
| Données (logs en transit) | Aucun log d'un tenant ne traverse l'infra d'un autre | Sharding par tenant_id sur le data plane, namespaces Kubernetes dédiés en option |
| Données (logs au repos) | Trail INT-log, états register, audit chiffrés par tenant | Clés KMS par tenant, BYOK (Bring Your Own Key) en option Enterprise |
| Identité | RBAC indépendant par tenant | OIDC par tenant, attributs scopés |
| Réseau | Pas de communication cross-tenant | NetworkPolicy K8s + service mesh |
| Quotas | Saturation d'un tenant ne pénalise pas les autres | Cgroups + limits par pod, fair queuing au control plane |

### 10.3 Quotas par tenant (par tier de souscription)

| Quota | Free / Community | Standard | Enterprise | Enterprise+ |
|---|---|---|---|---|
| Règles DSL actives | 50 | 500 | 5 000 | Illimité |
| Sources de logs | 3 | 20 | 100 | Illimité |
| Débit max (logs/s) en mode avancé | 1 000 | 50 000 | 500 000 | Custom |
| Tenants par organization | 1 | 5 | 25 | Illimité |
| Workspaces par tenant | 1 | 5 | 25 | Illimité |
| Rétention du trail INT-log | 7 jours | 30 jours | 90 jours | Custom |
| BYOK (Bring Your Own Key) | ❌ | ❌ | ✅ | ✅ |
| Région de déploiement | Choix limité | EU + US | Toutes régions | Toutes + on-premise |

### 10.4 RBAC

Rôles standards à l'échelle d'un tenant :

| Rôle | Permissions |
|---|---|
| `tenant.admin` | Tout (configuration, RBAC, facturation) |
| `tenant.platform` | Gestion infra (sources, sinks, runtime) |
| `tenant.detection.lead` | Validation et publication de règles |
| `tenant.detection.author` | Création et édition de règles, pas de publication directe |
| `tenant.soc.tier3` | Hunt, injection ad-hoc (avec workflow d'approbation pour TTL > 24h) |
| `tenant.soc.tier1` | Lecture des alertes, drill-down |
| `tenant.dpo` | Audit, export RGPD, gestion des politiques de confidentialité |
| `tenant.viewer` | Lecture seule |

Les rôles sont composables et peuvent être attribués au niveau workspace pour granularité plus fine.

### 10.5 Conformité par tenant

Chaque tenant peut configurer son **profil de conformité** :

- **Région d'hébergement** : EU (Francfort, Paris), US (Virginia, Oregon), APAC (Tokyo, Sydney). En Enterprise+, déploiement on-premise possible (Kubernetes du client).
- **Résidence des données** : trail, états register, audit ne quittent jamais la région choisie.
- **Standards à respecter** : RGPD, NIS2, HIPAA (US), SOC 2 Type II, ISO 27001. Selon les standards activés, certaines fonctions sont désactivées (ex. extern functions vers cloud public en HIPAA).
- **Period d'audit** : 90 jours, 1 an, 7 ans selon réglementation. Le trail est archivé selon cette période.

### 10.6 Facturation et metering

Les métriques facturables sont collectées par tenant et mises à disposition :

- Volume de logs traités (Go/jour)
- Nombre de règles déployées
- Nombre de cibles SIEM utilisées
- Heures de runtime managed actif
- Volume du trail INT-log

L'organization a accès à un dashboard consolidé par tenant et un export CSV/PDF des consommations.

---

## 11. Gouvernance open source AGPLv3

### 11.1 Choix de licence et implications

L'AGPLv3 est retenue avec les implications suivantes :

- **Copyleft fort** : toute modification du code, y compris quand le logiciel est exposé en SaaS (« network use is distribution »), doit être publiée sous AGPLv3.
- **Protection contre la captation cloud** : un GAFAM ne peut pas proposer le produit en SaaS sans publier ses modifications.
- **Modèle économique compatible** : l'éditeur (la société qui porte le projet) propose le SaaS commercial avec services managés, support, intégrations enterprise. Les modifications proposées par l'éditeur sont elles aussi sous AGPLv3, donc disponibles à tous.
- **CLA (Contributor License Agreement)** : tout contributeur signe un CLA permettant à l'éditeur de relicencier ses contributions sous une autre licence si nécessaire (open core futur, ou changement de licence type Elastic SSPL).

### 11.2 Structure de gouvernance

```
┌──────────────────────────────────────────────┐
│   Steering Committee (5 membres)             │
│   • 2 mainteneurs core (éditeur)             │
│   • 2 mainteneurs externes élus              │
│   • 1 représentant utilisateurs              │
└──────────────────┬───────────────────────────┘
                   │
        ┌──────────┴──────────┐
        │                     │
┌───────▼────────┐   ┌────────▼────────┐
│   Maintainers  │   │   SIG (Special  │
│   (commit/merge│   │   Interest      │
│   rights)      │   │   Groups)       │
└────────────────┘   │   • SIG Schema  │
                     │   • SIG Sentinel│
                     │   • SIG SecOps  │
                     │   • SIG Runtime │
                     │   • SIG Sigma   │
                     └─────────────────┘
```

### 11.3 Processus de RFC

Toute évolution majeure du DSL ou de la sémantique passe par un processus de RFC public :

1. Auteur ouvre une PR sur le repo `np4logs-rfcs` avec template standardisé.
2. Période de revue de 14 jours minimum.
3. Steering Committee tranche en cas de désaccord.
4. RFC accepté → tracking via GitHub project, avec milestone associé.

### 11.4 Cadence de release

- **Version semver** : `MAJOR.MINOR.PATCH`.
- **Patch releases** : à la demande, sur LTS (last 2 minors).
- **Minor releases** : tous les 3 mois.
- **Major releases** : tous les 12-18 mois, avec période de dépréciation explicite.

### 11.5 Documentation et accessibilité

- Site web officiel avec docs versionnées (Docusaurus).
- Tutoriels pas-à-pas pour : nouveau Detection Engineer, migration depuis Sigma, déploiement self-hosted.
- Playground interactif en ligne (compile DSL → KQL/YARA-L sans déploiement).
- Bibliothèque communautaire de règles dans repo séparé `np4logs-community-rules`.
- Slack public + forum Discourse pour l'entraide.

### 11.6 Modèle SaaS commercial vs édition communautaire

| Capacité | Édition Community (AGPLv3) | Édition SaaS commerciale |
|---|---|---|
| DSL complet | ✅ | ✅ |
| Compilateur multi-SIEM | ✅ | ✅ |
| Runtime mono-nœud | ✅ | ✅ |
| Runtime multi-nœuds en HA | ✅ (à exploiter soi-même) | ✅ (managé) |
| Console web | ✅ basique | ✅ enrichie (dashboards, MITRE coverage) |
| Multi-tenant | ❌ (mono-tenant) | ✅ |
| BYOK | ❌ | ✅ Enterprise+ |
| Support 24/7 | ❌ communauté | ✅ |
| SLA contractuel | ❌ | ✅ |
| Bibliothèque MITRE étendue | ✅ basique | ✅ premium |
| Connecteurs sources/sinks enterprise | ✅ standards | ✅ + connecteurs SAP, ServiceNow, etc. |


---

## 12. Exigences non fonctionnelles

### 12.1 Performance

| Indicateur | Mode léger | Mode avancé |
|---|---|---|
| Temps de compilation d'une règle | ≤ 2 s | ≤ 2 s |
| Latence de déploiement d'une règle vers SIEM | ≤ 30 s | ≤ 30 s |
| Latence de déploiement d'une règle au runtime | N/A | ≤ 5 s sur 10 nœuds |
| Débit nominal par nœud runtime | N/A | ≥ 50 000 logs/s à 1 KB |
| Latence p95 traversée runtime | N/A | ≤ 50 ms |
| Latence détection sub-seconde | N/A | ≤ 500 ms |
| Empreinte mémoire par nœud runtime | N/A | ≤ 4 Go en charge nominale |

### 12.2 Disponibilité

- **SaaS commercial** : 99,9 % SLA sur le compilateur et le control plane (downtime cumulé ≤ 8h/an). 99,95 % sur le data plane runtime managé (downtime ≤ 4h/an). Le control plane down n'interrompt pas le data plane.
- **Édition Community** : best effort selon déploiement client.

### 12.3 Sécurité

- **Authentification** : OIDC/SSO entreprise ; MFA obligatoire pour rôles admin ; impersonation auditée.
- **Communications** : mTLS entre tous les composants internes (cert rotation 30 jours) ; TLS 1.3 minimum pour les API publiques.
- **Stockage** : chiffrement at-rest avec clés par tenant ; BYOK en Enterprise+ via KMS du client (AWS KMS, Azure Key Vault, GCP KMS, HashiCorp Vault).
- **Signature** : toutes les règles déployées sont signées (cosign + Git GPG) ; le runtime refuse une règle dont la signature n'est pas valide.
- **Audit** : log immuable (append-only avec hash chaining type Merkle) de tous les changements de catalogue, accès, modifications de configuration.
- **Supply chain** : SBOM (CycloneDX) publié à chaque release ; dépendances scannées (Snyk, Trivy) ; reproducible builds.

### 12.4 Conformité

- Plateforme SOC 2 Type II auditée annuellement.
- ISO 27001 visée d'ici 18 mois après lancement.
- Conformité RGPD by design, avec DPIA disponible pour les clients.
- Conformité NIS2 pour les opérateurs de services essentiels.
- HIPAA disponible en option Enterprise+ (US).

### 12.5 Évolutivité

- Le pipeline doit pouvoir scaler horizontalement par sharding sur la clé de register.
- Le DSL doit être extensible : ajout d'une nouvelle action ou d'un nouvel `extern` sans rupture du langage existant.
- Les schémas (OCSF, ECS, OTel) doivent évoluer indépendamment du DSL via des bibliothèques de headers versionnées.

### 12.6 Internationalisation

- UI traduite a minima en : anglais, français. Allemand et espagnol prévus en V1.x.
- Documentation officielle en anglais avec traductions communautaires acceptées.
- Messages d'erreur du compilateur internationalisés.

### 12.7 Accessibilité

- Console conforme WCAG 2.1 niveau AA.
- Compatibilité lecteurs d'écran majeurs (NVDA, JAWS, VoiceOver).

---

## 13. Parcours utilisateurs

### 13.1 Detection Engineer — création d'une règle portable

1. Ouvre VS Code avec l'extension NP4Logs.
2. Décrit en langage naturel le besoin : « détecter brute-force réussi sur les comptes O365 ». L'assistant LLM propose une ébauche DSL.
3. Affine la règle, choisit le schéma (`ocsf.authentication`).
4. Déclare les cibles : `targets: [sentinel, secops]`.
5. Le linter valide en temps réel ; l'IDE affiche en split la compilation KQL et YARA-L produites.
6. Lance `lp simulate brute_force.lp --dataset benchmarks/o365.jsonl` ; obtient precision/recall/timing par cible.
7. Commit + PR ; le CI vérifie typage, conflits, équivalence cross-cibles.
8. Le tier 3 review et approuve.
9. Promotion vers staging, puis prod, avec feature flag.

### 13.2 SOC Analyst tier 1 — investigation d'alerte

1. Reçoit notification d'incident dans Sentinel ou SecOps (selon source).
2. Ouvre l'incident, voit les champs enrichis et un lien `view trail in NP4Logs`.
3. Clique sur le lien ; la console NP4Logs affiche le trail complet : règles déclenchées, état du register au moment du match, transformations appliquées.
4. Comprend le contexte sans devoir corréler manuellement à travers plusieurs systèmes.

### 13.3 SOC Analyst tier 3 — injection ad-hoc

1. Pendant un incident actif, identifie un IoC.
2. Ouvre la console NP4Logs, va sur « Quick rules ».
3. Saisit la règle ad-hoc avec template (« mirror tout log mentionnant {ioc} pendant {duration} »).
4. La règle est validée en background ; un workflow d'approbation est déclenché si le TTL > 24h.
5. Approbation par le tier 3 lead → propagation immédiate au runtime.
6. Suivi en temps réel des matches dans la console.
7. Expiration automatique au TTL configuré.

### 13.4 DPO — réponse à une demande RGPD

1. Reçoit une demande de droit d'accès via le formulaire interne.
2. Se connecte à la console NP4Logs, va sur `Compliance > Subject access`.
3. Saisit l'identifiant de l'utilisateur (email, user ID).
4. Sélectionne la période, les workspaces concernés.
5. Lance l'export ; reçoit par email un dossier signé.
6. Vérifie le contenu, transmet à l'utilisateur.

### 13.5 Operator SaaS — gestion d'incident plateforme

1. Reçoit alerte « tenant X : taux de table-miss anormal ».
2. Ouvre la console admin SaaS, drill-down sur le tenant.
3. Voit que des logs d'un nouveau format arrivent et ne matchent aucune règle.
4. Contacte le platform admin du tenant.
5. Le platform admin déploie une nouvelle règle de classification.
6. Les métriques reviennent à la normale.

### 13.6 Contributeur OSS — premier patch

1. Découvre le projet via le site web.
2. Lit `CONTRIBUTING.md`, signe le CLA.
3. Trouve une issue taggée `good first issue`.
4. Fork, clone, fait sa modification, ouvre PR.
5. CI vérifie : tests, signature, conformité licence AGPLv3 sur les nouvelles deps.
6. Mainteneur review, merge.
7. Patch inclus dans la release suivante.


---

## 14. Critères d'acceptation

### 14.1 Critères globaux de la plateforme

- [ ] Les 8 cas d'usage prioritaires (UC-01 à UC-08) sont tous opérationnels en pré-production.
- [ ] Le mode léger et le mode avancé sont tous deux fonctionnels et documentés.
- [ ] Une règle DSL ciblée `[sentinel, secops]` se compile correctement dans les deux et passe la vérification d'équivalence sur le dataset de référence.
- [ ] L'importateur Sigma traite avec succès au moins 90 % des règles « stable » de SigmaHQ.
- [ ] L'IDE VS Code est publié sur le Marketplace et disponible.
- [ ] La documentation officielle couvre tous les UC et tous les parcours utilisateurs documentés.

### 14.2 Critères de performance MVP

- [ ] Une règle brute-force détecte le motif en < 500 ms p95 sur 50 k logs/s en mode avancé.
- [ ] Une règle brute-force est cohérente entre runtime, KQL Sentinel et YARA-L SecOps (parity-verified) sur le dataset de référence.
- [ ] Le volume ingéré dans Sentinel est réduit d'au moins 70 % sur le scénario de référence (Microsoft 365 + Entra ID + Azure Activity).
- [ ] Le déploiement à chaud d'une règle est < 5 s sur 10 nœuds runtime.

### 14.3 Critères de qualité et conformité

- [ ] Le trail INT-log est complet sur 100 % des logs sortants en mode avancé.
- [ ] L'export RGPD article 15 est testé et validé par un DPO externe.
- [ ] Les invariants RGPD sont vérifiés statiquement (test : injection d'une règle qui laisse fuiter un champ `pii` est refusée).
- [ ] Audit SOC 2 Type II en cours.

### 14.4 Critères OSS

- [ ] Repo public sur GitHub avec README, CONTRIBUTING, CODE_OF_CONDUCT, SECURITY.
- [ ] CLA en place via CLA Assistant.
- [ ] Pipeline CI public sur GitHub Actions.
- [ ] SBOM publié à chaque release.
- [ ] Slack ou Discord public actif.
- [ ] Premier release stable v1.0.0 publié sous AGPLv3.

---

## 15. Risques fonctionnels

| Risque | Impact | Probabilité | Mitigation |
|---|---|---|---|
| Le DSL est trop complexe pour les Detection Engineers actuels | Faible adoption | Élevée | Tutoriels, templates, mode « guided » dans l'IDE, assistant LLM, importateur Sigma pour démarrage rapide |
| Une règle filtre par erreur des logs critiques (mode avancé) | Perte de visibilité | Moyenne | Mode `dry-run` obligatoire avant production ; règles de table-miss surveillées ; rollback automatique |
| Cohérence DSL ↔ KQL/YARA-L : un log filtré en amont casse les requêtes des analystes en aval | Incidents non détectés | Moyenne | Catalogue partagé des champs ; tests d'équivalence cross-cibles ; monitoring de drift |
| Un GAFAM contourne l'AGPLv3 par interprétation | Perte de contrôle | Faible | CLA strict ; suivi juridique ; possibilité de relicensing si nécessaire |
| Une nouvelle version de OCSF / ECS / OTel introduit des breaking changes | Retravail des règles | Élevée | Politique de dépréciation 2 versions ; compat layer pendant transitions |
| Les SIEM cibles modifient leur API/langage | Régression du compilateur | Élevée | Tests d'intégration nightly contre les deux SIEM ; veille technique active |
| La communauté ne se développe pas | Échec OSS | Moyenne | Marketing technique (blog posts, talks conférences SecOps) ; partenariats avec MITRE, OCSF, Sigma |
| Tenant SaaS subit un incident isolé qui contamine d'autres tenants | Perte de confiance | Faible (mais critique) | Isolation forte (cgroups, namespaces, KMS par tenant) ; chaos engineering ; tests d'isolation |
| Coût d'exploitation SaaS supérieur aux revenus | Modèle économique non viable | Moyenne | Pricing tier sizing basé sur benchmarks ; monitoring du COGS par tenant |
| Latence du Log Ingestion API Sentinel > attendu | UC-02 dégradé | Moyenne | Webhook SOAR direct comme bypass ; mesure permanente |

---

## 16. Glossaire et références

### 16.1 Glossaire

- **AGPLv3** — GNU Affero General Public License v3, copyleft fort applicable au SaaS.
- **BYOK** — Bring Your Own Key : le client fournit ses propres clés de chiffrement.
- **CEP** — Complex Event Processing : détection de motifs sur flux d'événements.
- **CLA** — Contributor License Agreement.
- **Control plane** — Composant central qui pousse, modifie, retire les règles.
- **Data plane** — Plan d'exécution des règles à débit ligne.
- **DCR** — Data Collection Rule (Microsoft Sentinel).
- **DPO** — Data Protection Officer.
- **DSL** — Domain-Specific Language.
- **ECS** — Elastic Common Schema.
- **INT** — In-band Network Telemetry. Par extension, INT-log = trail embarqué.
- **KQL** — Kusto Query Language (Microsoft).
- **Management plane** — Gouvernance globale (catalogue, politiques, audit).
- **MITRE ATT&CK** — Référentiel de tactiques et techniques d'attaquants.
- **NIS2** — Directive européenne sur la cybersécurité (entrée en vigueur 2024).
- **OCSF** — Open Cybersecurity Schema Framework (Linux Foundation).
- **OIDC** — OpenID Connect.
- **OTel / OTLP** — OpenTelemetry / OpenTelemetry Protocol.
- **P4** — Programming Protocol-independent Packet Processors.
- **PISA** — Protocol Independent Switching Architecture.
- **Register** — Mémoire d'état partagée entre logs partageant une clé.
- **RGPD** — Règlement Général sur la Protection des Données (UE).
- **SBOM** — Software Bill of Materials.
- **SIEM** — Security Information and Event Management.
- **Sigma** — Format YAML de règles de détection portables (communauté).
- **SOAR** — Security Orchestration, Automation and Response.
- **Sink** — Destination de sortie d'un log après traitement.
- **SPL** — Search Processing Language (Splunk).
- **Table-miss** — Action par défaut quand un log ne matche aucune règle (OpenFlow).
- **Trail INT-log** — Historique de traitement embarqué dans chaque log.
- **UDM** — Unified Data Model (Google SecOps).
- **YARA-L 2.0** — Langage de règles de Google SecOps (héritier de YARA).

### 16.2 Références scientifiques principales

Le présent document est dérivé de l'étude bibliographique *« Traiter les logs et traces applicatives comme des paquets réseau »* (avril 2026), dont les références principales validées sont :

- Bosshart P. et al. (2014) — *P4: Programming Protocol-Independent Packet Processors*, ACM SIGCOMM CCR 44(3). Test of Time Award SIGCOMM 2024.
- Kohler T., Mayer R., Dürr F., Maaß M., Bhowmik S., Rothermel K. (2018) — *P4CEP: Towards In-Network Complex Event Processing*, NetCompute@SIGCOMM, arXiv 1806.04385, DOI 10.1145/3229591.3229593.
- Doenges R., Arashloo M.T., Bautista S., Chang A., Ni N., Parkinson S., Peterson R., Solko-Breslin A., Xu A., Foster N. (POPL 2021) — *Petr4: Formal Foundations for P4 Data Planes*, arXiv 2011.05948, DOI 10.1145/3434322. *(Auteurs corrigés par rapport au document source.)*
- McKeown N. et al. (2008) — *OpenFlow: Enabling Innovation in Campus Networks*, ACM SIGCOMM CCR 38(2).
- Ali S., Boufaied C., Bianculli D., Branco P., Briand L. (2025) — *A comprehensive study of machine learning techniques for log-based anomaly detection*, Empirical Software Engineering 30, DOI 10.1007/s10664-025-10669-3.
- Gupta A. et al. (SIGCOMM 2018) — *Sonata: Query-Driven Streaming Network Telemetry*.
- Kim C. et al. (2015) — *In-band Network Telemetry via Programmable Dataplanes*.

### 16.3 Documentation produits

- Microsoft Learn (2026) — Sentinel : NRT analytics rules (limite 50 règles, latence 2 min), Scheduled rules (5 min min), Data Collection Rules.
- Google Cloud (2026) — YARA-L 2.0 reference ; quotas Standard 1 000 single + 75 multi-event ; Enterprise +125 ; Enterprise+ +200 ; composite detections (preview).
- OCSF — schéma v1.3+, hébergé Linux Foundation depuis nov. 2024.
- OpenTelemetry — Logs Data Model spec.
- Sigma — pySigma framework, repo SigmaHQ, 48 backends en V1.

