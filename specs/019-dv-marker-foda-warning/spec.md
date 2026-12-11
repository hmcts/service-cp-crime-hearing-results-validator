# Feature Specification: Domestic Violence Case Marker Without FODA – Warning

**Feature Branch**: `dev/CRA-383`
**Jira Ticket**: CRA-383 ("25 - Results validation - Warn if case with DV marker has no FODA result when offences sentenced")
**Rule**: `DR-DV-018` (short code `DV`), priority `19000`, severity `WARNING`
**Created**: 2026-11-24
**Status**: Draft
**Priority**: 3-Medium
**Parent**: CRA-2 Results Validation
**Input**: Jira CRA-383 v4 (PDF export in `private/CRA-383/`, "Functional Delivery - 25 - ... Jira - v4.pdf", supersedes v2; adds AC10 and "in that hearing" wording after BA answers of 2026-12-08)

## Overview

When a case in the hearing carries the **Domestic Violence (DV)** case marker and every offence the defendant faces on that case **in that hearing** has been finally resulted, the court user is prompted to check whether a **Finding of Domestic Abuse (FODA)** should also be entered before sharing. The prompt is advisory only — it never blocks sharing — and is shown at defendant level, above the first offence for the relevant defendant on the relevant case.

### Warning condition

For a given **defendant** and a given **case** in the hearing, the warning is raised when ALL of the following are true:

1. The case has the Domestic Violence case marker (matched by marker type code, not display label).
2. Every offence for the defendant on that case **in that hearing** has a final result (result category `F`) entered at this hearing. Offences concluded at an earlier hearing are not in the hearing and are not considered.
3. At least one of those offences has a final result that is **not** an excluded result.
4. FODA has not been entered on any of those offences.

Offences of a **court application** linked to the case (e.g. a commission-of-further-offence breach) are not offences on the case: they are ignored by every part of the condition (AC10).

### Excluded results (category F, non-substantive outcomes)

`WDRN`, `WDRNOFF`, `DISM`, `DINE`, `DINI`, `DISCH`, `DISC`, `CTROF`, `IREMFILE`, `ERR`, `ERRF`, `DHD`, `ONI`, `DCS`, `DCCFSA`, `DCCFSTA`, `CQUASH`, `IQUASH`, `RESTRAO`, `STAYP`, `RBBH`, `SOCOR`, `PDW`, `RBBO`, `DNULL`

The complete list (25 codes) per Jira v2, which added `DNULL` (Dismissed - proceedings deemed a nullity) in the row that was empty in v1. The list is YAML-configurable so any further additions are a config-only change.

### Suppressing result

`FODA` – Finding of Domestic Abuse (ancillary). Present on any offence for the defendant on the case → no warning.

### Warning wording (English)

> This case has a Domestic Violence case marker. Before sharing, check whether 'Finding of Domestic Abuse (FODA)' should be added to the results.

## User Scenarios & Testing *(mandatory)*

### User Story 1 – Warn when a DV case is finally resulted without FODA (Priority: P1)

A court user results every offence for a defendant on a DV-marked case with final results, at least one of which is a substantive outcome (e.g. a sentence), and does not enter FODA. On "Save and continue" they see a defendant-level warning on Manage Hearings prompting them to consider FODA. They can still share.

**Why this priority**: This is the core purpose of the ticket — preventing DV cases from being shared without the court considering a Finding of Domestic Abuse.

**Independent Test**: Submit a hearing with one DV-marked case, one defendant, one offence resulted `IMP` (category F), no FODA → exactly one DR-DV-018 warning for that defendant, anchored to the defendant's first offence on that case.

**Acceptance Scenarios**:

