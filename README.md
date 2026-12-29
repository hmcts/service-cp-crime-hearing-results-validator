# Crime Hearing Results Validator

A Spring Boot service that validates draft hearing results before they are shared. The service applies configurable validation rules to detect issues such as missing concurrent/consecutive sentencing information, and returns structured error and warning responses.

## Validation Rules Engine

Rules are defined in YAML files using [CEL (Common Expression Language)](https://cel.dev/) for condition expressions. This makes rules readable and reviewable by non-technical stakeholders such as Business Analysts, without requiring Java knowledge.

### Example Rule (YAML)

```yaml
rule:
  id: "DR-SENT-001"
  title: "Custodial and suspended sentence concurrent/consecutive check"
  conditions:
    - id: "AC2"
      name: "Multiple offences missing info"
      expression: "noInfoCount > 0"
      severity: ERROR
      messageTemplate: >-
        Offence/counts ${offenceNumbers} do not include details of whether
        they are concurrent or consecutive.
```

Rule files are located in `src/main/resources/rules/`.

### Current Rules

18 rules are shipped, each backed by its own registered preprocessor (18 `ValidationPreprocessor` beans).

| Rule ID | Description |
|---------|-------------|
| DR-SENT-001 | Custodial and suspended sentence concurrent/consecutive check |
| DR-DISQ-002 | Extended test disqualification check |
| DR-CTL-003 | CTL missing check |
| DR-YRO-004 | Youth Rehabilitation Order end date and curfew requirement duration validation |
| DR-COEW-005 | Community order end date validation |
| DR-CONV-006 | No conviction on sentenced offence check |
| DR-AGE-007 | Imprisonment result age restriction |
| DR-SEX-008 | Sexual offence notification requirement missing |
| DR-URG-008 | Urgent Result Missing – Conditional Bail Ended |
| DR-APP-009 | Application result recorded against an offence |
| DR-RESTRAO-010 | Restraining Order – Multiple Protected Persons Warning |
| DR-SENT-011 | Custodial sentence recorded against non-imprisonable offence |
| DR-END-012 | Endorsement/disqualification missing on endorsable offence |
| DR-DISQ-013 | Drug driving offence with course-reduction disqualification (DDRCO / DDRCOT) block |
| DR-END-014 | Endorsement or disqualification result on non-endorsable offence |
| DR-BAIL-015 | Pre-release bail conditions on a conditional bail result |
| DR-BAIL-016 | Pre-release bail condition entered for defendant in custody, care, or youth detention |
| DR-DV-018 | Domestic Violence case marker without FODA (Finding of Domestic Abuse) warning |

### Adding a New Rule

1. Create a YAML rule file named `DR-<category>-<number>.yaml` in `src/main/resources/rules/`
2. Define the preprocessing configuration, CEL conditions, and message templates
3. The rule is auto-discovered at startup by `ValidationRuleAutoConfiguration`
4. If no existing `preprocessing.type` fits the rule's context shape, add a new
   `ValidationPreprocessor` bean (see below) — no other Java changes are required

> **Preprocessor dispatch is data-driven.** `ValidationPreprocessor` beans register themselves
> under a `type()` qualifier; `PreprocessorRegistry` builds a qualifier → bean map at startup
> (failing fast on a duplicate qualifier) and `CelValidationRule` resolves each rule's preprocessor
> via `PreprocessorRegistry.require(preprocessing.type)`. Eighteen preprocessors are registered today
> (one per rule above); adding a new one is a case of implementing `ValidationPreprocessor` with a
> new qualifier and pointing a rule's YAML `preprocessing.type` at it — no dispatch code to touch.

### Runtime Rule Overrides

Rules can be toggled or have their severity adjusted at runtime, without redeployment, via `PATCH /api/validation/rules/{ruleId}` (body: `enabled` and/or `severity`). Overrides are stored in the `validation_rule` database table; the caller's `CJSCPPUID` is recorded in `updated_by`.

| Column | Type | Description |
|--------|------|-------------|
| `id` | VARCHAR(20) | Rule ID, must match the YAML file (e.g. `DR-SENT-001`) |
| `enabled` | BOOLEAN | `false` disables the rule entirely |
| `severity` | VARCHAR(20) | Maximum severity ceiling (see below) |
| `updated_at` | TIMESTAMP | Last modification time |
| `updated_by` | VARCHAR(100) | User who made the change |

#### Severity Ceiling Model

A single rule can contain multiple conditions with different severities. For example, DR-SENT-001 has:

- **AC2** (missing concurrent/consecutive info) — `ERROR` (blocks sharing)
- **AC3** (both concurrent and consecutive) — `WARNING` (advisory)
- **AC4** (no primary sentence) — `WARNING` (advisory)

The database `severity` column acts as a **ceiling**, not a blanket replacement. It caps condition severities downward but never upgrades them:

| Condition | YAML severity | DB override = `WARNING` | DB override = `ERROR` | No override |
|-----------|--------------|------------------------|----------------------|-------------|
| AC2 | ERROR | WARNING (capped) | ERROR | ERROR |
| AC3 | WARNING | WARNING | WARNING | WARNING |
| AC4 | WARNING | WARNING | WARNING | WARNING |

This means setting a rule's severity to `WARNING` in the database effectively says "stop this rule from blocking shares" — all conditions become non-blocking while still surfacing as warnings. Setting it to `ERROR` (or having no override) leaves each condition at its YAML-defined severity.

## Adding a New Feature (spec-kit workflow)

This project uses [GitHub Spec Kit](https://github.com/github/spec-kit) for spec-driven feature development. New features flow through four sequential commands:

```
/speckit-specify  →  /speckit-plan  →  /speckit-tasks  →  /speckit-implement
```

**Branch convention.** Features live on Jira-id-prefixed branches (e.g. `DD-41656-extended-test-disqualification`). The `before_specify` hook auto-creates the branch when you start a spec; if your feature description doesn't already start with a Jira id, the hook prompts for one (or use `--no-jira-id` to fall back to sequential `001-...` numbering for non-Jira work).

**Spec artefacts** live under `specs/<NNN-slug>/`:

- `spec.md` — what the feature is and why (user stories, acceptance criteria)
- `plan.md` — technical design and constitution-check gates
- `tasks.md` — ordered, dependency-aware task list ready for implementation
- `checklists/requirements.md` — spec quality checklist
- sibling `data-model.md`, `research.md`, `contracts/`, `quickstart.md` as needed

**Auto-commit.** When `/speckit-specify` finishes, the `after_specify` hook offers to auto-commit the new spec, requirements checklist, and `.specify/feature.json` pointer with the message `docs(spec): add feature specification`. Plan / tasks / implement phases commit manually with conventional-commits messages.

**Principles.** The team's non-negotiable principles — YAML/CEL Rule-First, Constructor Injection, Layered Architecture with data-driven preprocessor dispatch, Spec-Driven Build Loop, HMCTS Standards, Severity-Ceiling-Never-Promote, SLF4J-only (no `System.out`), TDD — live in [.specify/memory/constitution.md](.specify/memory/constitution.md). Reviewers cite this in PR feedback.

## API Endpoints

| Method | Path | Description |
|--------|------|-------------|
| POST | `/api/validation/validate` | Validate draft hearing results |
| GET | `/api/validation/rules` | List all validation rules |
| GET | `/api/validation/rules/{ruleId}` | Get rule detail by ID |
| PATCH | `/api/validation/rules/{ruleId}` | Update a rule's runtime override (`enabled`, `severity` ceiling) |

## External Dependencies

| Dependency | Used by | Configuration | Failure behaviour |
|------------|---------|---------------|-------------------|
| Reference-data offences (`referencedataoffences-query-api`) | DR-SEX-008 (`misCode`), DR-SENT-011 (custodial indicator), DR-END-012 (endorsable flag) | `CP_BASE_URL`, `REFERENCEDATA_OFFENCES_ENABLED` (default `true`), `REFERENCEDATA_OFFENCES_CONNECT_TIMEOUT_MS` (2000), `REFERENCEDATA_OFFENCES_READ_TIMEOUT_MS` (3000), `REFERENCEDATA_OFFENCES_CACHE_TTL` (3600s) | Fail-open: lookup failures return no value and the dependent warning is not raised. Only successful lookups are cached. The inbound `CJSCPPUID` is forwarded for the downstream ACL. |
| Azure App Configuration | `RESULTS_VALIDATION` feature toggle | `FEATURE_MANAGER_CONNECTION_STRING` | When disabled, `/validate` returns success with `mode="disabled"`. |

## Prerequisites

- **Java 25 or later**
- **Gradle** (the project defines which version to use via `gradle/wrapper/gradle-wrapper.properties`)

Verify installation:
```bash
java -version
gradle -v
```

## Build

```bash
gradle build
```

## Adding HMCTS Library Dependencies

This service's base package is `uk.gov.hmcts.cp`, which means Spring Boot component scanning picks up `@Component` classes from any library JAR under that same package. For example, `cp-audit-filter-springboot` has beans in `uk.gov.hmcts.cp.filter.audit` that get scanned directly, bypassing the library's autoconfiguration conditionals.

When adding a new `uk.gov.hmcts.cp.*` library, check whether it has `@Component`-annotated classes. If so, add an exclude filter in `Application.java`:

```java
@ComponentScan(
    basePackages = "uk.gov.hmcts.cp",
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.REGEX,
        pattern = "uk\\.gov\\.hmcts\\.cp\\.filter\\.audit\\..*"
    )
)
```

Libraries under different base packages (e.g. `uk.gov.moj.cpp.authz` for `cp-auth-rules-filter`) are not affected.

## Tests

```bash
gradle test       # unit and integration tests
gradle api        # API tests
```

## Environment Setup

This project uses `.env` and `.envrc` files for environment variable management.

**Quick Setup:**
1. Install `direnv`: `brew install direnv` (macOS) or your distro's package manager (e.g. `sudo apt install direnv`)
2. Add to shell: `echo 'eval "$(direnv hook zsh)"' >> ~/.zshrc`
3. Allow direnv: `direnv allow`
4. Create `.env` file with your local configuration

**Server Port:** Default `4550`. Override with `export SERVER_PORT=8080`.

See the [Environment Variables Guide](docs/EnvironmentVariables.md) for full details.

## Documentation

- [Environment Variables Guide](docs/EnvironmentVariables.md)
- [JWT Filter Documentation](docs/JWTFilter.md)
- [Logging Documentation](docs/Logging.md)
- [Pipeline Documentation](docs/PIPELINE.md)
- [Spring Boot v4 Upgrade Guide](docs/SpringUpgradev4.md)

## Static Code Analysis

```bash
gradle checkstyleMain   # Checkstyle (Google style, zero warnings allowed)
gradle pmdMain          # PMD on main sources
gradle pmdTest          # PMD on test sources
```

## License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.
