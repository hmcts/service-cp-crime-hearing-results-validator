# Response contract: DR-DV-018

No schema change. One `ValidationIssue` in `warnings[]` per qualifying defendant–case combination.

```json
{
  "isValid": true,
  "warnings": [
    {
      "ruleId": "DR-DV-018",
      "severity": "WARNING",
      "validationLevel": "DEFENDANT",
      "affectedDefendants": [
        {
          "defendantId": "def-1",
          "message": "This case has a Domestic Violence case marker. Before sharing, check whether 'Finding of Domestic Abuse (FODA)' should be added to the results."
        }
      ]
    }
  ]
}
```

- `severity` is `WARNING` → never contributes to `errors`, `isValid` unaffected (AC8).
- No `affectedOffences` on this issue; the UI places DEFENDANT-level warnings above the defendant's first offence.
- Other rules' issues are returned alongside, unmerged (AC9).
- The DB ceiling may disable the rule but can never raise it above `WARNING`.