1. **AC1** – **Given** a case in the hearing has the DV marker, **And** every offence for the defendant on that case has a final result, **And** at least one of those final results is not excluded, **And** FODA is not entered on any of those offences, **When** the user selects "Save and continue", **Then** exactly one DEFENDANT-level warning is returned for that defendant–case combination, identifying the defendant by its per-case defendant id. *(UI: displayed left-aligned above the first offence for that defendant on that case, not at the top of the screen — rendered by the Manage Hearings UI, not verifiable in this service.)*
2. **AC2** – **Given** a DV-marked case where the defendant has more than one offence, all finally resulted, some with excluded results and at least one with a non-excluded final result, and no FODA, **When** validated, **Then** the warning is returned as in AC1.
3. **AC8** – **Given** the warning is returned, **Then** it has WARNING severity and does not block sharing; **And** when the results are amended (e.g. FODA added) and re-validated, the warning is no longer returned.

---

### User Story 2 – Suppress the warning where it does not apply (Priority: P1)

The warning must not be noise: it is withheld when the defendant is not yet finally dealt with on the case, when every disposal is non-substantive, when FODA is already present, or when the case is not DV-marked.

**Why this priority**: False positives erode trust in warnings; each suppression path is an explicit acceptance criterion.

**Independent Test**: Each scenario below is a single request that returns no DR-DV-018 issue.

**Acceptance Scenarios**:

1. **AC3** – **Given** a DV-marked case, **And** one or more offences for the defendant on that case and in that hearing has an interim result (category `I`) or no result, **When** validated, **Then** no warning is returned for that defendant on that case, whatever results are on the other offences.
2. **AC4** – **Given** a DV-marked case where every offence for the defendant has a final result, **And** every one of those results is an excluded result, **When** validated, **Then** no warning is returned.
3. **AC5** – **Given** the warning condition would otherwise be met, **And** FODA has been entered on at least one offence for that defendant on that case, **When** validated, **Then** no warning is returned.
4. **AC6** – **Given** no case in the hearing has the DV marker, **When** validated, **Then** no warning is returned whatever results are entered; **And** other case markers on the case do not trigger the warning.

---

### User Story 3 – Evaluate per defendant and per case (Priority: P2)

Hearings can contain several defendants and several cases. Each defendant–case combination is evaluated independently.

**Why this priority**: Required for correctness in multi-defendant / multi-case hearings, but builds on the single-combination behaviour of Stories 1–2.

**Independent Test**: Submit a hearing with two defendants across two DV-marked cases where only some combinations meet the condition; confirm one warning per qualifying combination and none for the rest.

**Acceptance Scenarios**:

1. **AC7** – **Given** the hearing has more than one defendant and/or more than one case, **And** the condition is met for some defendant–case combinations and not others, **When** validated, **Then** exactly one warning is returned per qualifying combination, each identifying that combination's per-case defendant id, and none for non-qualifying combinations. *(UI: each shown above that combination's first offence.)*
2. **AC7** – **Given** a defendant has offences on two cases in the hearing, **When** validated, **Then** each case is evaluated separately — the warning can be returned for one case and not the other.

---

### User Story 5 – Ignore linked court application offences (Priority: P2)

A court application linked to a DV case (e.g. a breach or resentencing application) can be listed in the same hearing as the case. The application's offences are not offences on the case, so their results must neither hold back nor trigger the warning.

**Why this priority**: Without it, an adjourned application listed with a sentenced DV case suppresses a warning the BA wants shown (Jira v4, AC10), and an application heard on its own could warn about a case that is not in the hearing.

**Independent Test**: Submit a DV case whose offence is sentenced without FODA plus an application offence for the same defendant/case that is adjourned → exactly one DR-DV-018 warning; submit the application offence alone → no warning.

**Acceptance Scenarios**:

1. **AC10** – **Given** a case in the hearing has the DV marker, **And** a court application linked to that case is listed in the same hearing, **When** validated, **Then** the application's offences are not treated as offences on the case and are ignored when deciding whether to show the warning; **And** the warning is returned where the condition is met by the case offences alone, whatever results are entered on the application's offences (e.g. case offences sentenced without FODA, application adjourned).
2. **AC10** – **Given** only a court application relating to a DV case is listed (the original case is not in the hearing), **When** validated, **Then** no warning is returned — only case offences, never application offences, trigger the warning.

---

### User Story 4 – Coexist with other warnings (Priority: P3)

