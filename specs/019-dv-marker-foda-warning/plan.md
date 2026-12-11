# Implementation Plan: DR-DV-018 Domestic Violence Case Marker Without FODA – Warning

**Branch**: `dev/CRA-383` | **Date**: 2026-11-24 (refreshed 2026-12-01 for Jira v2; re-audited 2026-12-04; refreshed 2026-12-11 for Jira v4 / AC10) | **Spec**: [spec.md](spec.md)
**Input**: Feature specification from `specs/019-dv-marker-foda-warning/spec.md`

## Summary

Add validation rule `DR-DV-018` (priority `19000`) that raises a **DEFENDANT-level WARNING** for every
defendant–case combination where the case carries the Domestic Violence case marker, every offence for
that defendant on that case has a final (category `F`) result, at least one of those final results is
substantive (not in the 25-code excluded list — Jira v2 added `DNULL`), and no `FODA` result is present on any of those offences.

**Technical approach**: a new `DomesticViolenceFodaPreprocessor` (qualifier `dv-marker-foda-missing`)
groups offences by `(OffenceDto.defendantId, OffenceDto.caseUrn)` and emits one
`DomesticViolenceFodaContext` per group with five counts. A single CEL condition compares the counts.
Two new list fields are added to `PreprocessingDefinition` (`caseMarkerCodes`, `suppressingShortCodes`);
the existing `excludedFinalShortCodes` is reused. Plus YAML rule, Flyway seed `V1.020`, tests at
unit / IT / live-API level, `CRA-383.http`, README and CHANGELOG.

**Upstream dependency**: the request contract has no case markers today. `api-cp-crime-hearing-results-validator`
gains an optional `caseMarkers: string[]` on `OffenceDto` (see [contracts/offence-dto-case-markers.md](contracts/offence-dto-case-markers.md));
released as `27.02.CRA-383` and pinned as `api-hearing-results-validator` in `gradle/libs.versions.toml`.

## Technical Context

**Language/Version**: Java 25
**Primary Dependencies**: Spring Boot 4, `org.projectnessie.cel`, Lombok, Flyway, `api-cp-crime-hearing-results-validator` (DTOs)
**Storage**: PostgreSQL 15.3 — one new `validation_rule` row via `V1.020__insert_dr_dv_018.sql`
**Testing**: JUnit 5 + Mockito + AssertJ (unit); TestContainers + MockMvc via `IntegrationTestBase` (IT); RestTemplate live tests via `gradle api` (API)
**Target Platform**: Linux container on AKS
**Project Type**: Web service (Spring Boot REST, YAML/CEL rule engine)
**Performance Goals**: One O(offences + resultLines) pass; no external calls
**Constraints**: `gradle build` green — Checkstyle (Google, `maxWarnings=0`), PMD (`ignoreFailures=false`); TDD enforced by `qa` agent
**Scale/Scope**: Adds the 15th rule / 15th preprocessor; no throughput change

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-checked after Phase 1 design.*

| Principle | Status | Notes |
|-----------|--------|-------|
| I. YAML/CEL Rule-First | PASS | `DR-DV-018.yaml` holds marker codes, excluded list, FODA code, condition, severity, wording. A new preprocessor is needed (no existing type groups by case or reads case markers); once added, code lists are YAML-only changes. DTO change made upstream, as Principle I requires. |
| II. Constructor Injection & Immutable DTOs | PASS | Stateless `@Component`, no injected deps. Context is a record. |
| III. Layered Architecture & Data-Driven Dispatch | PASS | Registered by qualifier `dv-marker-foda-missing` through `PreprocessorRegistry`; `CelValidationRule` untouched. CEL stays a count comparison. |
| IV. Spec-Driven Build Loop | PASS | Spec → Plan → Tasks → Implement; `code-reviewer`, `qa`, `spec-validator` gate implementation. |
| V. HMCTS Standards | PASS | Gradle, Spring Boot 4, Java 25, `uk.gov.hmcts.cp`. No PII logged (defendant names never logged). |
| VI. Severity Ceiling, Never Promote | PASS | YAML `WARNING` is the maximum; seed row `severity='WARNING'`. |
| VII. SLF4J only | PASS | No `System.out` in prod or tests. |
| VIII. TDD | PASS (gate for tasks) | Each test class authored and seen failing before its production class. |

