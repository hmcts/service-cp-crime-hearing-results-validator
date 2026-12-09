# Quickstart: Electronic Monitoring Status Validation (CRA-38)

## Prerequisites

- Java 25, Docker Desktop running
- Local checkout on `dev/CRA-38-electronic-monitoring-status`

## Run tests

```bash
# Unit + integration tests
gradle test

# Single test class
gradle test --tests "uk.gov.hmcts.cp.services.rules.cel.ElectronicMonitoringPreprocessorTest"
gradle test --tests "uk.gov.hmcts.cp.integration.ElectronicMonitoringStatusIT"

# Full build (Checkstyle + PMD + tests)
gradle build

# API tests (starts docker-compose automatically)
gradle api
```

## Test the rule locally via HTTP

Start the service:

```bash
docker-compose up -d
# or
gradle bootRun
```

Then use the HTTP scratch file:

```bash
# IntelliJ: open src/main/java/uk/gov/hmcts/cp/services/rules/http/CRA-38.http and click Run
# or curl:
curl -s -X POST http://localhost:4550/validate \
  -H "Content-Type: application/json" \
  -d @specs/018-electronic-monitoring-status/contracts/validation-api-delta.md
```

## Key files

| File | Purpose |
|------|---------|
| `src/main/resources/rules/DR-EMON-017.yaml` | YAML rule — edit to tune conditions/messages |
| `src/main/java/.../ElectronicMonitoringPreprocessor.java` | Preprocessor logic |
| `src/main/java/.../ElectronicMonitoringContext.java` | CEL context record |
| `src/main/resources/db/migration/V1.019__*.sql` | DB migration for the validation_rule row |
| `src/test/java/.../ElectronicMonitoringPreprocessorTest.java` | Unit tests |
| `src/test/java/.../integration/ElectronicMonitoringStatusIT.java` | Integration tests |
| `src/apiTest/java/.../ElectronicMonitoringStatusApiHttpLiveTest.java` | Live API tests |

## Verify the rule is registered at startup

```bash
grep "DR-EMON-017" logs/app.log
# or
curl http://localhost:4550/validate/rules | jq '.[] | select(.id == "DR-EMON-017")'
```

---

## Revision 2026-12-08 — verify the caller contract

```bash
gradle test --tests "uk.gov.hmcts.cp.services.rules.cel.ElectronicMonitoringPreprocessorTest"
gradle test --tests "uk.gov.hmcts.cp.integration.ElectronicMonitoringStatusIT"
```

### Manual check (running service, port 4550)

```bash
curl -s -X POST http://localhost:4550/api/validation/validate \
  -H 'Content-Type: application/json' -H 'CJSCPPUID: test-user' \
  -H 'CPP-ACTION: validation-service.validate' \
  -d '{
    "hearingId":"h1","hearingDay":"2026-12-08","courtType":"MAGISTRATES",
    "resultLines":[
      {"resultLineId":"l1","shortCode":"rc","category":"I","label":"Remanded on conditional bail","defendantId":"d1","offenceId":"o1"},
      {"resultLineId":"l2","shortCode":"elmondet","category":"A","label":"Is electronic monitoring required (bail)","defendantId":"d1","offenceId":"o1",
       "prompts":[{"promptRef":"ELMONDET","promptValue":"No"}]}
    ],
    "defendants":[{"defendantId":"d1","firstName":"Test","lastName":"Person"}],
    "offences":[{"offenceId":"o1","defendantId":"d1","offenceCode":"TH68023","offenceTitle":"Robbery","orderIndex":1,"hasActiveElectronicMonitoring":true}]
  }' | jq '.errors.validationIssues[] | select(.ruleId=="DR-EMON-017") | .message'
```

Expected: the offence-level EM message. Change `"No"` to `"Yes"` → no DR-EMON-017 issue.
