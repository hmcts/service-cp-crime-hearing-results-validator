# Caller Contract — DR-EMON-017 (electronic monitoring status)

Applies to every caller of `POST /api/validation/validate` that wants DR-EMON-017 to evaluate correctly.
Current callers: **cpp-ui-hearing** (Enter Results, "Save and continue") and **cpp-context-hearing**
(`hearing.command.share-days-results`, share time).

## 1. EM flag per offence

`offences[].hasActiveElectronicMonitoring: boolean`

- `true` when the results context tracking status (`results.get-defendants-tracking-status`) has
  `emStatus == true` for the offence **and** `emLastModifiedTime` (as a UK local date) is **before** the
  hearing day. EM imposed at the current hearing is therefore not flagged.
- `false` otherwise. Omitted / `null` is treated as `false` (rule skips the offence).

| Caller | Implementation |
|--------|----------------|
| cpp-ui-hearing | `draft-result.effects.ts` → `getElectronicMonitoringOffences` (same set as the EM panel) → `buildResultsValidationRequest(..., electronicMonitoringOffenceIds)` |
| cpp-context-hearing | `ElectronicMonitoringStatusService.applyTo(request)` after `ValidationRequestMapper`; fails open (all `false`) if the results query fails |

## 2. Yes/No answer to the EM question results

Question results: `ELMONDET`, `EMREQ`, `EMREQV`, `EMSO` (sent as their own category-A result lines).

Send the answer as a prompt on that line:

```json
{
  "resultLineId": "…",
  "shortCode": "elmondet",
  "category": "A",
  "label": "Is electronic monitoring required (bail)",
  "offenceId": "…",
  "defendantId": "…",
  "prompts": [{ "promptRef": "ELMONDET", "promptValue": "Yes" }]
}
```

- `promptRef`: the question's short code (any case).
- `promptValue`: `"Yes"` or `"No"` (any case). Only `"Yes"` makes the offence "continuing".
- No answer, `"No"`, or any other value ⇒ not continuing.
- The validator accepts the answer on **any** result line of the same offence (backwards compatible with
  the original 018 assumption of a prompt on the parent result), but callers SHOULD put it on the
  question's own line.

| Caller | How "Yes" is derived |
|--------|----------------------|
| cpp-ui-hearing | For every `conditionalMandatory` line: "Yes" when a non-deleted child line (via `draftResult.relations`) matches the definition's Yes child (`childOfTrueResponse !== false`). Exact. (`buildConditionalMandatoryAnswer` in `results-validation.ts`) |
| cpp-context-hearing | For `ELMONDET`/`EMREQ`/`EMREQV`/`EMSO` share lines: "Yes" when `childResultLineIds` contains a non-deleted line of the share command. **Assumes no definition adds a child for "No"** — confirmed for `ELMONDET`; to be confirmed by the BA for the other three. (`ValidationRequestMapper.addElectronicMonitoringRequiredAnswer`) |

## 3. What the validator does not need

- No parent/child links between result lines.
- No change to the request/response schema (API 26.38).
