# Research: Electronic Monitoring Status Validation (CRA-38)

**Branch**: `dev/CRA-38-electronic-monitoring-status`  
**Date**: 2026-11-18

## Finding 1 — EM flag field on `OffenceDto`

**Decision**: `OffenceDto.hasActiveElectronicMonitoring` (Boolean, nullable)  
**Rationale**: Confirmed in `api-cp-crime-hearing-results-validator/build/generated/.../OffenceDto.java` and in `openapi-spec.yml` ("Active electronic monitoring indicator"). Treat null as false (no EM monitoring active).  
**Alternatives considered**: `emFlag`, `emStatus` — do not exist.

## Finding 2 — Continuing result detection

**Decision**: A continuing result exists when a result line on the offence has a `Prompt` whose `promptRef` is one of ELMONDET, EMREQ, EMREQV, EMSO (case-insensitive) AND `promptValue.equalsIgnoreCase("Yes")`. The callers are responsible for sending that prompt.  
**How the data actually arrives (confirmed 2026-12-08 against captured requests)**: ELMONDET / EMREQ / EMREQV / EMSO are not prompts in the hearing data. Each is its own result line (e.g. `shortCode: "elmondet"`, category A) with no prompts, and is a "conditional mandatory" Yes/No result: cpp-ui-hearing records "Yes" only by adding the Yes child result line (the child definition with `childOfTrueResponse !== false`, e.g. `nordr` under ELMONDET) and "No" by adding none (`DraftResultBuilderService.toggleConditionalMandatoryChild`). The validator request is a flat list of result lines without parent/child links, so the validator cannot derive the answer itself. Both callers therefore add it as a prompt keyed by the parent's short code on that parent line, e.g. `{"promptRef":"ELMONDET","promptValue":"Yes"}`:
- **cpp-ui-hearing** (`results-validation.ts`, `buildConditionalMandatoryAnswer`): for every conditional-mandatory line, "Yes" when a non-deleted child line matches the definition's Yes child.
- **cpp-context-hearing** (`ValidationRequestMapper`, share time): for ELMONDET / EMREQ / EMREQV / EMSO lines, "Yes" when the line has a non-deleted child result line. Assumes none of these definitions adds a child result for "No" (true for ELMONDET; to be confirmed by the BA for the other three).

**Rationale**: Keeps the validator contract simple and rule-agnostic (prompt + value), and puts the parent/child knowledge where it lives (the callers).  
**Code reference**: `ElectronicMonitoringPreprocessor.hasContinuingEmResult`.  
**Superseded detail / full caller contract**: see [contracts/caller-contract.md](contracts/caller-contract.md) (revision 2026-12-08).

## Finding 3 — Ending result (EMONE)

**Decision**: EMONE is a top-level `ResultLineDto.shortCode`. Use `anyShortCodeIn(lines, Set.of("EMONE"))`.  
**Code reference**: `CelValidationRuleScenarioTest.java:372` — `resultLine("rl3", "EMONE", "d1", "off3")`.

## Finding 4 — Exempt main result (NHMC, NHCC, A, ADJNN, ADJAPP)

**Decision**: An offence has an exempt main result if: (a) no category-F result line exists, AND (b) every category-I result line has a shortCode in the exempt set, AND (c) at least one category-I result with an exempt shortCode exists.  
**Rationale**: `ResultLineDto.CategoryEnum`: F=Final, I=Intermediary, A=Ancillary. These adjournment codes are category I. AC3 fires when RC (category I, NOT in exempt set) is present alongside NHMC — the RC disqualifies the "exempt" status.

## Finding 5 — Ancillary-only

**Decision**: Ancillary-only = no category-F or category-I result lines on the offence (all are category A, or no results).

## Finding 6 — Defendant-name suffix