**Acceptance Scenarios**:

1. **AC9** – **Given** the DR-DV-018 condition is met, **And** other rules also raise defendant-level or offence-level warnings for the same hearing, **When** validated, **Then** the DR-DV-018 warning is returned alongside every other triggered issue, each as a separate issue, none suppressed or replaced.

---

### Edge Cases

- Defendant has a final non-excluded result AND an interim result on the same offence → BA (2026-12-08): "not a valid scenario" — never produced by the caller. Behaviour retained defensively: the offence counts as finally resulted (has a category F result) and the warning is still raised.
- A result line with no category is not a final result; an offence whose only line has no category is not finally resulted → no warning.
- An offence carries both an excluded and a non-excluded final result → counts as having a non-excluded final result.
- FODA entered on an offence with no other result → FODA suppresses; the offence is otherwise treated per its other results.
- FODA suppression is scoped to the defendant on the case: FODA on a **co-defendant's** offence on the same DV case does not suppress the warning for a defendant without FODA.
- FODA suppression is scoped to the case: the same per-case defendant id with offences on two DV cases and FODA on only one case still warns for the other case.
- The same per-case defendant id with offences on two DV cases where **both** qualify → one warning per case (two warnings naming the same id); warnings are not de-duplicated. Not expected in CPP (per-case defendant ids), but pinned.
- A non-DV marker alongside the DV marker on a case (e.g. `VW`, `DV`) does not prevent the match.
- An offence whose only line is a non-FODA ancillary (category `A`) result is not finally resulted → no warning.
- Result-line short codes are compared trimmed and case-insensitively (`" foda "` suppresses, `"WDRN "` is excluded).
- A final (category `F`) line with a blank short code makes the offence finally resulted but is never a substantive outcome (an otherwise all-excluded case does not warn).
- DV marker matching is case-insensitive on the marker type code and ignores display labels.
- Case identifiers are compared trimmed and case-insensitively, so `32DN1111111`, `32dn1111111` and ` 32DN1111111 ` are one case (offences carrying the DV marker group into one defendant–case combination regardless of URN formatting).
- Offences in the request with no case identifier (or no defendant) cannot be attributed to a case and are not evaluated by this rule.
- An offence finally resulted at an earlier hearing is not in the hearing's request, so it is not considered; the defendant's offences in this hearing alone decide the warning (BA, 2026-12-08).
- A court application offence linked to a DV case is ignored entirely — it does not count as an offence on the case, its results (final, interim, excluded or FODA) neither trigger nor suppress the warning, and an application listed without its case never warns (AC10).
- An offence that itself carries the DV marker is always treated as a case offence; callers never put case markers on application offences (caller contract, see Dependencies).
- Empty request / no offences / no result lines → no warning, no error.
- Only one warning per defendant–case combination, regardless of how many offences qualify.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The system MUST evaluate the warning condition independently for every defendant–case combination in the hearing.
- **FR-002**: The system MUST evaluate an offence for this rule only when its **own** optional `caseMarkers` list (marker type codes of its case) contains the Domestic Violence marker type code; a defendant–case combination is DV-marked when at least one of its offences does. Offences of that combination without the code are not case offences of a DV case (court application offences, AC10) and are ignored. The DV marker type code(s) are configurable in the rule definition (default `DV`) and matched case-insensitively; the display label is never used.
- **FR-003**: The system MUST treat an offence as finally resulted when it has at least one result of category `F` in the request.
- **FR-004**: The system MUST NOT raise the warning when any offence for the defendant on the case in the hearing has no final result.
- **FR-005**: The system MUST NOT raise the warning when every final result across the defendant's offences on the case is in the excluded-results list.
- **FR-006**: The system MUST NOT raise the warning when a `FODA` result exists on any offence for the defendant on the case.
- **FR-007**: The system MUST raise at most one warning per qualifying defendant–case combination, with WARNING severity and validation level DEFENDANT, identifying the per-case defendant id (`OffenceDto.defendantId`) of that combination. The issue carries no offence identifier; placement above the first offence is a UI responsibility.
- **FR-008**: The warning text MUST be exactly the wording given above.
- **FR-009**: The excluded-results list and the FODA short code MUST be configurable in the rule definition without code changes.
- **FR-010**: The rule MUST be registered as a runtime-overridable rule (enable/disable, severity ceiling) like every other rule.
- **FR-011**: The rule MUST NOT affect or suppress issues raised by any other rule.
- **FR-012**: The system MUST exclude offences belonging to a court application from every part of the warning condition (offence count, final / substantive results, FODA suppression); only case offences are evaluated (AC10).
- **FR-013**: The rule definition's warning condition MUST state all four clauses of the Jira warning condition — (1) the case has the Domestic Violence case marker, (2) every offence for the defendant on that case in the hearing has a final result, (3) at least one of those final results is not excluded, (4) FODA has not been entered on any of those offences — so a business reviewer can read the whole condition in the rule definition without reading code (Constitution Principle I), even where the evaluation pipeline already guarantees a clause.

