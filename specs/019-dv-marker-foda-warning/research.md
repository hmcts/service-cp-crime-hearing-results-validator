# Research: DR-DV-018 (CRA-383)

## R1 — How case markers reach the rule

- **Decision**: add optional `caseMarkers: string[]` (marker type codes from `referencedata.case-markers.v2`) to upstream `OffenceDto`, next to `caseUrn`. Every offence on a case repeats the case's list.
- **Rationale**: request v26.33 has no marker data anywhere (verified via `javap` on the jar and the upstream `openapi-spec.yml`). Offence already carries `caseUrn`, so this is the smallest additive, backward-compatible change. Chosen by the user on 2026-11-24.
- **Alternatives**: request-level `cases[{caseUrn, caseMarkers}]` — normalised but a larger contract and caller change.

## R2 — DV marker code and matching

- **Decision**: YAML list `caseMarkerCodes: [DV]`, matched case-insensitively and trimmed; display label never used.
- **Rationale**: Jira says to key off `markerTypeCode`. Held as a configurable list so any future change is config-only.
- **Follow-up**: closed 2026-12-02 — `DV` confirmed as the Domestic Violence `markerTypeCode`.

## R3 — Unit of evaluation

- **Decision**: group by `(OffenceDto.defendantId, OffenceDto.caseUrn)`. Do **not** fold by `masterDefendantId`.
- **Rationale**: AC7 requires a defendant with offences on two cases to be evaluated separately. Other rules (e.g. DR-URG-008) use `buildDefendantDedupeKeys` to fold linked-case defendants; doing that here would merge the cases and violate AC7.
- **Alternatives**: master-id grouping with caseUrn sub-key — equivalent result but needs a discriminator in the response, so rejected.

## R4 — Placement in the response

- **Decision**: `validationLevel: DEFENDANT`, `affectedDefendantSet: defendantId` → `affectedDefendants: [{defendantId, message}]`.
- **Rationale**: `AffectedDefendant` only has `defendantId` + `message`. In CPP a defendant id is per prosecution case (linked across cases by `masterDefendantId`), so the id identifies the defendant–case pair, and the UI renders DEFENDANT-level warnings above that defendant's first offence (matches Jira placement). `DefaultValidationService` appends every warning without merging, so per-combination issues and AC9 coexistence hold.
- **Risk**: a caller reusing one defendantId across cases would get two indistinguishable warnings — not expected in CPP; documented.

## R5 — When is a case DV-marked? *(Superseded 2026-12-11 by R-AC10)*

- **Decision**: a case is DV-marked if any offence (any defendant) with that `caseUrn` lists a configured code.
- **Rationale**: markers are case-level; tolerant of partial population by the caller.

## R6 — Final / substantive / FODA semantics

