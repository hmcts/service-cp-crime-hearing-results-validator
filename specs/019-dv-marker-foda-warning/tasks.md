# Tasks: DR-DV-018 Domestic Violence Case Marker Without FODA – Warning (CRA-383)

**Input**: Design documents from `specs/019-dv-marker-foda-warning/`
**Prerequisites**: plan.md ✅, spec.md ✅, research.md ✅, data-model.md ✅, contracts/ ✅, quickstart.md ✅

**TDD is NON-NEGOTIABLE** (Constitution Principle VIII): each production class is preceded by a test task whose
tests compile and FAIL on an assertion (not a missing class) before the production code is written. Tests that guard
behaviour already implemented in an earlier story must be proven meaningful by a temporary mutation (break the branch,
see red, revert).

**Coverage target**: every AC at unit + IT + live API level, plus `CRA-383.http`; 100% line/branch coverage of
`DomesticViolenceFodaPreprocessor` and `DomesticViolenceFodaContext` in JaCoCo.

**Fixture conventions** (apply to every test task):
- Defendant `def-1` "Alex Smith", case `32DN1111111`, offences with `offenceCode: "TH68001"`, `orderIndex` set,
  `isConvicted: true`, `caseMarkers: ["DV"]` unless the scenario says otherwise.
- Substantive final result: `FO` category `F`. Excluded final: `WDRN` / `DISM` category `F`. Interim: `RI` category `I`.
  FODA: `FODA` category `A`.
- `courtType: "MAGISTRATES"`, `hearingDay: "2026-11-24"`.
- Isolation assertions filter by `ruleId == "DR-DV-018"`; AC9 sets `isConvicted: false` to co-trigger DR-CONV-006.
- Exact message: `This case has a Domestic Violence case marker. Before sharing, check whether 'Finding of Domestic Abuse (FODA)' should be added to the results.`
- Test method naming `{action}_{scenario}_should_{expectation}`, `@Nested` + `@DisplayName` per AC.

## Format: `[ID] [P?] [Story] Description`

## AC → test matrix

| AC | Unit | IT `DomesticViolenceFodaRuleIT` | API `DomesticViolenceFodaApiHttpLiveTest` | `.http` |
|----|------|------|------|------|
| AC1 | T013, T014, T051 | T015 | T037 | T040, T112 |
| AC2 | T013, T014, T051, T107 | T015 | T037 | T040, T112 |
| AC3 | T020, T052, T107 | T022, T110 | T037, T111 | T040, T112 |
| AC4 | T020, T021, T052, T107 | T022 | T037 | T040, T112 |
| AC5 | T020, T021, T052 | T022 | T037 | T040, T112 |
| AC6 | T020, T021, T052, T107 | T022, T110 | T037, T111 | T040, T112 |
| AC7 | T026, T053, T107 | T027, T110 | T037, T111 | T040, T112 |
| AC8 | T014, T051, T108 | T015 | T037, T111 | T040, T112 |
| AC9 | T054 (rule-level), T109 (aggregated via `DefaultValidationService`) | T031, T110 | T037, T111 | T040, T112 |

### Edge cases pinned by PR #345 review (spec Session 2026-12-03, plan Refresh 2026-12-03)

| Edge | AC | Unit preprocessor | Unit scenario | IT | API live | `.http` |
|------|----|-------------------|---------------|----|----------|---------|
| E1 co-defendant FODA, same case → warn def-1 only | AC5 | T090 | T090 | T090 | T093 | T094 |
| E2 same defendantId, 2 DV cases, FODA on one → 1 warning | AC7 | T090 | T090 | T090 | T093 | T094 |
| E3 marker `" dv "` → warn | AC6 | T056 | T091 | T090 | T093 | T094 |
| E4 marker `"Domestic Violence"` (label) → none | AC6 | T056 | T091 | T090 | T093 | T094 |
| E5 null-category line only → none | AC3 | T090 | T090 | T090 | T093 | T094 |
| E6 `I` + `F` on one offence → warn | AC3/AC1 | T013 | T090 | T090 | T093 | T094 |

### Second-pass audit gaps (plan Refresh 2026-12-03 second pass)

| Gap | AC | Unit scenario | IT | API live | `.http` |
|-----|----|---------------|----|----------|---------|
| G1 URG co-trigger asserts total warnings == 2 | AC9 | — (rules run separately, by design) | T101 | T102 | (title already states both) |
| G2 not-final offence vs any result on the other offence | AC3 | T099 | T101 | T102 | T103 |
| G3 several cases, none DV-marked → none | AC6 | T099 | T101 | T102 | T103 |
| G4 FODA forms at rule level (`@ValueSource`) | AC5 | T100 | — | — | — |
| G5 25 excluded + `FO` in one request → warn | AC2 | (T069 per-code) | T101 | T102 | existing AC2-all |

---

## Phase 1: Setup — Upstream contract (`caseMarkers` on `OffenceDto`)

**Purpose**: the request DTO must carry case markers before any code here can compile against them.

- [X] T001 In `../api-cp-crime-hearing-results-validator` create branch `dev/CRA-383` from upstream `main` (`git checkout main && git pull && git checkout -b dev/CRA-383`); do not touch the in-flight `dev/CRA-362-…` branch
- [X] T002 Add optional `caseMarkers` (array of string) to `OffenceDto` in `../api-cp-crime-hearing-results-validator/src/main/resources/openapi/openapi-spec.yml`, after `caseUrn`, with the description from `specs/019-dv-marker-foda-warning/contracts/offence-dto-case-markers.md`; run `gradle build` in that repo
- [X] T003 Publish locally: `gradle publishToMavenLocal -DAPI_SPEC_VERSION=26.35-cra-383` in the upstream repo; verify with `javap -cp ~/.m2/repository/uk/gov/hmcts/cp/api-cp-crime-hearing-results-validator/26.35-cra-383/*.jar uk.gov.hmcts.cp.openapi.model.OffenceDto | grep getCaseMarkers`
- [X] T004 Set `api-hearing-results-validator = "26.35-cra-383"` in `gradle/libs.versions.toml`; run `gradle compileJava compileTestJava` — must be green (DefendantDto `remandStatus` from 26.34 may also appear; it is additive)

**Checkpoint**: `OffenceDto.builder().caseMarkers(List.of("DV"))` compiles in this repo.

---

## Phase 2: Foundational — config schema, context record, rule wiring

**Purpose**: everything the story phases depend on. No user story work before this is done.

