# Quickstart: DR-DV-018 (CRA-383)

## 1. Upstream DTO

Released: `api-hearing-results-validator = "27.02.CRA-383"` in `gradle/libs.versions.toml`
(adds `OffenceDto.caseMarkers` — contracts/offence-dto-case-markers.md).

## 2. Build & test

```bash
gradle test --tests "uk.gov.hmcts.cp.services.rules.cel.DomesticViolenceFoda*"
gradle test --tests "uk.gov.hmcts.cp.integration.DomesticViolenceFodaRuleIT"
gradle build            # checkstyle + PMD + all tests
gradle api              # live API suite incl. DomesticViolenceFodaApiHttpLiveTest
gradle jacocoTestReport # confirm full coverage of the new preprocessor/context
```

## 3. Manual check

Run the service locally (port 4550) and execute
`specs/019-dv-marker-foda-warning/CRA-383.http`. Each request is labelled with its AC and
expected outcome, and carries a `client.test` response handler that asserts it (IntelliJ HTTP client).

```bash
docker compose up -d --build --wait app db wiremock   # --build: otherwise a stale local image may be reused
# … run CRA-383.http …
docker compose down
```

| AC | Payload essentials | Expect DR-DV-018 |
|----|--------------------|------------------|
| AC1 | `caseMarkers:["DV"]`, one offence, `FO` cat F | 1 DEFENDANT warning |
| AC2 | two offences: `WDRN` F + `FO` F | 1 warning |
| AC3 | `FO` F + second offence `RI` cat I / no lines | none |
| AC4 | `WDRN` F + `DISM` F | none |
| AC5 | AC1 + `FODA` cat A on offence | none |
| AC6 | no markers / `caseMarkers:["VW"]` | none |
| AC7 | 2 defendants × 2 cases, mixed | one per qualifying pair |
| AC8 | AC1 → `isValid:true`; resend with FODA → cleared | as stated |
| AC9 | AC1 with `isConvicted:false` (+ CROWN, bail `B` for DR-URG-008) | DR-DV-018 + DR-CONV-006 (+ DR-URG-008), each separate |
| AC10 | AC1 + application offence (same `caseUrn`/`defendantId`, no `caseMarkers`) adjourned cat I | 1 DEFENDANT warning |
| AC10 | application offence only (no `caseMarkers`), sentenced | none |