**Complexity Tracking**: no violations.

## Project Structure

### Documentation (this feature)

```text
specs/019-dv-marker-foda-warning/
├── plan.md                 ← this file
├── spec.md
├── research.md
├── data-model.md
├── quickstart.md
├── CRA-383.http            ← created during implementation (local manual tests, every AC)
├── contracts/
│   ├── offence-dto-case-markers.md
│   └── dr-dv-018-response.md
├── checklists/requirements.md
└── tasks.md                ← /speckit-tasks
```

### Source Code Changes

```text
# Upstream (separate repo: api-cp-crime-hearing-results-validator, branch dev/CRA-383)
src/main/resources/openapi/openapi-spec.yml                    [MODIFIED — OffenceDto.caseMarkers]

# This repo
gradle/libs.versions.toml                                      [MODIFIED — bump api-hearing-results-validator]

src/main/resources/rules/DR-DV-018.yaml                        [NEW]
src/main/resources/db/migration/V1.020__insert_dr_dv_018.sql   [NEW]

src/main/java/uk/gov/hmcts/cp/services/rules/cel/
├── PreprocessingDefinition.java                               [MODIFIED — caseMarkerCodes, suppressingShortCodes]
├── DomesticViolenceFodaContext.java                           [NEW]
└── DomesticViolenceFodaPreprocessor.java                      [NEW]

src/test/java/uk/gov/hmcts/cp/services/rules/cel/
├── DomesticViolenceFodaPreprocessorTest.java                  [NEW — AC1–AC7 grouping/counting]
├── DomesticViolenceFodaContextTest.java                       [NEW — CEL map, sets, unknown-set errors]
└── DomesticViolenceFodaRuleYamlTest.java                      [NEW — loads YAML, evaluates CEL per AC, exact wording]

src/test/java/uk/gov/hmcts/cp/config/ValidationRuleAutoConfigurationTest.java   [MODIFIED — preprocessor list, rule ids, 19_000]
src/test/java/uk/gov/hmcts/cp/integration/
├── DomesticViolenceFodaRuleIT.java                            [NEW — AC1–AC9 over MockMvc]
├── ValidationRulesControllerIntegrationTest.java              [MODIFIED — rule id list]
├── CrossRuleRegressionIntegrationTest.java                    [MODIFIED — rule id list]
└── ValidationControllerIntegrationTest.java                   [MODIFIED — rule id list]

src/apiTest/java/uk/gov/hmcts/cp/http/
├── DomesticViolenceFodaApiHttpLiveTest.java                   [NEW — AC1–AC9 over live HTTP]
└── ValidationRulesApiHttpLiveTest.java                        [MODIFIED — rule id list]

README.md                                                      [MODIFIED — Current Rules row]
CHANGELOG.md                                                   [MODIFIED — Unreleased/Added entry]
CLAUDE.md                                                      [MODIFIED — current-plan pointer]
```

**Structure Decision**: single Spring Boot project; additions only, no new packages.

## Phase 0: Research — Resolved

See [research.md](research.md). Key decisions:

