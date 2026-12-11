# Specification Quality Checklist: Domestic Violence Case Marker Without FODA – Warning (CRA-383)

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-11-24
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- Domain identifiers (rule id, short codes, result categories, `caseMarkers` contract field) are kept deliberately: they are business vocabulary for this rule-engine service and are needed to make the ACs testable.
- DV `markerTypeCode` = `DV` — confirmed 2026-12-02. The excluded-results list is settled by Jira v2 (25 codes, `DNULL` added).
- Upstream dependency: `caseMarkers` on `OffenceDto` in `api-cp-crime-hearing-results-validator` — released as `27.02.CRA-383`.

- 2026-11-25: re-validated after adding Delivery & Test Coverage Requirements (DR-001..DR-006) and re-checking AC1–AC9 against the Jira PDF. All items still pass. DR-00x deliberately name test levels and repo docs; they are delivery requirements, not functional ones.
- 2026-12-01: re-validated against Jira v2 (only change: `DNULL` added as 25th excluded code). Spec updated (excluded list, DR-002/DR-003 counts, clarification session, assumptions, dependency). All items pass; no [NEEDS CLARIFICATION] markers.
- 2026-12-03: re-validated against Jira v2 after PR #345 review. Spec updated with four clarified edge cases (co-defendant FODA does not suppress; same defendant id on two cases evaluated per case; null-category line is not final; `I`+`F` on one offence is final and warns). All items pass; no [NEEDS CLARIFICATION] markers.
- 2026-12-03 (second pass): fresh clause-by-clause re-check against Jira v2 — no drift; all items pass; no [NEEDS CLARIFICATION] markers.
- 2026-12-04 (third pass): fresh re-check against Jira v2 — no functional drift; SC-001 now names the `.http` level (aligned with DR-001). All items pass; no [NEEDS CLARIFICATION] markers.
- 2026-12-11: re-validated against Jira v4 + BA answers (Simon Bartlett). Spec updated: "in that hearing" wording (condition 2, AC3, FR-004), new AC10 / User Story 5 / FR-012 (linked court application offences ignored; application alone never warns), `I`+`F` edge case marked "not a valid scenario" (behaviour retained), DR-001/SC-001 now AC1–AC10, clarification session 2026-12-11. All items pass; no [NEEDS CLARIFICATION] markers.
- 2026-12-11 (third pass): re-validated against Jira v4 (unchanged). Added FR-013 (rule definition states all four warning-condition clauses, Principle I) and clarification session; `dvMarkerCount` removal reverted. All items pass; no [NEEDS CLARIFICATION] markers.