**Decision**: Use `${defendantNames}` placeholder in `errorMessageTemplate`. `MessageTemplateResolver.resolveDefendantNames()` handles single/double/triple+ formatting.  
**Code reference**: `MessageTemplateResolver.java` — `resolveDefendantNames(template, names, hearingDefendantCount)`.  
**Format confirmed (2026-11-19)**: The existing `formatDefendantNames` implementation ("A, B and C" for 3+ names — comma between all but the last, " and " before the last) was correct all along — this is the deliberately shipped format used by all 13 pre-existing rules. An earlier draft of the spec misread AC4 as requiring pure comma separation ("A, B, C"), which was reverted after the Jira ticket was updated to confirm the Oxford-style format: e.g. "This affects John Smith, Jane Jones and Sam Patel". No change to the method was ultimately required; all test assertions were updated to match the confirmed "and"-before-last-name format.

## Finding 7 — Next DB migration file

**Decision**: `V1.019__insert_dr_emon_017.sql`.  
**Rationale**: Confirmed with user; V1.015–V1.018 are on other feature branches.

## Finding 8 — `PreprocessorHelper` utilities available

Reusable methods:
- `groupResultsByOffence(request)` → `Map<String, List<ResultLineDto>>`
- `buildDefendantNames(request)` → `Map<String, String>` (defendantId → displayName)
- `anyShortCodeIn(lines, codeSet)` → boolean
- `hasPromptRef(line, promptRef)` → boolean

## Finding 9 — Preprocessor context pattern

Closest model: `ConditionalBailContext` (per-defendant, with count + offence-id list). The new `ElectronicMonitoringContext` follows the same pattern with `unresolvedEmCount` and `unresolvedOffenceIds`.

## Finding 10 — PreprocessingDefinition YAML fields

The `PreprocessingDefinition` record does NOT yet have `continuingEmPromptRefs`, `endingEmShortCodes`, or `exemptMainResultShortCodes` fields. These will need to be added to `PreprocessingDefinition.java`. Alternatively, these can be hardcoded in the preprocessor and driven by YAML lists mapped to new fields — the YAML approach (Principle I) is preferred so a BA can update them without Java code changes. New optional list fields will be added to `PreprocessingDefinition`.

## Open Questions Resolved

All questions resolved. No NEEDS CLARIFICATION items remain.

---

## Revision 2026-12-08 — research for the confirmed caller contract

(R1 — how the answer actually arrives — is folded into Finding 2 above.)

## Finding R2 (2026-12-08) — Does the shipped preprocessor already satisfy the contract?

**Decision**: Yes; no production change.  
**Evidence** (`ElectronicMonitoringPreprocessor`):
- `hasContinuingEmResult` scans **all** lines of the offence; upper-cases `promptRef` and the configured refs; requires `"Yes".equalsIgnoreCase(promptValue)` → FR-011.
- `elmondet` lines are category A; with an `RC` (I) or final (F) line the offence is neither exempt nor ancillary-only → FR-011.
- Lines are grouped per offence (`groupResultsByOffence`) → an answer on another offence never resolves this one.  
**Gap check**: Not covered by existing tests — `elmondet` line present with no prompt; "No" + `EMONE`; answer on a different offence; lower-case reference / upper-case value; non-Yes values ("true"); mixed No/Yes on one offence; the real captured shapes end to end. These become the new tests.

## Finding R3 (2026-12-08) — Where do the callers get the EM flag?

**Decision (documented, out of scope here)**: Both callers derive `hasActiveElectronicMonitoring` from
results context `results.get-defendants-tracking-status`: `emStatus == true` and
`emLastModifiedTime` (UK date) **before** the hearing day — same rule as the Enter Results EM panel
(`getElectronicMonitoringOffences`). cpp-context-hearing fails open (flag false) if the query fails.

## Finding R4 (2026-12-08) — Fixture data

**Decision**: Use the structure of the captured payloads but anonymise identifiers, names, dates of
birth and the defendant's mobile number (Principle V — no PII in the repo). Keep short codes,
categories and line set exactly as captured; add `hasActiveElectronicMonitoring: true` and the
caller-supplied `ELMONDET` prompt as the contract requires.

## Finding R5 (2026-12-08) — Test placement

**Decision**: Unit-level edge cases in `ElectronicMonitoringPreprocessorTest`; captured end-to-end
payloads in `ElectronicMonitoringStatusIT` (rule-specific input → output, per `design_rules.md`).
No override/severity IT (framework-level, already covered).  
**Alternatives considered**: live API test — not needed; the IT exercises the full HTTP → rule path.