- **Final offence**: ≥1 result line with `category == F` (other I/A lines on the same offence don't change this).
- **No result**: an offence in `offences[]` with no lines counts as not final → suppresses (AC3).
- **Substantive final offence**: ≥1 `F` line whose short code is not in `excludedFinalShortCodes` (25 codes per Jira v2 — `DNULL` added 2026-12-01; reuses the existing field name used by DR-DISQ-002/DR-CONV-006).
- **FODA**: any line with short code in `suppressingShortCodes` (`[FODA]`), any category (FODA is ancillary), case-insensitive.
- Result lines are attributed to offences via `offenceId` **only**; `ResultLineDto.defendantId` is ignored (the offence's own `defendantId` defines ownership). Lines whose offence isn't in `offences[]` are ignored.

## R7 — Offences without a case

- **Decision**: offences with null/blank `caseUrn` are skipped.
- **Rationale**: they cannot be tied to a case marker; avoids false positives.

## R8 — Where the logic lives

- **Decision**: the preprocessor emits a context for **every** group with five counts; the full condition is the CEL expression in YAML.
- **Rationale**: Principle I — BAs can read the full condition. Expression is pure count comparison (design-rules compliant). Same style as DR-URG-008.

## R9 — Welsh wording

- **Decision**: out of scope for this service; returns English only, like every existing rule. The UI owns translation.

## R10 — Avoiding incidental rule hits in tests

- Use `FO` (fine, category F) as the substantive result and `isConvicted: true`; DR-CONV-006 fires on final non-excluded unconvicted offences, and DR-SENT-001 on custodial results.
- AC9 uses `isConvicted: false` to co-trigger the offence-level DR-CONV-006 warning.

## R11 — Upstream delivery

- **Decision**: upstream branch `dev/CRA-383` off upstream `main`; local dev via `mavenLocal()` (first repository in `gradle/github/repositories.gradle`) with `-DAPI_SPEC_VERSION=26.35-cra-383`. Switch to the released version before merge.

## R12 — Test strategy for delivery requirements (2026-11-25 refresh)

- **Decision**: Add a rule-level unit suite (`DomesticViolenceFodaRuleScenarioTest`) that runs the real
  `CelValidationRule` for DR-DV-018 per AC, and literal `@ValueSource` parameterised tests for every precondition code.
- **Rationale**: Preprocessor tests prove counts and YAML tests prove CEL shapes, but neither proves the composed
  YAML + preprocessor + message/affected-defendant output per AC; AC9 had no unit coverage at all. Literal
  `@ValueSource` values make the Jira list the test oracle, independent of the YAML/config the code reads.
- **Alternatives considered**: `@MethodSource` over the same constant (rejected: shares the list with the config
  test, so a typo propagates); a `DefaultValidationService` unit test for AC9 (rejected: needs feature-toggle and
  override mocks; two `CelValidationRule` instances on one request prove coexistence with less scaffolding, and
  the IT/API levels already cover the full service).

## R-2026-12-03 — PR #345 review: suppression scope and category edge cases

- **Decision**: FODA suppression is counted per `(defendantId, caseUrn)` group — a co-defendant's FODA, or the
  same defendant id's FODA on a different case, never suppresses. A line with `category == null` is not final.
  An offence with any `F` line is final even if it also has `I` lines.
- **Rationale**: Jira scopes FODA to "any offence for **that defendant** on **that case**"; AC7 evaluates each
  case separately; `category` is optional in the API schema and an uncategorised line cannot be shown to be final;
  AC3's "interim result" reads most naturally as "no final result yet".
- **Alternatives considered**: case-wide FODA (rejected — contradicts Jira wording); treating `I`+`F` as
  not-final (rejected — a sentenced offence with an earlier interim line would never warn).

## R-2026-12-03b — AC3 "whatever results are on the other offences"

- **Decision**: test AC3 with the not-final offence alongside other offences resulted substantively (`FO`, `IMP`),
  with an excluded result (`WDRN`), and with `FODA` — all must give no warning.
- **Rationale**: the AC's "whatever" clause means the not-final offence alone decides the outcome; a single `FO`
  fixture cannot show that.
- **Alternatives considered**: all 25 excluded codes on the other offence (rejected — the excluded list is already
  exhaustively parameterised in AC2/AC4; a representative set per result class is sufficient).

## R-AC10 — Linked court application offences (2026-12-11, supersedes R5)

- **Decision**: an offence counts for DR-DV-018 only if its **own** `caseMarkers` contain a configured DV code.
  Offences without it in a `(defendantId, caseUrn)` group are skipped; the group is DV-marked iff it has at
  least one such offence. R5's case-wide marker lookup is dropped.
- **Rationale**: Jira v4 AC10 — application offences are not case offences. Both callers send application /
  court-order offences with the linked case's URN and defendant id (so they would join the case group) but
  never with case markers, and put the case's markers on every case offence. The marker therefore identifies
  a case offence of a DV case, with no contract change and no change to the (already merged) UI code.
- **Alternatives considered**: (a) explicit `OffenceDto.isApplicationOffence` / `applicationId` — robust but
  needs an API release plus UI and hearing-backend changes; kept as a follow-up option. (b) treat offences
  whose `caseUrn` matches no other marked offence as application offences — fails when the application
  shares the case URN, which is the AC10 scenario.

## R-FR013 — Keep every Jira clause in the YAML condition (2026-12-11)

- **Decision**: `DR-DV-018.yaml` states all four warning-condition clauses, including clause 1 via
  `dvMarkerCount > 0`, even though the preprocessor only builds contexts for DV-marked groups (so the value
  is always 1 in practice).
- **Rationale**: Constitution Principle I — condition expressions live in YAML so business reviewers can
  read the whole rule without Java. Readability and a defensive guard outweigh one redundant comparison.
- **Alternatives considered**: drop the field and rely on the preprocessor plus a YAML comment (rejected:
  clause 1 becomes invisible to the YAML-level contract); build contexts for all groups again so the count
  can be 0 (rejected: re-adds per-request work for every non-DV hearing for no behavioural gain).