- [X] T005 Add `List<String> caseMarkerCodes` and `List<String> suppressingShortCodes` to the end of `PreprocessingDefinition` in `src/main/java/uk/gov/hmcts/cp/services/rules/cel/PreprocessingDefinition.java`, preceded by a comment `// Domestic-violence-FODA-specific fields (used by DomesticViolenceFodaPreprocessor)`; `@Builder` keeps existing callers compiling
- [X] T006 [P] Write failing `DomesticViolenceFodaContextTest` in `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaContextTest.java` (pattern: `ConditionalBailContextTest`): `toCelContext()` returns exactly the 5 keys `dvMarkerCount`, `offenceCount`, `finalOffenceCount`, `substantiveFinalOffenceCount`, `fodaCount` with the record's values; `getDefendantIdSet("defendantId")` → `[defendantId]`; `getOffenceIdSet("allOffenceIds")` → `allOffenceIds`; unknown set names on both → `IllegalArgumentException`; `defendantId()` and `defendantName()` return the record values. Compile against a stub record whose methods throw `UnsupportedOperationException`, run, confirm red *(Superseded 2026-12-11: `dvMarkerCount` removed; groups without a DV-marked offence produce no context — Phase 17.)*
- [X] T007 Implement `DomesticViolenceFodaContext` record in `src/main/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaContext.java` per `data-model.md` §3 (fields `defendantId, defendantName, caseUrn, dvMarkerCount, offenceCount, finalOffenceCount, substantiveFinalOffenceCount, fodaCount, allOffenceIds`; constants `DEFENDANT_ID_SET="defendantId"`, `ALL_OFFENCE_IDS_SET="allOffenceIds"`; Javadoc); T006 green *(Superseded 2026-12-11: `dvMarkerCount` removed; groups without a DV-marked offence produce no context — Phase 17.)*
- [X] T008 Create stub `DomesticViolenceFodaPreprocessor` `@Component` in `src/main/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaPreprocessor.java` with `public static final String QUALIFIER = "dv-marker-foda-missing"`, `type()` returning it, and `preprocess(...)` returning `Map.of()` (so YAML loads and tests fail on assertions, not exceptions)
- [X] T009 [P] Create `src/main/resources/rules/DR-DV-018.yaml` exactly as `data-model.md` §5 (priority `19000`, type `dv-marker-foda-missing`, `caseMarkerCodes: [DV]`, `suppressingShortCodes: [FODA]`, 24 `excludedFinalShortCodes`, one condition `AC1`, `severity: WARNING`, `validationLevel: DEFENDANT`, `affectedDefendantSet: "defendantId"`, `affectedOffenceSet: "allOffenceIds"`)
- [X] T010 [P] Create `src/main/resources/db/migration/V1.020__insert_dr_dv_018.sql`: `INSERT INTO validation_rule (id, enabled, severity, updated_at, updated_by) VALUES ('DR-DV-018', true, 'WARNING', now(), 'system');` (gaps V1.016–V1.019 are expected; other branches)
- [X] T011 Update rule registration tests (expect red until T008–T010 exist, then green):
  - `src/test/java/uk/gov/hmcts/cp/config/ValidationRuleAutoConfigurationTest.java` — add `new DomesticViolenceFodaPreprocessor()` to the preprocessor list, `"DR-DV-018"` to the rule-id list, `tuple("DR-DV-018", 19_000)` to the priority list, and change both `hasSize(14)` (lines ~93 and ~116) to `hasSize(15)`
  - `src/test/java/uk/gov/hmcts/cp/integration/ValidationRulesControllerIntegrationTest.java`, `CrossRuleRegressionIntegrationTest.java`, `ValidationControllerIntegrationTest.java` — append `"DR-DV-018"` after `"DR-DISQ-013"` in the rule-id lists; in `ValidationRulesControllerIntegrationTest.java` also change `hasSize(14)` → `hasSize(15)` and the comment "All 14 rules" → "All 15 rules"
  - `src/apiTest/java/uk/gov/hmcts/cp/http/ValidationRulesApiHttpLiveTest.java` — append `"DR-DV-018"` to the rule-id list, change `hasSize(14)` → `hasSize(15)` and "All 14 rules" → "All 15 rules"
  - Then `grep -rn "hasSize(14)\|14 rules" src/test src/apiTest` must return nothing
- [X] T012 Run `gradle test --tests "*ValidationRuleAutoConfigurationTest" --tests "*ValidationRulesControllerIntegrationTest" --tests "*DomesticViolenceFodaContextTest"` — green. Spawn `spec-validator` agent on `DR-DV-018.yaml` (schema, CEL compiles, `dv-marker-foda-missing` resolves, placeholders) — must return COMPLIANT

**Checkpoint**: rule loads at startup with a no-op preprocessor; context fully tested.

---

## Phase 3: User Story 1 — Warn when a DV case is finally resulted without FODA (P1) 🎯 MVP

**Goal**: AC1, AC2, AC8 — one DEFENDANT-level WARNING per qualifying defendant–case; non-blocking; cleared on amend.

**Independent Test**: POST one DV-marked case, one offence `FO` cat F, no FODA → `$.warnings` contains one
`DR-DV-018` issue, `validationLevel=DEFENDANT`, `affectedDefendants[0].defendantId=def-1`, exact message, `isValid=true`.

### Tests first (must be red against the stub)

- [X] T013 [P] [US1] Write `DomesticViolenceFodaPreprocessorTest` in `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaPreprocessorTest.java` (`@ExtendWith(MockitoExtension.class)` not needed — plain `new DomesticViolenceFodaPreprocessor()`; config built with `PreprocessingDefinition.builder()` using the YAML lists). `@Nested @DisplayName("AC1")`: single offence `FO` F + DV → one context keyed `def-1|32DN1111111` with counts `1,1,1,1,0`, `defendantName="Alex Smith"`, `allOffenceIds=[off-1]`. `@Nested @DisplayName("AC2")`: `WDRN` F + `FO` F → `1,2,2,1,0`. Plus: offence with `FO` F and `RI` I lines counts as final; `type()` returns `dv-marker-foda-missing`; `allOffenceIds` ordered by `orderIndex` (supply out of order, null `orderIndex` last). Confirm red
- [X] T014 [P] [US1] Write `DomesticViolenceFodaRuleYamlTest` in `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleYamlTest.java`: load `rules/DR-DV-018.yaml` with `RuleDefinitionLoader.load(...)`; assert id `DR-DV-018`, priority `19000`, enabled, type `dv-marker-foda-missing`, `caseMarkerCodes=[DV]`, `suppressingShortCodes=[FODA]`, `excludedFinalShortCodes` equals the 24 codes in order; single condition with `severity=WARNING` (AC8), `validationLevel=DEFENDANT`, `affectedDefendantSet=defendantId`, exact message text (normalise folded whitespace). Evaluate the expression with a real `CelExpressionEvaluator` over count maps: AC1 `1,1,1,1,0`→true, AC2 `1,2,2,1,0`→true, AC3 `1,2,1,1,0`→false, AC4 `1,2,2,0,0`→false, AC5 `1,1,1,1,1`→false, AC6 `0,1,1,1,0`→false, empty group `1,0,0,0,0`→false (`@ParameterizedTest @MethodSource`)
- [X] T015 [P] [US1] Write `DomesticViolenceFodaRuleIT` in `src/test/java/uk/gov/hmcts/cp/integration/DomesticViolenceFodaRuleIT.java` extending `IntegrationTestBase` (pattern: `DrugDrivingCourseReductionRuleIT`, POST `/api/validation/validate`, JSONPath filters on `ruleId=='DR-DV-018'`). `@Nested` AC1: one warning, `severity=WARNING`, `validationLevel=DEFENDANT`, `affectedDefendants[0].defendantId=def-1`, exact message, no other warnings, `$.errors` has no DR-DV-018, `isValid=true`. AC2: `WDRN` + `FO` → one warning. AC8: (a) same AC1 payload `isValid=true`; (b) second request = AC1 + `FODA` A on `off-1` → no DR-DV-018. Confirm red

### Implementation

- [X] T016 [US1] Implement `DomesticViolenceFodaPreprocessor.preprocess` per `data-model.md` §4 using `PreprocessorHelper.upperSet`, `upperOrNull`, `groupResultsByOffence`, `buildDefendantNames`: null-safe on `offences`, `resultLines`, `defendants`, `caseMarkers`, config lists; skip offences with blank `caseUrn`/`defendantId`; DV cases computed case-wide (any defendant); group key `defendantId + "|" + caseUrn` in a `LinkedHashMap`; sort group offences by `orderIndex` (nulls last, stable); trim+uppercase marker and short codes; return `Map<String, DomesticViolenceFodaContext>`. Class Javadoc explains why `masterDefendantId` dedupe is NOT used (AC7). No logging of names. T013 green
- [X] T017 [US1] Run `gradle test --tests "*DomesticViolenceFoda*"` — T013, T014, T015 green
- [X] T018 [US1] `gradle checkstyleMain checkstyleTest pmdMain pmdTest` — zero violations (use targeted `@SuppressWarnings` with reason comment only where existing preprocessors do, e.g. `PMD.AvoidInstantiatingObjectsInLoops`)

**Checkpoint**: MVP — the warning fires correctly end-to-end.

---

## Phase 4: User Story 2 — Suppress where the warning does not apply (P1)

**Goal**: AC3, AC4, AC5, AC6 — no DR-DV-018 issue.

**Independent Test**: each scenario below is a single request with zero `DR-DV-018` warnings.

- [X] T019 [US2] Mutation-check plan: for each T020 test, note the preprocessor branch it guards (final check / excluded check / FODA check / marker check) so it can be proven red by temporarily breaking that branch
- [X] T020 [P] [US2] Add to `DomesticViolenceFodaPreprocessorTest`: `@Nested` AC3 — (a) `FO` F + second offence `RI` I only → `finalOffenceCount=1, offenceCount=2`; (b) `FO` F + second offence with no lines → same. AC4 — `WDRN` F + `DISM` F → `substantiveFinalOffenceCount=0`. AC5 — `FO` F + `FODA` A on same offence → `fodaCount=1`; FODA on a *different* offence of the same defendant/case → `fodaCount=1`; lower-case `foda` counts. AC6 — no `caseMarkers` → `dvMarkerCount=0`; `caseMarkers: ["VW"]` → 0; `caseMarkers: [" dv "]` → 1; marker present only on another defendant's offence on the same case → 1 *(Superseded 2026-12-11: `dvMarkerCount` removed; groups without a DV-marked offence produce no context — Phase 17.)*
- [X] T021 [P] [US2] Add `@ParameterizedTest @ValueSource` over all 24 (25 since T068) excluded codes (and their lower-case forms) in `DomesticViolenceFodaPreprocessorTest`: single offence with that code F → `substantiveFinalOffenceCount=0`, `finalOffenceCount=1`
- [X] T022 [P] [US2] Add to `DomesticViolenceFodaRuleIT` `@Nested` classes AC3 (interim and unresulted variants), AC4 (`WDRN`+`DISM`), AC5 (FODA on second offence), AC6 (no markers; `["VW"]` other marker) — each asserts no `DR-DV-018` in `$.warnings` and `$.errors`
- [X] T023 [US2] Run `gradle test --tests "*DomesticViolenceFoda*"`; for each new test temporarily invert its guarded branch in `DomesticViolenceFodaPreprocessor` (T019), see red, revert — record "mutation verified" in the PR description

