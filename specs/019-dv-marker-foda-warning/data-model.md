# Data Model: DR-DV-018 (CRA-383)

## 1. Upstream request change — `OffenceDto.caseMarkers`

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `caseMarkers` | `List<String>` | no | Marker type codes of the prosecution case (`caseUrn`) this offence belongs to. Null/absent ⇒ no markers. |

Details: [contracts/offence-dto-case-markers.md](contracts/offence-dto-case-markers.md).

## 2. `PreprocessingDefinition` — new components

| Component | Type | Used by | Description |
|-----------|------|---------|-------------|
| `caseMarkerCodes` | `List<String>` | `DomesticViolenceFodaPreprocessor` | Case marker type codes that make a case DV-marked |
| `suppressingShortCodes` | `List<String>` | `DomesticViolenceFodaPreprocessor` | Result short codes whose presence suppresses the warning (FODA) |

Reused: `excludedFinalShortCodes` (non-substantive final results).

## 3. `DomesticViolenceFodaContext` (record, implements `RuleEvaluationContext`)

| Field | Type | Meaning |
|-------|------|---------|
| `defendantId` | `String` | Per-case defendant id (`OffenceDto.defendantId`) |
| `defendantName` | `String` | Full name from `defendants[]`, `"Unknown"` if absent |
| `caseUrn` | `String` | Case the group belongs to |
| `dvMarkerCount` | `long` | 1 — the group's offences carry the DV marker (always 1 for built contexts; states Jira clause 1 in YAML, FR-013) |
| `offenceCount` | `long` | Offences for defendant on case |
| `finalOffenceCount` | `long` | Of those, with ≥1 `F` line |
| `substantiveFinalOffenceCount` | `long` | Of those, with ≥1 non-excluded `F` line |
| `fodaCount` | `long` | Of those, with ≥1 suppressing (FODA) line |
| `allOffenceIds` | `List<String>` | Offence ids, ordered by `orderIndex` (nulls last), then input order |

- `toCelContext()` → `dvMarkerCount`, `offenceCount`, `finalOffenceCount`, `substantiveFinalOffenceCount`, `fodaCount`. `dvMarkerCount` is always 1 for the DV-marked groups the preprocessor builds; it stays so the YAML states Jira clause 1 (FR-013, Principle I).
- `getDefendantIdSet("defendantId")` → `[defendantId]`; other names → `IllegalArgumentException`.
- `getOffenceIdSet("allOffenceIds")` → `allOffenceIds`; other names → `IllegalArgumentException`.
- Overrides `defendantId()`.

Invariant: `substantiveFinalOffenceCount ≤ finalOffenceCount ≤ offenceCount`; `fodaCount ≤ offenceCount`.

## 4. `DomesticViolenceFodaPreprocessor`

Qualifier `dv-marker-foda-missing`.

```text
if offences null or empty → {}
markerCodes   = upperSet(config.caseMarkerCodes)
excluded      = upperSet(config.excludedFinalShortCodes)
suppressing   = upperSet(config.suppressingShortCodes)
linesByOffence = groupResultsByOffence(request)
groups  = offences with non-blank caseUrn and defendantId whose OWN caseMarkers (trim, upper) ∩ markerCodes ≠ ∅,
          grouped by (defendantId, caseUrn), insertion order
          // AC10: unmarked = application offence (or non-DV case) → no group, no context, no counting work
for each group:
   dvMarkerCount = 1
   for each offence: lines = linesByOffence[offenceId] (or [])
      final       = any line.category == F
      substantive = any line.category == F && upper(shortCode) ∉ excluded
      foda        = any upper(shortCode) ∈ suppressing
   emit context keyed "defendantId|caseUrn"
```

## 5. Rule YAML — `src/main/resources/rules/DR-DV-018.yaml`

```yaml
rule:
  id: "DR-DV-018"
  title: "Domestic Violence case finally resulted without FODA"
  description: >-
    Warns, per defendant per case, when a case carries the Domestic Violence case marker,
    every offence for the defendant on that case has a final (category F) result, at least
    one final result is substantive (not an excluded result), and FODA (Finding of Domestic
    Abuse) has not been entered on any of those offences. Advisory only; does not block
    sharing (CRA-383).
  priority: 19000
  enabled: true

  preprocessing:
    type: "dv-marker-foda-missing"
    caseMarkerCodes:
      - DV
    suppressingShortCodes:
      - FODA
    excludedFinalShortCodes:
      - WDRN
      - WDRNOFF
      - DISM
      - DINE
      - DINI
      - DISCH
      - DISC
      - CTROF
      - IREMFILE
      - ERR
      - ERRF
      - DHD
      - ONI
      - DCS
      - DCCFSA
      - DCCFSTA
      - CQUASH
      - IQUASH
      - RESTRAO
      - STAYP
      - RBBH
      - SOCOR
      - PDW
      - RBBO
      - DNULL

  conditions:
    - id: "AC1"
      name: "Domestic Violence case finally resulted without FODA"
      expression: >-
        dvMarkerCount > 0
        && finalOffenceCount == offenceCount
        && substantiveFinalOffenceCount > 0
        && fodaCount == 0
      severity: WARNING
      validationLevel: DEFENDANT
      messageTemplate: >-
        This case has a Domestic Violence case marker. Before sharing, check whether
        'Finding of Domestic Abuse (FODA)' should be added to the results.
      affectedDefendantSet: "defendantId"
      affectedOffenceSet: "allOffenceIds"
```

## 6. Seed migration — `V1.020__insert_dr_dv_018.sql`

```sql
INSERT INTO validation_rule (id, enabled, severity, updated_at, updated_by)
VALUES ('DR-DV-018', true, 'WARNING', now(), 'system');
```