### Delivery & Test Coverage Requirements

- **DR-001**: Every acceptance criterion AC1–AC10 MUST be verified at four levels: unit, integration (in-process service), live API (deployed stack), and a manual request in the feature's `.http` file. An AC→test traceability matrix MUST be kept in `tasks.md`.
- **DR-002**: Every precondition code list MUST be verified one code per test case with a parameterised unit test whose values are listed literally (not derived from the rule configuration): each of the 25 excluded result codes (plus lower-case form), the DV marker code(s) (plus padded / lower-case forms), and the FODA suppressing code (plus lower-case form, any result category).
- **DR-003**: A unit test MUST assert the rule configuration's excluded-result list equals exactly the 25 Jira v2 codes, so a drift between Jira, configuration and tests is caught.
- **DR-004**: `README.md` MUST list `DR-DV-018` in the rules table and state the current number of rules and registered preprocessors; `CLAUDE.md` / design rules MUST state the same counts.
- **DR-005**: `CHANGELOG.md` MUST carry an Unreleased/Added entry for DR-DV-018 (CRA-383), including the upstream contract dependency.
- **DR-006**: New and changed production code for this rule MUST reach ~100% line and branch coverage.

### Key Entities

- **Case**: A prosecution case in the hearing, identified per offence; carries zero or more case markers.
- **Case marker**: Case-level reference-data marker identified by a marker type code (e.g. Domestic Violence).
- **Defendant–case combination**: The unit of evaluation — all offences for one defendant on one case.
- **Court application offence**: An offence of a court application (e.g. breach, resentencing) linked to a case; not an offence on the case for this rule.
- **Result line**: A result entered on an offence with a short code and category (`A` ancillary, `I` interim, `F` final).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of the ten acceptance criteria are covered by automated tests at unit, integration and live API level, and by at least one manual request in the feature's `.http` file.
- **SC-002**: For every qualifying defendant–case combination exactly one warning is returned; for every non-qualifying combination zero are returned.
- **SC-003**: Adding the rule does not change the issues returned by any existing rule for the same input, with one deliberate, documented exception: the shared short-code normalisation (`PreprocessorHelper`) now strips and upper-cases result-line short codes for every rule, so a padded code such as `"WDRN "` matches like `"WDRN"` (CHANGELOG "Changed"; pinned by one padded-code regression test per affected preprocessor).
- **SC-004**: Court users can still share results 100% of the time when only this warning is present.

## Clarifications

### Session 2026-11-24

- Q: How does the DV case marker reach the rule? → A: New optional `caseMarkers: [string]` (marker type codes) on `OffenceDto`, alongside `caseUrn` (upstream contract change).
- Q: What is the DV `markerTypeCode`? → A: `DV` (confirmed 2026-12-02), held as a configurable YAML list and matched case-insensitively.
- Q: Is the 24-code excluded-results list complete? → A: Yes; trailing empty table row treated as a page-break artifact; list is YAML-configurable. *(Superseded 2026-12-01: Jira v2 fills that row with `DNULL`.)*

### Session 2026-11-25 (re-verification against Jira PDF)