**Checkpoint**: all P1 ACs green at unit and IT level.

---

## Phase 5: User Story 3 — Evaluate per defendant and per case (P2)

**Goal**: AC7 — one warning per qualifying defendant–case combination only.

**Independent Test**: 2 defendants × 2 cases with mixed outcomes → warnings exactly for the qualifying pairs.

- [X] T024 [US3] Define the AC7 fixture once (reuse in T026/T027/T037/T040): cases `32DN1111111` (DV) and `32DN2222222` (DV); `def-1a` (case 1) and `def-1b` (case 2) share `masterDefendantId=master-1` (same person, two cases); `def-2` on case 1. Results: `def-1a` `FO` F → warn; `def-1b` `FO` F + `FODA` → no warn; `def-2` `RI` I → no warn
- [X] T025 [US3] Second AC7 fixture: same person on case 1 (DV, `FO` F) and case 3 `32DN3333333` (no marker, `FO` F) → warn for case 1 only
- [X] T026 [P] [US3] Add `@Nested` AC7 to `DomesticViolenceFodaPreprocessorTest`: T024 fixture yields 3 contexts keyed by `defendantId|caseUrn` with the expected counts (proves no `masterDefendantId` folding); T025 yields `dvMarkerCount` 1 and 0; one defendant with 3 qualifying offences on one case → exactly one context. Also: blank `caseUrn` offence skipped; result line for unknown `offenceId` ignored; result line whose `defendantId` differs from its offence's `defendantId` is still counted against the offence's owner (attribution by `offenceId` only, research.md R6); empty/null `offences` → empty map *(Superseded 2026-12-11: `dvMarkerCount` removed; groups without a DV-marked offence produce no context — Phase 17.)*
- [X] T027 [P] [US3] Add `@Nested` AC7 to `DomesticViolenceFodaRuleIT`: T024 → exactly one DR-DV-018 warning with `affectedDefendants[0].defendantId=def-1a`; T025 → exactly one warning, for the case-1 defendant id
- [X] T028 [US3] Run `gradle test --tests "*DomesticViolenceFoda*"`; mutation-verify T026 by temporarily keying groups by `masterDefendantId` (must go red), revert

**Checkpoint**: multi-defendant / multi-case behaviour proven.

---

## Phase 6: User Story 4 — Coexist with other warnings (P3)

**Goal**: AC9 — DR-DV-018 appears alongside other rules' warnings, none suppressed.