1. **Case-marker transport** — optional `caseMarkers: string[]` (marker type codes) on `OffenceDto` (user decision 2026-11-24).
2. **Grouping key** — raw `OffenceDto.defendantId` + `caseUrn`; *not* the `masterDefendantId` dedupe used by other rules, because that would merge one person's separate cases (breaks AC7).
3. **Anchor / placement** — DEFENDANT-level issue, `affectedDefendants=[defendantId]`. CPP issues a per-case defendant id, so the id identifies both defendant and case; the UI already renders DEFENDANT-level warnings above that defendant's first offence. No response-contract change.
4. **Case is DV-marked** if *any* offence on that `caseUrn` (any defendant) carries a configured code, case-insensitive — tolerant of a caller populating markers on only some offences.
5. **Offence "finally resulted"** = has ≥1 category `F` line. **Substantive** = has ≥1 `F` line whose short code is not excluded. **FODA** matched on any category.
6. **Offences without `caseUrn`** are skipped (cannot be attributed to a case).
7. **Contexts emitted for every group** (not only DV-marked) so the full condition lives in YAML.

## Phase 1: Design & Contracts

- [data-model.md](data-model.md) — context record, `PreprocessingDefinition` fields, algorithm, YAML, SQL.
- [contracts/offence-dto-case-markers.md](contracts/offence-dto-case-markers.md) — upstream request change.
- [contracts/dr-dv-018-response.md](contracts/dr-dv-018-response.md) — response shape for this rule.
- [quickstart.md](quickstart.md) — build, run, manual verification.

### CEL condition

```text
dvMarkerCount > 0
  && finalOffenceCount == offenceCount
  && substantiveFinalOffenceCount > 0
  && fodaCount == 0
```

### AC → test traceability

| AC | Unit (preprocessor / YAML) | IT (`DomesticViolenceFodaRuleIT`) | API (`DomesticViolenceFodaApiHttpLiveTest`) | `.http` |
|----|----------------------------|-----------------------------------|---------------------------------------------|---------|
| AC1 single substantive final, no FODA → warn | ✔ | ✔ exact wording, DEFENDANT level, defendantId | ✔ | ✔ |
| AC2 mixed excluded + substantive → warn | ✔ | ✔ | ✔ | ✔ |
| AC3 interim-only offence / unresulted offence → none | ✔ (both variants) | ✔ (both) | ✔ | ✔ ×2 |
| AC4 all excluded → none | ✔ (+ parameterised over all 25 codes) | ✔ | ✔ | ✔ |
| AC5 FODA on one offence → none | ✔ (+ FODA case-insensitive, any category) | ✔ | ✔ | ✔ |
| AC6 no marker / other marker only → none | ✔ (both) | ✔ (both) | ✔ | ✔ ×2 |
| AC7 multi-defendant / multi-case → per combination | ✔ | ✔ (2 defs × 2 cases, mixed outcome) | ✔ | ✔ |
| AC8 WARNING, `isValid=true`; amend (add FODA) → cleared | ✔ (YAML severity) | ✔ (two calls) | ✔ (two calls) | ✔ |
| AC9 alongside other warnings (DR-CONV-006 offence-level) | ✔ (rule-level: DR-DV-018 + DR-CONV-006 `CelValidationRule` on one request) | ✔ | ✔ | ✔ |
| AC10 linked application offences ignored; application alone → none | ✔ (preprocessor + scenario) | ✔ | ✔ | ✔ ×2 |

Edge cases (unit only): null/empty request lists, blank `caseUrn`, null `caseMarkers`, marker code case-insensitivity,
offence with F + I lines counts as final, one warning per combination regardless of offence count,
result lines for offences not in `offences[]` ignored.

### Test fixture conventions

- Use a non-custodial substantive final result (`FO`, fine, category `F`) and `isConvicted: true` on offences, so
  no other rule fires in isolation tests (DR-CONV-006 fires on final non-excluded results without conviction;
  DR-SENT-001 on custodial results). AC9 deliberately sets `isConvicted: false` to co-trigger DR-CONV-006.
- Assertions filter issues by `ruleId == "DR-DV-018"` except in AC9, which asserts both rule ids present.
- Per design rules, **no** per-rule override / severity-ceiling IT.

### Refresh 2026-11-25 — Delivery & Test Coverage (spec DR-001..DR-006)

Fresh re-check against the Jira PDF found no functional drift. Gaps closed by this refresh:

| Req | Gap found | Plan |
|-----|-----------|------|
| DR-001 | AC9 had no unit test; unit ACs were only covered via preprocessor counts + CEL shapes, never through the real rule | New `DomesticViolenceFodaRuleScenarioTest`: real `CelValidationRule("rules/DR-DV-018.yaml")` with `PreprocessorRegistry` → `ValidationIssue` per AC1–AC9 (AC9 also runs `DR-CONV-006` with `NoConvictionPreprocessor` on the same request) |
| DR-002 | Excluded codes used `@MethodSource` (derived list); DV marker and FODA not parameterised | `@ParameterizedTest @ValueSource(strings = {…25 literal codes…})` + lower-case `@ValueSource`; `@ValueSource` for DV marker forms (`DV`, `dv`, ` Dv `) and non-DV markers; `@ValueSource` for FODA forms (`FODA`, `foda`, `Foda`) × `@EnumSource` category |
| DR-003 | YAML test compared the list with a test constant, not literally | Keep exact-list assertion, written literally from the Jira table |
| DR-004 | README counts to verify | Check rules table + rule/preprocessor counts (15 / 15) in README, CLAUDE.md, design_rules.md |
| DR-005 | — | Verify CHANGELOG entry present and accurate |
| DR-006 | — | `gradle jacocoTestReport`; confirm 100% line/branch on `DomesticViolenceFodaPreprocessor`, `DomesticViolenceFodaContext` |

## Post-design Constitution Re-check

All eight principles still PASS. The only Java change outside new classes is two additive record components on
`PreprocessingDefinition` (builder-based, backward compatible).

## Risks

| Risk | Mitigation |
|------|------------|
| Upstream release lags | Resolved — `27.02.CRA-383` released and pinned (2026-12-01). |
| Caller reuses one defendantId across two cases | Two identical-looking DEFENDANT warnings; documented in research.md; CPP issues per-case ids so not expected. |
| DV `markerTypeCode` ≠ `DV` | Closed — `DV` confirmed 2026-12-02; YAML list keeps any future change config-only. Excluded list settled by Jira v2 (25 codes). |
| Welsh wording | Owned by UI (all rules return English). |

### Refresh 2026-12-01 — Jira v2

Jira v2 diffed against v1: the only functional change is a 25th excluded result, `DNULL`
(Dismissed - proceedings deemed a nullity). AC1–AC9, warning condition, FODA suppression and wording unchanged.
No new design — config + test-oracle change only:

| Area | Change |
|------|--------|
| `DR-DV-018.yaml` | append `DNULL` to `excludedFinalShortCodes` (25 codes) |
| Unit — `DomesticViolenceFodaPreprocessorTest`, `DomesticViolenceFodaRuleYamlTest`, `DomesticViolenceFodaRuleScenarioTest` | literal `@ValueSource` lists and exact-list assertion gain `DNULL` (+ lower-case form) |
| IT — `DomesticViolenceFodaRuleIT` | `EXCLUDED_CODES` gains `DNULL`; parameterised AC2/AC4 and all-excluded-on-own-offence scenarios cover 25 codes |
| API — `DomesticViolenceFodaApiHttpLiveTest` | excluded-code list gains `DNULL` |
| `CRA-383.http` | AC2-all / AC4-all scenarios extended to 25 offences (+ substantive offence for AC2-all) |
| `CHANGELOG.md` | "24 excluded" → "25 excluded", `DNULL` named |
| Upstream | `api-hearing-results-validator = "27.02.CRA-383"` (released) |

Constitution re-check: unchanged — all PASS (YAML-first config change, Principle I).

### Refresh 2026-12-03 — PR #345 review + four-level re-check

Jira v2 re-read: no functional drift. The spec session 2026-12-03 pinned four edge cases raised in review
(no production-code change — the preprocessor already behaves this way; tests lock the interpretation):