- AC1–AC9, the four-part warning condition, the 24 excluded codes, FODA suppression and the exact wording re-checked against the Jira export — no drift.
- Added Delivery & Test Coverage Requirements DR-001..DR-006 (four-level AC coverage, literal `@ValueSource` per precondition code, README/CHANGELOG, ~100% coverage).

### Session 2026-12-01 (re-verification against Jira v2 PDF)

- Jira v2 text diffed against v1: the only functional change is a 25th excluded result, `DNULL` (Dismissed - proceedings deemed a nullity). This resolves the open BA question (T049) — `DNULL` is now excluded for DR-DV-018, consistent with DR-CONV-006 / DR-DISQ-002 (which list it as lower-case `dnull`). DR-END-012 lacked it and was aligned on 2026-12-02.
- AC1–AC9, the four-part warning condition, FODA suppression, the warning wording and the case-marker notes are unchanged.
- Upstream contract released as `27.02.CRA-383` (adds optional `OffenceDto.caseMarkers`).

### Session 2026-12-02 (code-review follow-ups, user decision)

- Case URN grouping and DV-marker lookup normalised (trim + upper-case) — see Edge Cases.
- DR-END-012 excluded list aligned: `DNULL` added (DR-CONV-006 / DR-DISQ-002 already exclude it).

### Session 2026-12-03 (PR #345 review + re-verification against Jira v2 PDF)

- AC1–AC9, the four-part warning condition, the 25 excluded codes, FODA suppression, the wording and the case-marker notes re-checked against Jira v2 — no drift.
- Q: Does FODA on a co-defendant's offence on the same case suppress? → A: No — Jira scopes suppression to "any offence for **that defendant** on that case" (Edge Cases).
- Q: Same per-case defendant id on two DV cases, FODA on one? → A: Evaluated per case; the other case still warns (AC7).
- Q: Result line with no category? → A: Not final (Edge Cases).
- Q: Offence with both an `I` and an `F` line — AC3 or AC1? → A: Final; warns (AC3 applies only where an offence has no `F` line).
- Flyway migration ordering vs. CRA-337 (`V1.016`) is a deployment-coordination matter, out of scope for this spec.

### Session 2026-12-03 (second pass — fresh re-verification, user request)

- Spec re-read clause by clause against Jira v2: four-part warning condition, 25 excluded codes (order and spelling, ending `DNULL`), FODA suppression, AC1–AC9 (incl. AC3 "interim result, or no result", AC6 "other case markers", AC7 "two cases evaluated separately", AC8 amend-and-re-run, AC9 "defendant level or offence level"), wording and notes — no drift. E1–E6 remain consistent with the Jira wording.
- Code-review triage (no spec change): trimming of inbound result `shortCode` is shared preprocessor behaviour across all rules — out of scope here, candidate for a separate ticket.

### Session 2026-12-04 (third pass — fresh re-verification, user request)

- Spec re-read against Jira v2: four-part warning condition, 25 excluded codes (Jira order, ending `DNULL`), FODA suppression scoped to the defendant on the case, AC1–AC9, wording (Welsh owned by UI) and case-marker notes (key off `markerTypeCode`, per defendant per case) — no functional drift.
- SC-001 aligned with DR-001: the `.http` file is the fourth coverage level.

### Session 2026-12-04 (final code review follow-ups, user decision)

- Q: Blank short code on a final line? → A: Final, but not substantive (AC4).
- Q: Padded result-line short codes? → A: Trimmed like configured codes (shared helper; AC4/AC5).
- Q: DV case without a `caseUrn`? → A: Not a business case — DV cases always carry a URN; offences without a `caseUrn` stay unattributed and skipped (unchanged).
- Not changed (reviewed): marker label vs code is a caller contract concern; same `defendantId` on two DV cases cannot be disambiguated without a response-contract change (not expected — per-case ids); `I`+`F` interpretation stands (2026-12-03).

### Session 2026-12-11 (BA answers — Jira v4, Simon Bartlett)

