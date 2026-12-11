# Contract change (upstream): `OffenceDto.caseMarkers`

**Repo**: `api-cp-crime-hearing-results-validator` — `src/main/resources/openapi/openapi-spec.yml`
**Branch**: `dev/CRA-383` (off upstream `main`)
**Compatibility**: additive, optional — existing callers and every other rule are unaffected.

```yaml
    OffenceDto:
      properties:
        # ... existing properties (caseUrn, defendantId, ...)
        caseMarkers:
          type: array
          items:
            type: string
          description: >-
            Case marker type codes (referencedata.case-markers.v2 markerTypeCode, e.g. DV for
            Domestic Violence) held on the prosecution case identified by caseUrn. Markers are
            case-level; every offence on the same case carries the same list. Absent or empty
            means the case has no markers. Used by DR-DV-018.
```

## Example request fragment

```json
{
  "offenceId": "off-1",
  "defendantId": "def-1",
  "offenceCode": "TH68001",
  "offenceTitle": "Theft from the person",
  "orderIndex": 1,
  "caseUrn": "32DN1234567",
  "isConvicted": true,
  "caseMarkers": ["DV"]
}
```

## Caller responsibility

The hearing results UI/BFF populates `caseMarkers` from the hearing's copy of each prosecution case's
markers (propagated by progression via `case-markers-shared-with-hearings`).

## Application offences (AC10, 2026-12-11)

Callers MUST NOT put case markers on offences that belong to a court application or court order, even when
the linked case is DV-marked (they carry the linked case's `caseUrn` and defendant id). DR-DV-018 relies on
this to ignore application offences: only offences that themselves carry the DV marker are evaluated.
Pinned by `cpp-context-hearing` `ValidationRequestMapperTest.shouldMapEmptyCaseMarkersForCourtApplicationOffenceEvenWhenLinkedCaseIsMarked`
and the matching `cpp-ui-hearing` `results-validation.spec.ts` test.