- [X] T029 [US4] Confirm (by reading `src/main/resources/rules/DR-CONV-006.yaml`) that `FO` F on an offence with `isConvicted: false` raises the OFFENCE-level DR-CONV-006 warning; if not, pick another co-triggering warning rule and record it in `research.md` R10
- [X] T030 [US4] Run the existing `CrossRuleRegressionIntegrationTest` unchanged apart from T011 — must stay green (SC-003: no change to other rules' output)
- [X] T031 [P] [US4] Add `@Nested` AC9 to `DomesticViolenceFodaRuleIT`: AC1 payload with `isConvicted: false` → `$.warnings` contains both a `DR-DV-018` (DEFENDANT, `def-1`) and a `DR-CONV-006` (OFFENCE, `off-1`) issue, each separate; total warnings == sum of the two rules' issues; `isValid=true`
- [X] T032 [US4] Run `gradle test --tests "*DomesticViolenceFodaRuleIT"` — green

---

## Phase 7: Live API tests and manual `.http` (all ACs)

- [X] T033 Bring up the stack per README (`gradle api` manages docker-compose); make sure the image is built from this branch with `V1.020` applied
- [X] T034 Read `src/apiTest/java/uk/gov/hmcts/cp/http/DrugDrivingCourseReductionApiHttpLiveTest.java` for the pattern (`RestTemplate`, `ObjectMapper`, `baseUrl = System.getProperty("app.baseUrl", "http://localhost:8082")`, `CJSCPPUID` header, no rule-state toggling)
- [X] T035 Build payload helpers in the new test class (private static builders for offence with `caseMarkers`, result line, defendant) to keep tests short
- [X] T036 Class Javadoc: rule enabled by its seed migration; this class never toggles rule state (design rules — the PATCH round-trip lives only in `ValidationRulesApiHttpLiveTest`)
- [X] T037 Create `DomesticViolenceFodaApiHttpLiveTest` in `src/apiTest/java/uk/gov/hmcts/cp/http/DomesticViolenceFodaApiHttpLiveTest.java` with one test per scenario: `ac1_single_substantive_final_should_return_defendant_warning` (exact message, DEFENDANT, `def-1`, `isValid=true`), `ac2_mixed_excluded_and_substantive_should_return_warning`, `ac3_interim_offence_should_not_return_warning`, `ac3_unresulted_offence_should_not_return_warning`, `ac4_all_excluded_should_not_return_warning`, `ac5_foda_present_should_not_return_warning`, `ac6_no_marker_should_not_return_warning`, `ac6_other_marker_should_not_return_warning`, `ac7_multi_defendant_multi_case_should_warn_only_qualifying_pairs` (T024 fixture), `ac7_same_person_two_cases_should_warn_per_case` (T025), `ac8_warning_does_not_block_and_clears_when_foda_added` (two calls), `ac9_should_return_alongside_conv_006_warning`
- [X] T038 Run `gradle api --tests "uk.gov.hmcts.cp.http.DomesticViolenceFodaApiHttpLiveTest"` and `--tests "uk.gov.hmcts.cp.http.ValidationRulesApiHttpLiveTest"` — green
- [X] T039 Read `specs/013-drug-driving-course-disq-error/CRA-345.http` for format (`@baseUrl = http://localhost:4550`, `@validateUrl`, `CJSCPPUID` header, AC section banners)
- [X] T040 Create `specs/019-dv-marker-foda-warning/CRA-383.http` with header comment (rule, marker codes, excluded list, FODA) and one request per scenario in T037 (12 requests), each titled `### ACn — <scenario> → <expected>`; plus a final `GET {{baseUrl}}/api/validation/rules/DR-DV-018` showing `severity=WARNING`, `priority=19000`
- [X] T041 Execute every request in `CRA-383.http` against `gradle bootRun` (port 4550) and check the expected outcome in each title

---

## Phase 8: Polish, docs and build loop

- [X] T042 [P] `README.md` — add `| DR-DV-018 | Domestic Violence case marker without FODA (Finding of Domestic Abuse) warning |` after the DR-DISQ-013 row in "Current Rules"
- [X] T043 [P] `CHANGELOG.md` — under `## [Unreleased]` / `### Added`, insert first: **DR-DV-018** entry (CRA-383): per defendant per case DEFENDANT-level WARNING at priority 19000 when the case has the DV marker (`caseMarkers` code `DV`), every offence has a category-F result, ≥1 is not one of the 24 (25 since T075) excluded results, and no `FODA`; non-blocking; requires `api-cp-crime-hearing-results-validator` with `OffenceDto.caseMarkers`
- [X] T044 [P] `CLAUDE.md` and `.claude/rules/design_rules.md` — add `DomesticViolenceFodaPreprocessor` to the registered-preprocessor list (fix the stale "twelve" count to the actual number of `ValidationPreprocessor` beans)
- [X] T045 `gradle build` — Checkstyle, PMD, unit + IT all green
- [X] T046 `gradle jacocoTestReport` — open `build/reports/jacoco/test/html`; `DomesticViolenceFodaPreprocessor` and `DomesticViolenceFodaContext` at 100% line and branch; add unit tests for any missed branch
- [X] T047 Build loop (`.claude/rules/workflow.md`): spawn `code-reviewer`, `qa`, `spec-validator` agents in parallel on the branch diff; apply fixes in the main thread; repeat until PASS / PASS / COMPLIANT
- [X] T048 Before merge: replace `26.35-cra-383` in `gradle/libs.versions.toml` with the released upstream version; re-run `gradle build` and `gradle api`
- [ ] T049 Open follow-ups with BA (excluded-list part closed by Jira v2 — see T068) (Simon Bartlett): ~~confirm DV `markerTypeCode` = `DV`~~ (confirmed 2026-12-02); confirm 24-code excluded list is complete (Jira table shows a trailing empty row after RBBO; should DR-DV-018 exclude `DNULL`? — answered by Jira v2: yes); confirm UI/BFF populates `caseMarkers` and owns the Welsh text
- [X] T050 Do NOT commit — leave staging/committing to the user (project memory)

---

## Phase 9: Refresh 2026-11-25 — Delivery & Test Coverage (spec DR-001..DR-006)

**Purpose**: fresh re-verification against the Jira PDF; close coverage gaps found in plan "Refresh 2026-11-25".
These tests guard behaviour that already exists, so each new test is proven meaningful by a temporary mutation
(break the guarded branch / YAML clause, see red, revert) instead of red-before-production.

### Rule-level unit suite (DR-001) — `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleScenarioTest.java`

Real `CelValidationRule("rules/DR-DV-018.yaml", new PreprocessorRegistry(List.of(new DomesticViolenceFodaPreprocessor())), new CelExpressionEvaluator(), new MessageTemplateResolver(helper), helper, mock(RuleOverrideService.class), new ValidationIssueRecorder(new SimpleMeterRegistry()))`
(pattern: `CelValidationRuleScenarioTest`); assert on `ValidationIssue` (ruleId, severity, validationLevel, message, affectedDefendants).

- [X] T051 [US1] `@Nested` AC1 (one WARNING, DEFENDANT, `def-1`, exact message), AC2 (`WDRN`+`FO` → one), AC8 (severity WARNING, no ERROR; same request + `FODA` → empty) in `DomesticViolenceFodaRuleScenarioTest.java`
- [X] T052 [US2] `@Nested` AC3 (interim / unresulted second offence), AC4 (`WDRN`+`DISM`), AC5 (FODA on second offence), AC6 (no markers / `VW` only) → empty, in the same file
- [X] T053 [US3] `@Nested` AC7: 2 defendants × 2 cases fixture → exactly `[def-1a]`; same person DV case + unmarked case → only DV case defendant id; same person two DV cases → two issues `[def-1a, def-1b]`
- [X] T054 [US4] `@Nested` AC9: second `CelValidationRule("rules/DR-CONV-006.yaml", registry with NoConvictionPreprocessor)` over the AC1 request with `isConvicted=false` → DR-DV-018 DEFENDANT issue AND DR-CONV-006 OFFENCE issue, both present, distinct

### Literal `@ValueSource` precondition tests (DR-002, DR-003) — `DomesticViolenceFodaPreprocessorTest.java`, `DomesticViolenceFodaRuleYamlTest.java`

- [X] T055 [US2] Replace the `@MethodSource` excluded-code test with `@ParameterizedTest @ValueSource(strings = {"WDRN", …, "RBBO"})` listing the 24 (25 since T068) Jira codes literally, plus a second `@ValueSource` with the lower-case forms → `finalOffenceCount=1, substantiveFinalOffenceCount=0`
- [X] T056 [US2] `@ParameterizedTest @ValueSource(strings = {"DV", "dv", " Dv ", "DV "})` → `dvMarkerCount=1`; `@ValueSource(strings = {"VW", "DVX", "D V", "", "Domestic Violence"})` → `dvMarkerCount=0` (proves code-not-label matching) *(Superseded 2026-12-11: `dvMarkerCount` removed; groups without a DV-marked offence produce no context — Phase 17.)*
- [X] T057 [US2] `@ParameterizedTest @ValueSource(strings = {"FODA", "foda", "Foda"})` FODA on the substantive offence → `fodaCount=1`; plus `@EnumSource(ResultLineDto.CategoryEnum.class)` FODA with each category → `fodaCount=1`
- [X] T058 [P] [US2] `DomesticViolenceFodaRuleYamlTest`: assert `excludedFinalShortCodes` equals the 24 (25 since T067) Jira codes written literally (not via `DomesticViolenceFodaPreprocessorTest.EXCLUDED_CODES`); `@ValueSource` over the 24 codes → each contained in the YAML list
- [X] T059 Mutation-verify T051–T058 (e.g. drop `&& fodaCount == 0` from YAML, drop one excluded code, remove `.trim()` in marker matching) — each produces red; revert

### Fresh four-level AC audit (DR-001)

- [X] T060 Fresh audit `DomesticViolenceFodaRuleIT` vs AC1–AC9 (Jira wording); add any missing scenario
- [X] T061 Fresh audit `DomesticViolenceFodaApiHttpLiveTest` vs AC1–AC9; add any missing scenario; run `gradle api --tests "uk.gov.hmcts.cp.http.DomesticViolenceFodaApiHttpLiveTest"`
- [X] T062 Fresh audit `specs/019-dv-marker-foda-warning/CRA-383.http` vs AC1–AC9 and the API test list (one request per API scenario)

### Docs and coverage (DR-004..DR-006)

- [X] T063 [P] Verify `README.md` lists DR-DV-018 and states rule/preprocessor counts (15/15); same counts in `CLAUDE.md` and `.claude/rules/design_rules.md`
- [X] T064 [P] Verify `CHANGELOG.md` Unreleased/Added DR-DV-018 entry (CRA-383), incl. upstream `OffenceDto.caseMarkers` dependency
- [X] T065 `gradle build` green; `gradle jacocoTestReport` → 100% line/branch on `DomesticViolenceFodaPreprocessor` and `DomesticViolenceFodaContext`
- [X] T066 `/code-review` on the branch diff; apply fixes; repeat until clean. Do NOT commit
  - Review 2026-11-25: 8 findings, no code change required — (1) version pin = T048; (2) `V1.020` intentional: V1.016–V1.019 are taken by in-flight branches CRA-337/363/362/38 (Flyway has no `outOfOrder`, so merge/deploy order must keep 016–019 ahead of 020 or renumber at merge); (3) `DNULL` not in Jira list → BA question in T049; (4) message wording is fixed by Jira, placement per case is UI-side; (5) blank caseUrn/defendantId skip is documented (research R7); (6) excluded-list duplication across DR-CONV-006/DR-DISQ-002 — accepted, per-rule YAML config; (7) `offenceCount > 0` redundant but harmless/defensive; (8) new/modified test files unstaged — user commits

## Phase 10: Refresh 2026-12-01 — Jira v2 (`DNULL` added as 25th excluded code)

**Purpose**: Jira v2 diffed against v1 (plan "Refresh 2026-12-01"): the only functional change is `DNULL`
(Dismissed - proceedings deemed a nullity) added to the excluded results. TDD: test oracles first (T067–T071 red),
then YAML (T072 green).

### Tests first (red)

- [X] T067 [P] [US2] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleYamlTest.java`: add `"DNULL"` to the literal exact-list assertion and to the `@ValueSource` of excluded codes (25 codes) → red until T072
- [X] T068 [P] [US2] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaPreprocessorTest.java`: add `"DNULL"` / `"dnull"` to the literal excluded-code `@ValueSource` lists (upper, lower, with-substantive-offence) and to the 24→25 code Javadoc; closes the excluded-list question in T049
- [X] T069 [P] [US2] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleScenarioTest.java`: add `"DNULL"` to the AC2/AC4 parameterised excluded codes and the every-excluded-code-on-its-own-offence fixture
- [X] T070 [P] [US2] `src/test/java/uk/gov/hmcts/cp/integration/DomesticViolenceFodaRuleIT.java`: add `"DNULL"` to `EXCLUDED_CODES` (AC2 each-code + substantive, AC4 each-code alone, AC4 all-codes-on-own-offence)
- [X] T071 [P] [US2] `src/apiTest/java/uk/gov/hmcts/cp/http/DomesticViolenceFodaApiHttpLiveTest.java`: add `"DNULL"` to the excluded-code list; update "24" comments to "25"
- [X] T072 Run `gradle test --tests "*DomesticViolenceFoda*"` — confirm DNULL cases fail for the right reason (assertion: warning raised / list mismatch), not compilation

### Implementation (green)

- [X] T073 [US2] `src/main/resources/rules/DR-DV-018.yaml`: append `- DNULL` to `excludedFinalShortCodes`; re-run T072 → green

### Manual + docs

- [X] T074 [P] [US2] `specs/019-dv-marker-foda-warning/CRA-383.http`: AC2-all → 25 excluded offences (off-1..off-25, `DNULL` on off-25) + `FO` on off-26; AC4-all → 25 excluded offences (off-1..off-25); update titles
- [X] T075 [P] `CHANGELOG.md`: DR-DV-018 entry "24 excluded" → "25 excluded", name `DNULL` in the examples
- [X] T076 [P] Verify `README.md` / `CLAUDE.md` / `.claude/rules/design_rules.md` still state 15 rules / 15 preprocessors and list DR-DV-018 / `DomesticViolenceFodaPreprocessor` (no change expected)

### Fresh four-level AC audit + quality gates

- [X] T077 Fresh audit: AC1–AC9 (Jira v2 wording) × {unit, IT, API live, `.http`}; record matrix in this file; add any missing scenario
- [X] T078 `gradle build` green (Checkstyle, PMD, unit + IT)
- [X] T079 `gradle jacocoTestReport` → 100% line/branch on `DomesticViolenceFodaPreprocessor`, `DomesticViolenceFodaContext`
- [X] T080 `gradle api --tests "uk.gov.hmcts.cp.http.DomesticViolenceFodaApiHttpLiveTest"` (needs Docker) — or record as not run
  - Results 2026-12-01: T072 red for the right reason (IT `excluded "DNULL" only` → AssertionError, DR-DV-018 raised); T073 green.
    `gradle clean build` 1699 tests, 0 failures; Checkstyle + PMD clean. JaCoCo: `DomesticViolenceFodaPreprocessor` 56/56 lines, 42/42 branches;
    `DomesticViolenceFodaContext` 13/13, 4/4. `gradle api`: `DomesticViolenceFodaApiHttpLiveTest` 65/65, `ValidationRulesApiHttpLiveTest` 4/4.
    T077 audit: AC1–AC9 each covered at unit, IT, API live and `.http` (AC2-all 25+FO, AC4-all 25) — no gaps.
- [X] T081 `/code-review` on the branch diff; apply fixes; repeat until clean. Do NOT commit
  - Review 2026-12-01: 10 findings. Fixed: stale "24" in completed tasks annotated; CHANGELOG wording; spec claim that
    DR-CONV-006/DR-DISQ-002 exclude `DNULL` — later found to be TRUE (lower-case `dnull`; case-sensitive grep missed it) and restored 2026-12-02. Left for user decision: caseUrn trim/normalise
    in grouping; debug log for skipped offences; `DNULL` alignment in other rules (out of scope); V1.020 numbering vs
    in-flight CRA-337/362/363/38 (unchanged from 2026-11-25); `27.02.CRA-383` pin naming. Not changing: `offenceCount > 0` *(Superseded 2026-12-11: `offenceCount > 0` dropped from the CEL condition — Phase 17.)*
    (defensive), double line stream (negligible), literal code lists (required by DR-002).

## Phase 11: Code-review follow-ups 2026-12-02 (user: "fix 1, 2, 3")

- [X] T082 [P] [US3] Red: `DomesticViolenceFodaPreprocessorTest` `@Nested CaseUrnNormalisation` — `@ValueSource` URN forms (`32dn1111111`, ` 32DN1111111`, `32DN1111111 `, ` 32Dn1111111 `) join the co-defendant's DV-marked case; same defendant's differently formatted URNs form one group; different URNs stay separate
- [X] T083 [P] Red: `DomesticViolenceFodaPreprocessorTest` EdgeCases — skipped offences (no `caseUrn` / no `defendantId`) each logged once at DEBUG with offence id, no PII (logback `ListAppender`) — *removed 2026-12-02 (user): debug logging dropped, test deleted*
- [X] T084 [P] Red: `EndorsableOffencePreprocessorTest` — baseline gains `DNULL`; `@ValueSource {"DNULL","dnull","DNull"}` DNULL-only → `qualifyingCount=0`
- [X] T085 Green: `DomesticViolenceFodaPreprocessor` — `normaliseCaseUrn` (trim + upper-case `Locale.ROOT`) for group key, marked-case set and context `caseUrn`; ~~`@Slf4j` DEBUG on skip~~ (removed 2026-12-02 — skips are silent, consistent with other preprocessors)
- [X] T086 Green: `src/main/resources/rules/DR-END-012.yaml` — append `DNULL` to `excludedFinalShortCodes`
- [X] T087 [P] IT/API/.http: `DomesticViolenceFodaRuleIT` + `DomesticViolenceFodaApiHttpLiveTest` AC7d (co-defendant marker, URN ` 32dn1111111 `) and `CRA-383.http` AC7d; `EndorsableOffenceRuleIT` + `EndorsableOffenceApiHttpLiveTest` DNULL-only, `CRA-336.http` US2-AC3b
- [X] T088 [P] Docs: CHANGELOG (DR-DV-018 URN/log note; DR-END-012 Changed entry), spec 019 edge cases + session, spec 012 FR-004
- [X] T089 `gradle build`, `jacocoTestReport`, `gradle api` (DV + endorsable live tests)
  - Results 2026-12-02: red confirmed for T082–T084 (assertion failures); `gradle build` 1712 tests, 0 failures, Checkstyle + PMD clean
    (one PMD AvoidDuplicateLiterals in the API test fixed via `DEF_2`). JaCoCo: `DomesticViolenceFodaPreprocessor` 62/62 lines, 44/44 branches;
    `DomesticViolenceFodaContext` 13/13, 4/4. `gradle api`: DV 66/66, endorsable 8/8, rules list 4/4.

---

## Phase 12: Refresh 2026-12-03 — PR #345 review edge cases (E1–E6) at every level

**Purpose**: close the ✘ cells of the plan "Refresh 2026-12-03" inventory. Test-only — the preprocessor already
behaves this way, so each new test is proven meaningful by a temporary mutation (see T095), not red-before-production.

- [X] T090 [US2] [US3] PR #345 fixes (committed in 3703945): `DomesticViolenceFodaPreprocessorTest` E1/E2/E5; `DomesticViolenceFodaRuleScenarioTest` E1/E2/E5/E6; `DomesticViolenceFodaRuleIT` E1–E6
- [X] T091 [P] [US2] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleScenarioTest.java` `Ac6NoDvMarker`: E3 `" dv "` → `assertSingleDvWarning(def-1)`; E4 `"Domestic Violence"` → empty
- [X] T092 [P] [US2] `DomesticViolenceFodaRuleScenarioTest.java` `Ac6NoDvMarker`: `@ParameterizedTest @ValueSource` over non-DV marker forms (`VW`, `YC`, `DVX`, `D V`, `Domestic Violence`) → no issue, and DV forms (`DV`, `dv`, ` dv `) → one warning — rule-level counterpart of T056
- [X] T093 [P] [US2] [US3] `src/apiTest/java/uk/gov/hmcts/cp/http/DomesticViolenceFodaApiHttpLiveTest.java`: add E1 (`ac5_foda_on_co_defendant_offence_should_warn_only_defendant_without_foda`), E2 (`ac7_same_defendant_id_two_dv_cases_foda_on_one_should_warn_once`), E3 (`ac6_padded_lower_case_dv_marker_should_return_warning`), E4 (`ac6_dv_display_label_should_not_return_warning`), E5 (`ac3_null_category_line_should_not_return_warning`), E6 (`ac3_interim_and_final_on_same_offence_should_return_warning`)
- [X] T094 [P] [US2] [US3] `specs/019-dv-marker-foda-warning/CRA-383.http`: one request per E1–E6 (`AC5b`, `AC7e`, `AC6c`, `AC6d`, `AC3c`, `AC3d`) with expected outcome in the `###` title, mirroring T093
- [X] T095 Mutation-verify: (a) count FODA case-wide instead of per group → E1 red; (b) key FODA by defendant only → E2 red; (c) treat `null` category as final → E5 red; revert each
- [X] T096 [P] Verify `README.md` (15 rules / 15 preprocessors, DR-DV-018 row), `CLAUDE.md`, `.claude/rules/design_rules.md`, `CHANGELOG.md` DR-DV-018 entry — update only if drifted
- [X] T097 `gradle build` green; `gradle jacocoTestReport` → 100% line/branch on `DomesticViolenceFodaPreprocessor`, `DomesticViolenceFodaContext`; `gradle api --tests "uk.gov.hmcts.cp.http.DomesticViolenceFodaApiHttpLiveTest"` (needs Docker — record if not run)
  - Results 2026-12-03: mutations M1 (FODA counted request-wide), M2 (null category = final), M3 (any `I` line = not final) each red in
    `DomesticViolenceFodaPreprocessorTest`, `DomesticViolenceFodaRuleScenarioTest` and `DomesticViolenceFodaRuleIT`; reverted.
    `gradle build` green: 1736 unit+IT tests, Checkstyle + PMD clean (one PMD AvoidDuplicateLiterals in the API test fixed via `FODA`/`ANCILLARY`).
    JaCoCo: `DomesticViolenceFodaPreprocessor` 56/56 lines, 38/38 branches; `DomesticViolenceFodaContext` 13/13, 4/4.
    `gradle api`: DV live 72/72, all API 172/172. `CRA-383.http` gains AC3c, AC3d, AC5b, AC6c, AC6d, AC7e; header list gains `DNULL`.
- [X] T098 `/code-review` on the branch diff; apply fixes; repeat until clean. Do NOT commit — ran 2026-12-03: 8 findings triaged, none in new code; shortCode trim (shared helper) deferred to a separate ticket; Flyway ignored per user

---

## Phase 13: Refresh 2026-12-03 (second pass) — independent AC audit gaps G1–G5

**Purpose**: close the partial-coverage gaps from the independent audit. Test-only; each new test proven by mutation (T104).

- [X] T099 [P] [US2] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleScenarioTest.java`: AC3 `@ParameterizedTest @ValueSource(strings = {"FO", "IMP", "WDRN", "FODA"})` — off-1 resulted with the value (category F, or A for FODA), off-2 interim `RI` only → no issue (G2); AC6 two defendants on two unmarked cases, all `FO` → no issue (G3)
- [X] T100 [P] [US2] `DomesticViolenceFodaRuleScenarioTest.java` AC5: `@ParameterizedTest @ValueSource(strings = {"FODA", "foda", "Foda"})` FODA on the defendant's offence → no issue (G4)
- [X] T101 [P] [US2] [US4] `src/test/java/uk/gov/hmcts/cp/integration/DomesticViolenceFodaRuleIT.java`: AC3 `@ValueSource` other-offence results (G2); AC6 two unmarked cases (G3); AC2 all 25 excluded on off-0..off-24 + `FO` on off-25 → one warning for `def-1` (G5); AC9 URG → `$.warnings` hasSize(2) (G1)
- [X] T102 [P] [US2] [US4] `src/apiTest/java/uk/gov/hmcts/cp/http/DomesticViolenceFodaApiHttpLiveTest.java`: same four scenarios as T101 (G1, G2, G3, G5)
- [X] T103 [P] [US2] `specs/019-dv-marker-foda-warning/CRA-383.http`: `AC3e` (off-1 `IMP`, off-2 `WDRN`, off-3 `RI` interim → no DR-DV-018) and `AC6e` (two defendants, two unmarked cases, all `FO` → no DR-DV-018)
- [X] T104 Mutation-verify: (a) count only the first offence's finality → G2 red; (b) treat any case as DV-marked → G3 red; revert
- [X] T105 `gradle build` green; `gradle jacocoTestReport` 100% line/branch on `DomesticViolenceFodaPreprocessor`/`DomesticViolenceFodaContext`; `gradle api` DV live green
  - Results 2026-12-03 (second pass): U1 — `FODA` dropped from the G2 value list (it suppresses on its own; AC5 covers it), G2 uses
    `FO`, `IMP`, `COEW`, `WDRN`, `DISM`. U2 mutation (any substantive final ⇒ every offence final) red in G2 scenario + IT; "every case
    DV-marked" mutation red in G3 scenario + IT; reverted. `gradle build` green: 1752 unit+IT, Checkstyle + PMD clean (two
    AvoidDuplicateLiterals in the API test fixed via `WITHDRAWN` / `OFF_PREFIX`); `gradle api` 179/179 (DV live 79/79).
    JaCoCo: `DomesticViolenceFodaPreprocessor` 56/56 lines, 38/38 branches; `DomesticViolenceFodaContext` 13/13, 4/4.
- [X] T106 `/code-review` on the working-tree diff; apply fixes; repeat until clean. Do NOT commit — ran 2026-12-03: 8 findings; applied: compute normalised caseUrn once per group (DomesticViolenceFodaPreprocessor); rest triaged (by design / pre-existing shared helper / Flyway ignored per user)

---

## Phase 14: Refresh 2026-12-04 — third fresh four-level audit gaps H1–H10

**Purpose**: close the gaps from plan "Refresh 2026-12-04". Test-only (no production / YAML / SQL change); each new behavioural test proven by mutation (T113).

- [X] T107 [P] [US2] [US3] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleScenarioTest.java`: (H1) replace the two `@MethodSource("excludedCodes")` tests with literal `@ValueSource(strings = {…25 Jira codes…})`; (H4) AC6 `@ValueSource {"FO","IMP","WDRN","DISM","RI"}` on an unmarked case → no issue; (H5) AC6 markers `["VW","DV"]` → one warning; (H6) AC3 off-2 with only a non-FODA ancillary line (`category A`) → no issue; (H7) AC7 same `defendantId` on two qualifying DV cases → two warnings, both `def-1`
- [X] T108 [US1] `DomesticViolenceFodaRuleScenarioTest.java` (H2): delete the always-true `isNotSameAs` assertion in the AC9 test (assert distinct rule ids / levels instead); rename `evaluate_qualifyingRequest_should_return_warning_only_never_error` so its name matches what it checks
- [X] T109 [US4] New `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaAggregationTest.java` (H3, H2): real `DefaultValidationService` over real `CelValidationRule`s DR-DV-018 + DR-CONV-006 + DR-URG-008; one request (CROWN, bail `B`, `isConvicted=false`, DV case, `FO`) → `isValid=true`, errors empty, three separate warnings (DV DEFENDANT, URG DEFENDANT, CONV OFFENCE); same request + FODA → DV warning gone, other two unchanged (AC8)
- [X] T110 [P] [US2] [US3] [US4] `src/test/java/uk/gov/hmcts/cp/integration/DomesticViolenceFodaRuleIT.java`: H3 combined three-warning request; H4 `@ValueSource` results on unmarked case; H5 `["VW","DV"]`; H6 ancillary-only offence; H7 same defendantId two qualifying cases → 2 warnings; H8 two defendants on the same DV case both warned
- [X] T111 [P] [US2] [US3] [US4] `src/apiTest/java/uk/gov/hmcts/cp/http/DomesticViolenceFodaApiHttpLiveTest.java`: same scenarios as T110 (H3–H8); (H10) `GET /api/validation/rules/DR-DV-018` → severity WARNING, priority 19000, enabled (read-only; no rule toggling)
- [X] T112 [P] `specs/019-dv-marker-foda-warning/CRA-383.http`: (H9) add a `> {% client.test(...) %}` handler to every request asserting the DR-DV-018 warning count / `defendantId` (and `isValid`, other rule ids where relevant); new requests `AC3f` (ancillary-only offence), `AC6f` (`["VW","DV"]`), `AC7f` (same defendantId, two qualifying cases → 2), `AC7g` (two defendants same DV case → 2), `AC9c` (DV + URG + CONV together)
- [X] T113 Mutation-verify: (a) treat any line (any category) as final → H6 red; (b) match only the first marker in `caseMarkers` → H5 red; (c) dedupe contexts by `defendantId` → H7 red; revert each
- [X] T114 `gradle build` green (Checkstyle, PMD); `gradle jacocoTestReport` 100% line/branch on `DomesticViolenceFodaPreprocessor` / `DomesticViolenceFodaContext`; `gradle api` DV live green (needs Docker — record if not run)
- [X] T115 [P] Verify README (15 rules / 15 preprocessors, DR-DV-018 row), CHANGELOG entry, CLAUDE.md, design rules — update only if drifted
  - Results 2026-12-04: 6 new tests red under their mutations (`gradle test` has `failFast`, so each target run on its own):
    M-a any categorised line final → H6 scenario + IT red; M-b first marker only → H5 scenario + IT red; M-c group by
    defendant only → H7 scenario + IT red; AC1 control stays green under all three (mutations compile); reverted.
    `gradle clean build` green: 1776 unit+IT, Checkstyle + PMD clean (one AvoidDuplicateLiterals in the API test fixed
    via `DISMISSED`). JaCoCo: `DomesticViolenceFodaPreprocessor` 56/56 lines, 38/38 branches; `DomesticViolenceFodaContext`
    13/13, 4/4. `gradle api` 191/191 (DV live 91/91). `CRA-383.http`: 32 requests, each with a `client.test` handler; run
    against a fresh `docker compose up --build` stack → 32/32 pass. (A first run without `--build` reused a stale
    2026-11-25 image and failed AC4-all / AC7d — documented in the `.http` header and quickstart.) README / CHANGELOG
    unchanged (no rule/preprocessor/behaviour change).
- [X] T116 `/code-review` on the working-tree diff; apply fixes; repeat until clean. Do NOT commit

---

## Phase 15: Final code review follow-ups 2026-12-04 (items 3 and 8; user: "fix all necessary from 3 to 8")

- [X] T117 [P] Red: `PreprocessorHelperTest` — `upperOrNull` trims / blank → null; `hasUpperCode` matches padded line codes, blank → false
- [X] T118 Green: `PreprocessorHelper.upperOrNull` trims and maps blank to `null` (shared helper, all rules)
- [X] T119 [P] [US2] Red: `DomesticViolenceFodaPreprocessorTest` — F line with null/blank short code is final but not substantive; padded line codes match excluded/suppressing sets
- [X] T120 [US2] Green: `DomesticViolenceFodaPreprocessor.isSubstantive` — non-blank, non-excluded code required
- [X] T121 [P] [US2] Rule/IT/API/`.http`: scenario (blank code + WDRN, padded excluded, padded FODA), IT + API (`""`, `" "`, `" DNULL "` with WDRN; `" foda "`), `.http` AC4b / AC5c
- [X] T122 Item 5 (no-URN DV case) implemented then reverted on user decision — DV cases always carry a URN; tests and `.http` AC1b/AC3g removed
- [X] T123 Mutation-verify, full build, API, `.http`, coverage
  - Results: M3 (blank code substantive) → scenario + IT red; M8 (no trim) → scenario + IT red; restored. `gradle clean build`
    green: 1806 unit+IT, Checkstyle + PMD clean. `gradle api` 195/195 (DV 95/95). `CRA-383.http` 34/34 against a fresh
    `--build` stack. JaCoCo: `DomesticViolenceFodaPreprocessor` 58/58 lines, 42/42 branches; `DomesticViolenceFodaContext`
    13/13, 4/4; `PreprocessorHelper` changed lines fully covered (remaining gaps pre-existing).

## Phase 16: Refresh 2026-12-11 — Jira v4 / AC10 linked court application offences (US5, P2)

**Goal**: AC10 — offences of a court application linked to a DV case (sent by callers with the case's URN and
defendant id but no case markers) are ignored; an application heard on its own never warns. Decision R-AC10
(research.md): evaluate only offences whose own `caseMarkers` carry a DV code; drop the case-wide marker
lookup (R5). YAML/CEL unchanged.

**Independent Test**: DV case offence `FO` (F) + application offence for the same `defendantId`/`caseUrn` with no
`caseMarkers` and an interim result → exactly one DR-DV-018 warning; the application offence alone → none.

### Tests first (red)

- [X] T124 [P] [US5] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaPreprocessorTest.java`: new `@Nested @DisplayName("AC10 – linked court application offences are ignored")` — (a) DV offence `FO` + unmarked application offence `RI` (I) same def/case → counts `1,1,1,1,0`, `allOffenceIds=[off-1]`; (b) unmarked application offence with `FODA` → `fodaCount 0`; (c) unmarked application offence only (`FO`) → `dvMarkerCount 0`; (d) unmarked application offence with an excluded-only DV offence (`WDRN`) and substantive application `IMP` → `substantive 0`. Confirm red for (a), (b), (d) *(Superseded 2026-12-11: `dvMarkerCount` removed; groups without a DV-marked offence produce no context — Phase 17.)*
- [X] T125 [P] [US5] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleScenarioTest.java`: AC10 nested — sentenced DV case + adjourned application → one warning for `def-1`; application with FODA does not suppress; application alone → no issue. Confirm red
- [X] T126 [P] [US5] `src/test/java/uk/gov/hmcts/cp/integration/DomesticViolenceFodaRuleIT.java`: AC10 nested (same three scenarios over MockMvc, assert `DV_WARNINGS` size / `defendantId`). Confirm red
- [X] T127 [P] [US5] `src/apiTest/java/uk/gov/hmcts/cp/http/DomesticViolenceFodaApiHttpLiveTest.java`: `ac10_*` tests — adjourned application alongside sentenced DV case → 1 warning; application alone → none

### Rewrite tests built on R5 (case-wide marker)

- [X] T128 [US5] Replace R5 tests with AC10 semantics (an offence without the DV marker is not a DV case offence): `DomesticViolenceFodaPreprocessorTest.preprocess_markerOnlyOnCoDefendantOffence_should_mark_whole_case` and `preprocess_coDefendantMarkerWithDifferentlyFormattedUrn_should_mark_defendant_case` (keep URN-normalisation coverage with both offences marked); `DomesticViolenceFodaRuleIT.validate_coDefendantMarkerWithDifferentlyFormattedUrn_should_mark_whole_case`; `DomesticViolenceFodaApiHttpLiveTest.ac7_co_defendant_marker_with_differently_formatted_urn_should_warn`; any other test on a DV case whose offences lack the marker (found by the T129 run)

### Implementation (green)

- [X] T129 [US5] `src/main/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaPreprocessor.java`: per group evaluate only offences whose own `caseMarkers` (trim, upper) contain a configured code; `dvMarkerCount` = 1 iff any; counts and `allOffenceIds` over evaluated offences (all offences when none, which cannot warn); remove `findMarkedCases`; update class javadoc (R-AC10) *(Superseded 2026-12-11: `dvMarkerCount` removed; groups without a DV-marked offence produce no context — Phase 17.)*
- [X] T130 [US5] Run `gradle test --tests "*DomesticViolenceFoda*"` — T124–T126, T128 green

### Callers (no commit)

- [X] T131 [P] [US5] `cpp-ui-hearing` `src/app/results/core/helpers/__tests__/results-validation.spec.ts`: test "application offence carries no caseMarkers even when the linked case is DV-marked" (case with `caseMarkers:[{markerTypeCode:'DV'}]` + court application on the same case → case offence `['DV']`, application offence has no `caseMarkers` property); run the spec
- [X] T132 [P] [US5] `cpp-context-hearing` `ValidationRequestMapper.mapCourtApplication` javadoc: state that the validator's DR-DV-018 (AC10) relies on application / court-order offences carrying no case markers

### Manual + docs

- [X] T133 [P] [US5] `specs/019-dv-marker-foda-warning/CRA-383.http`: AC10a (sentenced DV case + adjourned application → 1 warning) and AC10b (application alone → none); rewrite AC7d to the new semantics
- [X] T134 [P] `CHANGELOG.md` DR-DV-018 entry: application offences (no DV marker on the offence) ignored — AC10; `README.md` unchanged (counts)

### Quality gates

- [X] T135 `gradle clean build` (Checkstyle, PMD, unit + IT) and `gradle api` green
- [X] T136 Fresh audit AC1–AC10 (Jira v4 wording) × {unit, IT, API live, `.http`}; record below
- [X] T137 Build loop: `code-reviewer`, `qa`, `spec-validator` agents → PASS / COMPLIANT

**AC10 traceability**: unit (T124) · scenario (T125) · IT (T126) · API (T127) · `.http` (T133).

    T130: all 413 `*DomesticViolenceFoda*` tests green; T124–T127 seen red first (assertion failures: application
    offence counted — offenceCount 2 / fodaCount 1; AC10 warning missing in scenario, IT and API).
    T131: cpp-ui-hearing results-validation.spec.ts 69/69 green (pinning test, behaviour already correct), Prettier clean.
    T135: `gradle clean build` 2138 tests / 0 failed (Checkstyle + PMD clean); `gradle api` 225 / 0 failed.
    T136 audit (Jira v4): AC1–AC9 unchanged and still covered at unit, IT, API live and `.http` (T077/T116 matrices);
    "in that hearing" needs no change (request carries only the hearing's offences); AC10 covered at all four levels
    (preprocessor ×5, scenario ×3, IT ×3, API ×2, `.http` AC10a/AC10b); AC7d rewritten to per-offence markers.
    T137 build loop: code-reviewer PASS (1 MEDIUM, 3 LOW), qa PASS (F1, G1–G3), spec-validator DRIFT (3 LOW wording).
    Fixed: AC7d IT/API/`.http` rebuilt so they fail without URN normalisation (mutation-checked: 2 warnings instead
    of 1); `caseMarkers: []` pinned (unit, IT, API, `.http` AC10a); AC10 requests moved to a US5 section; YAML
    description/comment and `DomesticViolenceFodaContext` javadoc aligned with AC10. Not changed: G2 (scenario-level
    co-defendant marker test, optional) and the advisory caller-contract note (documented in plan Risk).
    Final: `gradle clean build` 2139 / 0 failed; `gradle api` 225 / 0 failed.

## Phase 17: `/code-review:review` follow-ups 2026-12-11 (user: "please fix")

- [X] T138 `DomesticViolenceFodaPreprocessor`: `offences: null` treated as empty (test `preprocess_nullOffences_should_return_empty_map`, red first: NPE)
- [X] T139 Groups built from DV-marked offences only — no context for a group without one, so non-DV hearings cost no counting work; unit tests now assert absence (`isEmpty()` / `containsOnlyKeys`); null `caseMarkerCodes` → no context
- [X] T140 `DR-DV-018.yaml`: drop always-true `offenceCount > 0`; drop `dvMarkerCount` from the context, `toCelContext()` and the CEL condition (context existence is the DV precondition); YAML count-shape and context tests updated *(`dvMarkerCount` part superseded by Phase 18 — restored for FR-013 / Principle I; `offenceCount > 0` removal stands.)*
- [X] T141 `DomesticViolenceFodaRuleIT` AC1: positional `$.warnings[0]` assertions → `DV_WARNINGS` filter
- [X] T142 `PreprocessorHelper.upperOrNull` / `upperSet` and case-URN normalisation use `strip()` (agrees with `isBlank()` on Unicode whitespace); tests with U+2003, red first
- [X] T143 Defendant id stripped for the group key and context (`preprocess_paddedDefendantId_should_join_same_group`, red first)
- [X] T144 One padded-short-code regression test per preprocessor using the shared helpers (13 classes); mutation-checked — all fail without the trim; `EndorsableOffence` test stubs the endorsable flag (lenient) and verifies the lookup is never reached
- [X] T145 `spec.md` SC-003 reworded: the shared short-code normalisation is a deliberate, documented cross-rule change
- [X] T146 `CHANGELOG.md` DR-DV-018 entry rewrapped (170-char line)
- Not changed (decided / follow-up): dependency pin, Flyway `V1.020` merge order, `CustodialPreprocessor` / `AgeRestrictedImprisonmentPreprocessor` / `RestrainingOrderMultiplePersonsPreprocessor` still compare short codes untrimmed (pre-existing; separate ticket)

## Phase 18: Restore `dvMarkerCount` — FR-013, Constitution Principle I (2026-12-11, third pass)

**Goal**: `DR-DV-018.yaml` states all four Jira warning-condition clauses, including clause 1 (DV marker), so a
BA can read the whole condition in YAML. Behaviour unchanged.

### Tests first (red)

- [X] T147 [P] [US1] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaContextTest.java`: constructor takes `dvMarkerCount` (1L) again; `toCelContext()` asserts exactly five variables incl. `"dvMarkerCount", 1L` (`..._exactly_five_variables`)
- [X] T148 [P] [US2] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaRuleYamlTest.java`: count shapes take `dvMarkerCount` again; restore "AC6 no DV marker" (0, 1, 1, 1, 0 → false) proving the CEL guard; assert the condition expression contains `dvMarkerCount > 0`
- [X] T149 [P] [US1] `src/test/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaPreprocessorTest.java`: `assertCounts` checks `dvMarkerCount` again (1 for every built context); marker-form tests assert `dvMarkerCount` 1

### Implementation (green)

- [X] T150 [US1] `src/main/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaContext.java`: restore `long dvMarkerCount` (after `caseUrn`) and its `toCelContext()` entry; javadoc: always 1 for built contexts, kept for FR-013
- [X] T151 [US1] `src/main/java/uk/gov/hmcts/cp/services/rules/cel/DomesticViolenceFodaPreprocessor.java`: pass `1L`; javadoc lists `dvMarkerCount`
- [X] T152 [US1] `src/main/resources/rules/DR-DV-018.yaml`: condition starts `dvMarkerCount > 0`; replace the comment-only DV note with one explaining the value is always 1 for built contexts (clause 1 kept for readability)

### Gates

- [X] T153 `gradle clean build` and `gradle api` green; JaCoCo 100% on `DomesticViolenceFodaPreprocessor` / `DomesticViolenceFodaContext`
- [X] T154 Build loop: `code-reviewer`, `spec-validator` (all four Jira clauses in YAML) → PASS / COMPLIANT

## Phase 19: `/code-review` follow-ups 2026-12-11 (user: "fix 5, 6, and 9")

- [X] T155 `DomesticViolenceFodaPreprocessor`: the context / warning carries the defendant id exactly as the caller sent it (grouping and name lookup still tolerate padding); tests `preprocess_paddedDefendantIdOnFirstOffence_should_emit_caller_id_and_name`, `preprocess_defendantIdPaddedInOffencesAndDefendants_should_resolve_name` (red first)
- [X] T156 Group key parts escape the `|` separator, so "A|B"+"C" and "A"+"B|C" stay separate pairs (`preprocess_separatorInIds_should_not_merge_different_pairs`, red first)
- [X] T157 Single pass over each offence's result lines (final / substantive / FODA together); behaviour unchanged, all DR-DV-018 tests green
- [X] T158 `gradle clean build` 2196 / 0 failed, `gradle api` 227 / 0 failed; JaCoCo 100% (preprocessor 60/60 lines, 38/38 branches)
- Not changed (decided): Flyway `V1.020`, dependency pin, shared short-code stripping (SC-003), AC10 inference, `I`+`F` behaviour, `dvMarkerCount` (FR-013)

## Dependencies & Execution Order

- **Phase 18** → T147–T149 parallel (red) → T150 → T151 → T152 → T153 → T154.
  T154 result: spec-validator COMPLIANT (all four Jira clauses in YAML; YAML description now says "in the hearing"); code-reviewer PASS — fixed: padded id on the first offence pins the output id and name (mutation-checked), name lookup falls back to the raw id, FR-013 test asserts the full four-clause expression, "trimmed" → "stripped" in javadoc/CHANGELOG. Final: build 2195 / 0 failed, api 227 / 0 failed, JaCoCo 100% on preprocessor and context.

- **Phase 16** → T124–T127 parallel (red) → T128 → T129 → T130 → T131–T134 parallel → T135 → T136 → T137.

- **Phase 14** → T107–T112 parallel (T108 after T107, same file) → T113 → T114 → T115 → T116.

- **Phase 13** → T099–T103 parallel → T104 → T105 → T106.

- **Phase 12** → T091–T094 parallel → T095 → T096 → T097 → T098.

- **Phase 1 (Setup)** → blocks everything (DTO field).
- **Phase 2 (Foundational)** → blocks all stories. T005 → T006/T008; T006 → T007; T008 → T009/T011; T009+T010 → T011/T012.
- **Phase 3 (US1)** → T013–T015 (red) → T016 → T017/T018. MVP.
- **Phase 4 (US2)**, **Phase 5 (US3)**, **Phase 6 (US4)** → each depends on T016 only; independent of each other (but all edit the same two test files, so run sequentially or merge carefully).
- **Phase 7 (API/.http)** → after Phases 3–6.
- **Phase 8** → last; T048 needs the upstream release.
- **Phase 10** → after Phase 9; T067–T071 parallel → T072 (red) → T073 (green) → T074–T076 parallel → T077–T081.
- **Phase 9** → after Phase 8 (T045–T047); T051–T058 parallel across the three files; T059 after them; T065 after all tests; T066 last.

## Parallel Opportunities

```text
Phase 2:  T006 (context test)  ‖  T009 (YAML)  ‖  T010 (SQL)
Phase 3:  T013 (preprocessor test)  ‖  T014 (YAML/CEL test)  ‖  T015 (IT)
Phase 4:  T020/T021 (unit)  ‖  T022 (IT)
Phase 5:  T026 (unit)  ‖  T027 (IT)
Phase 8:  T042 (README)  ‖  T043 (CHANGELOG)  ‖  T044 (CLAUDE.md/design rules)
```

## Implementation Strategy

1. **MVP**: Phases 1–3 → AC1, AC2, AC8 working end-to-end; validate with the AC1 request from `quickstart.md`.
2. **Increment**: Phase 4 (suppression, AC3–AC6) → Phase 5 (AC7) → Phase 6 (AC9).
3. **Harden**: Phase 7 live API + `.http`, Phase 8 docs, coverage, agent loop.
4. **Release gate**: upstream DTO released and version bumped (T048); BA confirmations (T049).