| # | Edge case (spec) | AC | Expected |
|---|------------------|----|----------|
| E1 | FODA only on a **co-defendant's** offence on the same DV case | AC5 | warning for the defendant without FODA only |
| E2 | Same per-case defendant id on two DV cases, FODA on one case only | AC7 | one warning (the case without FODA) |
| E3 | DV marker as padded/lower-case code `" dv "` | AC6 | warning |
| E4 | DV marker given as display label `"Domestic Violence"` | AC6 | no warning |
| E5 | Offence whose only result line has no category | AC3 | no warning |
| E6 | Offence with both an `I` and an `F` line | AC3 / AC1 | warning (offence is final) |

Fresh four-level inventory (before this refresh):

| Edge | Unit preprocessor | Unit scenario | IT | API live | `.http` |
|------|-------------------|---------------|----|----------|---------|
| E1 | ✔ | ✔ | ✔ | ✘ | ✘ |
| E2 | ✔ | ✔ | ✔ | ✘ | ✘ |
| E3 | ✔ (`@ValueSource`) | ✘ | ✔ | ✘ | ✘ |
| E4 | ✔ (`@ValueSource`) | ✘ | ✔ | ✘ | ✘ |
| E5 | ✔ | ✔ | ✔ | ✘ | ✘ |
| E6 | ✔ | ✔ | ✔ | ✘ | ✘ |

Plan: close every ✘ — scenario test gains E3/E4; `DomesticViolenceFodaApiHttpLiveTest` and `CRA-383.http`
gain E1–E6. No production, YAML, SQL or contract change. Re-verify README (15 rules / 15 preprocessors,
DR-DV-018 row), CHANGELOG entry, and JaCoCo 100% line/branch on `DomesticViolenceFodaPreprocessor` /
`DomesticViolenceFodaContext`.

Constitution re-check: unchanged — all PASS (test-only refresh; Principle VIII satisfied as tests pin
existing behaviour and are each seen to fail under a targeted mutation of the preprocessor).

### Refresh 2026-12-03 (second pass) — independent AC audit

An independent read-only audit (Jira v2 PDF vs code, no reliance on these spec artifacts) confirmed: YAML holds
the 25 Jira codes in Jira order; wording verbatim; all four condition clauses implemented; every AC has at least
one test at unit / IT / API / `.http`. Partial-coverage gaps to close (test-only; no production/YAML/SQL change):

| # | Gap | AC | Levels to add |
|---|-----|----|---------------|
| G1 | DR-URG-008 co-trigger tests don't assert total warnings == 2 (other rules could also fire unnoticed) | AC9 | IT, API |
| G2 | "whatever results are on the other offences" only tested with `FO` on the other offence | AC3 | unit scenario (`@ValueSource`), IT (`@ValueSource`), API (`@ValueSource`), `.http` (one extra request) |
| G3 | "no case in the hearing has the DV marker" only covered indirectly (AC7b) | AC6 | unit scenario, IT, API, `.http` |
| G4 | FODA code forms parameterised only at preprocessor level | AC5 | unit scenario `@ValueSource` |
| G5 | `.http` AC2-all (25 excluded + `FO` in one request) has no IT/API counterpart | AC2 | IT, API |

Out of scope (unchanged): placement above the first offence and Welsh wording — UI-owned (spec Assumptions);
AC9 at unit level runs the two rules separately (research decision, IT/API assert the combined response);
inbound `shortCode` trimming — shared helper, separate ticket.

Constitution re-check: all PASS (test-only; Principle VIII via mutation verification of the new tests).

### Refresh 2026-12-04 — third fresh four-level audit (user request)

Four independent read-only audits (unit / IT / live API / `.http`), each judged against the Jira v2 text only,
confirmed every AC1–AC9 is covered at all four levels, the YAML holds the 25 Jira codes in Jira order, and the
wording is verbatim. No production, YAML, SQL or contract change. Remaining test-only gaps:

| # | Gap | AC | Levels to add |
|---|-----|----|---------------|
| H1 | Scenario test iterates excluded codes via `@MethodSource` (derived), not a literal `@ValueSource` (DR-002) | AC2/AC4 | unit scenario |
| H2 | Scenario test `isNotSameAs` assertion always passes; "never error" test does not check non-blocking | AC8/AC9 | unit scenario |
| H3 | AC9 never combined through the aggregator at unit level, and no request carries DV + defendant-level + offence-level warnings together | AC9 | unit (`DefaultValidationService` with real rules), IT, API, `.http` |
| H4 | AC6 "whatever results" only exercised with `FO` on a non-DV case | AC6 | unit scenario, IT, API (`@ValueSource`) |
| H5 | DV marker alongside another marker (`["VW","DV"]`) not tested | AC6 | unit scenario, IT, API, `.http` |
| H6 | Offence with only a non-FODA ancillary (`A`) line is not finally resulted | AC3 | unit scenario, IT, API |
| H7 | Same `defendantId` on two **qualifying** DV cases → one warning per case (engine does not dedupe warnings) | AC7 | unit scenario, IT, API, `.http` |
| H8 | Two different defendants on the same DV case both warned | AC7 | IT, API |
| H9 | `.http` has no response handlers — expectations only in titles | all | `.http` (`client.test` per request) |
| H10 | No live test reads the DR-DV-018 rule detail (severity WARNING, priority 19000, enabled) | AC8 | API |

Confirmed unchanged (all four auditors flagged, already decided 2026-12-03): an offence with both `I` and `F`
lines satisfies warning-condition clause 2 ("has a final result") and warns; AC3 applies only where an offence has
no `F` line.

Constitution re-check: all PASS (test-only; Principle VIII — new tests pin existing behaviour and are each seen to
fail under a targeted mutation of the preprocessor/YAML).

### Refresh 2026-12-04 (second pass) — final code review follow-ups

Final `/code-review` against Jira v2 (items 3–8; items 1–2, dependency pin and Flyway number, kept as-is by user):

| Item | Decision | Change |
|------|----------|--------|
| 3 F line with blank short code counted as substantive | Fix | `isSubstantive`: needs a non-blank, non-excluded code |
| 4 markers sent as labels silently never match | No change | Caller contract (BFF sends `markerTypeCode`) |
| 5 DV case without `caseUrn` never warns | No change (user: DV cases always have a URN) | — |
| 6 same `defendantId` on two DV cases → indistinguishable warnings | No change | Needs response-contract change; per-case ids make it unreachable |
| 7 `I`+`F` offence warns | No change | Decided 2026-12-03; BA sign-off |
| 8 result-line short code not trimmed | Fix | `PreprocessorHelper.upperOrNull` trims, blank → `null` (shared, all rules) |

Constitution re-check: all PASS (Principle I — YAML unchanged; VIII — helper and rule tests red before the fix / under mutation).

### Refresh 2026-12-11 — Jira v4 / AC10 (BA answers, Simon Bartlett)

Jira v4 changes: "in that hearing" wording (condition 2, AC1–AC4) and **new AC10** — offences of a court
application linked to the DV case and listed in the same hearing are ignored; an application heard on its own
never warns. AC3 confirmed unchanged; `I`+`F` on one offence "not a valid scenario"; FODA is an offence result.
"In that hearing" needs no change: the request only carries the hearing's offences.

**Caller analysis** (`team/CRA-383` of `cpp-ui-hearing` `results-validation.ts` and `cpp-context-hearing`
`ValidationRequestMapper`): application and court-order offences are sent in `offences[]` with the **linked
case's URN and case defendant id** — so today they join the case's `(defendantId, caseUrn)` group, and an
adjourned application suppresses the warning (AC10 fails). Both callers send them **without case markers**
(UI omits the field; backend sends `[]`), while every case offence carries its case's markers. The request
has no application flag.