- Q: AC3 — warn once at least one offence has a non-excluded final result, even if another is adjourned? → A: No; AC3 stands (cautious by design — the DV offence is often the last dealt with). No change.
- Q: Do offences finally resulted at an earlier hearing count as finally resulted? → A: No; only offences in the hearing are considered. ACs reworded "for the defendant on that case and in that hearing". Matches current behaviour (the request carries only the hearing's offences).
- Q: Can a linked court application be listed with the DV case, and should its offences count? → A: Yes it can; its offences must be ignored → **new AC10** (FR-012, User Story 5).
- Q: Application heard on its own — should it warn? → A: No; only case offences trigger the warning (AC10 scenario 2).
- Q: Offence with both interim and final results? → A: "Not a valid scenario" (2026-12-08); behaviour retained defensively.
- Q: FODA against the defendant rather than an offence? → A: FODA is an offence result; FODA on any one of the defendant's case offences suppresses (current behaviour).

### Session 2026-12-11 (third pass — Jira v4 re-verified, rule readability)

- Jira v4 PDF re-checked clause by clause: four-part warning condition, AC1–AC10, excluded codes, FODA suppression, wording and notes — unchanged since the 2026-12-11 refresh.
- Q: Why was `dvMarkerCount` dropped, and should it be? → A: It was dropped as a review nit after only DV-marked offences formed groups (so it is always 1). That moved Jira clause 1 ("the case has the Domestic Violence case marker") out of the rule definition into code, contrary to Constitution Principle I. Decision: reverted — the rule definition states all four clauses (FR-013); the faster DV-only grouping stays.
- Callers re-checked on `team/CRA-383`: the UI rebase (19.0.75) only adds `isCivil`; application offences still carry no case markers; the hearing backend is unchanged. AC10's basis holds.

## Dependencies

- **Upstream request contract** (`api-cp-crime-hearing-results-validator`): the current request (v26.33) carries `caseUrn` per offence, `defendantId` per offence/result line and `category` (A/I/F) per result line, but **no case markers**. Decision (2026-11-24): add an optional `caseMarkers: [string]` (marker type codes) to `OffenceDto`, alongside `caseUrn`; every offence on a case carries the same list. Released upstream as `api-cp-crime-hearing-results-validator` `27.02.CRA-383` (pinned in `gradle/libs.versions.toml`).
- **Caller** (hearing results UI/BFF): must populate the new case-marker data from the hearing's propagated case markers.
- **Callers and AC10** (verified 2026-12-11 on `team/CRA-383` of `cpp-ui-hearing` and `cpp-context-hearing`): both send linked court application (and court order) offences in `offences[]` with the **linked case's URN and case defendant id**, but **without** case markers (UI omits the field; hearing backend sends an empty list, pinned by `ValidationRequestMapperTest.shouldMapEmptyCaseMarkersForCourtApplicationOffenceEvenWhenLinkedCaseIsMarked`); every case offence carries its case's markers. The request has no explicit application flag, so an offence on a DV case that does not itself carry the DV marker is identified as an application offence (no contract change). The UI gets a matching pinning test.

## Assumptions

- `caseUrn` on each offence is the case identifier used to group offences into cases.
- Callers put their case's markers on **every** case offence and none on application offences (see Dependencies); an offence's own markers therefore identify it as a case offence of a DV case.
- "Final result entered at this hearing" means a category `F` result line present in the draft request.
- An offence with a category `F` result is finally resulted even if it also has `I` or `A` results.
- The Welsh translation of the warning is owned by the UI; this service returns the English text (consistent with all existing rules).
- UI placement (left-aligned above the first offence for the defendant on the case) is driven by the DEFENDANT validation level and the per-case defendant id returned; the response carries no offence id and the service does not render UI.
- The Domestic Violence `markerTypeCode` in `referencedata.case-markers.v2` is `DV` (confirmed 2026-12-02; configurable list, so any future change is config-only).
- The excluded-results list of 25 codes (Jira v2) is complete; configurable.
- Database seed migration for the rule is `V1.020`; gaps in numbering are expected (other branches).