**Decision (R-AC10)**: infer, validator-only, no contract change. Within each `(defendantId, caseUrn)` group
the preprocessor evaluates only offences whose **own** `caseMarkers` contain a configured DV code;
`dvMarkerCount = 1` iff the group has at least one such offence *(superseded 2026-12-11: only DV-marked offences form groups and `dvMarkerCount` was removed — tasks Phase 17)*; offences without it are skipped (they are
application / court-order offences, or the case is not DV-marked). The case-wide `findMarkedCases` lookup
(R5, "any offence on the URN marks the whole case") is removed — it is exactly what pulled application
offences in. `offenceCount` / `allOffenceIds` count only evaluated offences. YAML and CEL unchanged.

| Repo | Change |
|------|--------|
| validator | `DomesticViolenceFodaPreprocessor` per-offence marker filter; tests for AC10 at unit, scenario, IT, API and `.http`; tests built on R5 ("co-defendant's marker marks the case", differently formatted URN on the marker-only offence) rewritten to the new semantics |
| `cpp-ui-hearing` | spec test: application offence carries no `caseMarkers` even when the linked case is DV-marked (behaviour already correct, previously unpinned) |
| `cpp-context-hearing` | javadoc on `mapCourtApplication` naming the DR-DV-018 / AC10 dependency (already pinned by `ValidationRequestMapperTest.shouldMapEmptyCaseMarkersForCourtApplicationOffenceEvenWhenLinkedCaseIsMarked`) |

**Risk**: relies on the caller convention "markers on every case offence, none on application offences".
Both callers implement and (after this change) test it; an explicit `OffenceDto` application flag remains a
possible follow-up if a third caller appears. Offence-id collisions between a case offence and its
application copy are de-duplicated by both callers in favour of the case version (unchanged).

Constitution re-check: I PASS (YAML/CEL unchanged, logic stays a count in CEL); III PASS (registry dispatch
unchanged); VI PASS; VII PASS; VIII — AC10 tests written and seen red before the preprocessor change.

### Refresh 2026-12-11 (second pass) — `/code-review:review` nits

Groups are built from DV-marked offences only (no context otherwise); `offences: null` is treated as empty;
the always-true `offenceCount > 0` is dropped from the CEL condition (this pass also dropped `dvMarkerCount`; the third pass restored it for FR-013)
(`finalOffenceCount == offenceCount && substantiveFinalOffenceCount > 0 && fodaCount == 0`); short codes,
marker codes and case URNs use `strip()` (agrees with `isBlank()` on Unicode whitespace); the defendant id
is stripped for the group key and context. The shared trimming is a deliberate cross-rule change (spec
SC-003) pinned by one padded-code regression test per affected preprocessor. Tasks Phase 17.

### Refresh 2026-12-11 (third pass) — restore `dvMarkerCount` (FR-013, Principle I)

The second-pass removal of `dvMarkerCount` moved Jira warning-condition clause 1 ("the case has the Domestic
Violence case marker") from `DR-DV-018.yaml` into Java, contrary to Constitution Principle I (YAML/CEL
Rule-First, non-negotiable: condition expressions live in YAML so BAs can read them). Reverted:
`DomesticViolenceFodaContext` regains `dvMarkerCount` (always 1 for the DV-marked groups the preprocessor
builds — documented), `toCelContext()` exposes five variables, and the condition is again
`dvMarkerCount > 0 && finalOffenceCount == offenceCount && substantiveFinalOffenceCount > 0 && fodaCount == 0`
(replacing the comment-only note). Kept: DV-only grouping, `offences: null` guard, `strip()`, defendant-id
normalisation, removal of the always-true `offenceCount > 0` (implied by clause 3, not a Jira clause).
Tests: context test (five variables), YAML count-shape test restores "AC6 no DV marker" (`dvMarkerCount` 0
→ false) proving the CEL guard, preprocessor tests assert `dvMarkerCount` 1 on built contexts. Tasks Phase 18.
Constitution re-check: I now PASS (all four clauses in YAML); III, VI, VII, VIII PASS.
