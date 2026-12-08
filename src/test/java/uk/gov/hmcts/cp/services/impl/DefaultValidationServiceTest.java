package uk.gov.hmcts.cp.services.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import uk.gov.hmcts.cp.openapi.model.DefendantDto;
import uk.gov.hmcts.cp.openapi.model.DraftValidationRequest;
import uk.gov.hmcts.cp.openapi.model.DraftValidationResponse;
import uk.gov.hmcts.cp.openapi.model.OffenceDto;
import uk.gov.hmcts.cp.openapi.model.RuleDetailResponse;
import uk.gov.hmcts.cp.openapi.model.ValidationIssue;
import uk.gov.hmcts.cp.services.feature.FeatureToggleConstants;
import uk.gov.hmcts.cp.services.feature.FeatureToggleService;
import uk.gov.hmcts.cp.services.rules.OffenceDisplayHelper;
import uk.gov.hmcts.cp.services.rules.ValidationIssueResult;
import uk.gov.hmcts.cp.services.rules.ValidationRule;
import uk.gov.hmcts.cp.services.rules.cel.MessageTemplateResolver;

/**
 * Unit tests for {@link DefaultValidationService}.
 */
class DefaultValidationServiceTest {

    private static final FeatureToggleService ALWAYS_ENABLED = featureName -> true;
    private static final MessageTemplateResolver RESOLVER =
            new MessageTemplateResolver(new OffenceDisplayHelper());

    private static final String MDC_VALIDATION_ID = "validationId";

    @AfterEach
    void clearMdc() {
        MDC.remove(MDC_VALIDATION_ID);
    }

    /**
     * Verifies the baseline response when no rules are configured: the request is valid, no issues
     * are returned, and the response metadata is still populated.
     */
    @Test
    void no_rules_should_return_valid_response() {
        DefaultValidationService service = new DefaultValidationService(List.of(), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getIsValid()).isTrue();
        assertThat(response.getValidationId()).startsWith("val-");
        assertThat(response.getTimestamp()).isNotNull();
        assertThat(response.getMode()).isEqualTo("advisory");
        assertThat(response.getErrors().getValidationIssues()).isEmpty();
        assertThat(response.getErrors().getErrorMessages()).isEmpty();
        assertThat(response.getWarnings()).isEmpty();
        assertThat(response.getRulesEvaluated()).isEmpty();
    }

    /**
     * Verifies that a single rule emitting an error makes the overall response invalid and places
     * the issue in the error collection.
     */
    @Test
    void rule_with_error_should_return_invalid_response() {
        ValidationRule errorRule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder()
                                .ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR)
                                .build(),
                        "Test error", null)));
        DefaultValidationService service = new DefaultValidationService(List.of(errorRule), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getIsValid()).isFalse();
        assertThat(response.getErrors().getValidationIssues()).hasSize(1);
        assertThat(response.getErrors().getErrorMessages()).containsExactly("Test error");
        assertThat(response.getWarnings()).isEmpty();
        assertThat(response.getRulesEvaluated()).containsExactly("RULE-001");
    }

    /**
     * Verifies that warning-only rules keep the overall response valid while surfacing the warning
     * and recording the evaluated rule id.
     */
    @Test
    void rule_with_warning_should_return_valid_response() {
        ValidationRule warningRule = stubRule("RULE-002",
                List.of(ValidationIssueResult.forWarning(
                        ValidationIssue.builder()
                                .ruleId("RULE-002")
                                .severity(ValidationIssue.SeverityEnum.WARNING)
                                .build())));
        DefaultValidationService service = new DefaultValidationService(List.of(warningRule), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getIsValid()).isTrue();
        assertThat(response.getErrors().getValidationIssues()).isEmpty();
        assertThat(response.getWarnings()).hasSize(1);
        assertThat(response.getRulesEvaluated()).containsExactly("RULE-002");
    }

    /**
     * Verifies that issues from multiple rules are aggregated into one response and that the
     * service preserves the rule evaluation order.
     */
    @Test
    void multiple_rules_should_be_aggregated() {
        ValidationRule rule1 = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder()
                                .ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR)
                                .build(),
                        "Error from rule 1", null)));
        ValidationRule rule2 = stubRule("RULE-002",
                List.of(ValidationIssueResult.forWarning(
                        ValidationIssue.builder()
                                .ruleId("RULE-002")
                                .severity(ValidationIssue.SeverityEnum.WARNING)
                                .build())));
        DefaultValidationService service = new DefaultValidationService(List.of(rule1, rule2), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getIsValid()).isFalse();
        assertThat(response.getErrors().getValidationIssues()).hasSize(1);
        assertThat(response.getWarnings()).hasSize(1);
        assertThat(response.getRulesEvaluated()).containsExactly("RULE-001", "RULE-002");
    }

    /**
     * Verifies that each validation call receives a fresh generated validation id, even when the
     * same request is evaluated repeatedly.
     */
    @Test
    void validate_should_generate_unique_validation_ids() {
        DefaultValidationService service = new DefaultValidationService(List.of(), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        String id1 = service.validate(request).getValidationId();
        String id2 = service.validate(request).getValidationId();

        assertThat(id1).isNotEqualTo(id2);
    }

    /**
     * Verifies that an exception thrown by one rule does not prevent subsequent rules from running.
     */
    @Test
    void rule_that_throws_should_not_prevent_other_rules() {
        ValidationRule rule1 = stubRule("RULE-001",
                List.of(ValidationIssueResult.forWarning(
                        ValidationIssue.builder()
                                .ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.WARNING)
                                .build())));
        ValidationRule throwingRule = stubRule("RULE-002", null);
        ValidationRule rule3 = stubRule("RULE-003",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder()
                                .ruleId("RULE-003")
                                .severity(ValidationIssue.SeverityEnum.ERROR)
                                .build(),
                        "Error from rule 3", null)));
        DefaultValidationService service = new DefaultValidationService(
                List.of(rule1, throwingRule, rule3), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getErrors().getValidationIssues()).hasSize(1);
        assertThat(response.getWarnings()).hasSize(1);
        assertThat(response.getRulesEvaluated())
                .containsExactly("RULE-001", "RULE-003")
                .doesNotContain("RULE-002");
    }

    /**
     * Verifies that rules are evaluated in priority order (lower number = higher priority).
     * This tests the contract: if rules are sorted before injection, the service preserves that order.
     */
    @Test
    void rules_should_execute_in_provided_order() {
        ValidationRule lowPriority = stubRule("RULE-LOW", 1000,
                List.of(ValidationIssueResult.forWarning(
                        ValidationIssue.builder()
                                .ruleId("RULE-LOW")
                                .severity(ValidationIssue.SeverityEnum.WARNING)
                                .build())));
        ValidationRule highPriority = stubRule("RULE-HIGH", 100,
                List.of(ValidationIssueResult.forWarning(
                        ValidationIssue.builder()
                                .ruleId("RULE-HIGH")
                                .severity(ValidationIssue.SeverityEnum.WARNING)
                                .build())));
        ValidationRule medPriority = stubRule("RULE-MED", 500,
                List.of(ValidationIssueResult.forWarning(
                        ValidationIssue.builder()
                                .ruleId("RULE-MED")
                                .severity(ValidationIssue.SeverityEnum.WARNING)
                                .build())));

        // Simulate what ValidationRuleAutoConfiguration does: sort by priority
        List<ValidationRule> sorted = new ArrayList<>(List.of(lowPriority, highPriority, medPriority));
        sorted.sort(java.util.Comparator.comparingInt(r -> r.getRuleDetail().getPriority()));

        DefaultValidationService service = new DefaultValidationService(sorted, ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getRulesEvaluated())
                .containsExactly("RULE-HIGH", "RULE-MED", "RULE-LOW");
    }

    /**
     * Verifies that when the feature toggle returns disabled, the service returns an immediate
     * success response without evaluating any rules.
     */
    @Test
    void validate_returns_disabled_response_when_feature_disabled() {
        FeatureToggleService disabled = featureName -> false;
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder()
                                .ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR)
                                .build(),
                        "Should not appear", null)));
        DefaultValidationService service = new DefaultValidationService(List.of(rule), disabled, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getIsValid()).isTrue();
        assertThat(response.getMode()).isEqualTo("disabled");
        assertThat(response.getValidationId()).startsWith("val-");
        assertThat(response.getTimestamp()).isNotNull();
        assertThat(response.getErrors().getValidationIssues()).isEmpty();
        assertThat(response.getErrors().getErrorMessages()).isEmpty();
        assertThat(response.getWarnings()).isEmpty();
        assertThat(response.getRulesEvaluated()).isEmpty();
        assertThat(response.getProcessingTimeMs()).isZero();
    }

    /**
     * Verifies that when the feature toggle throws an exception, the service proceeds with
     * normal validation (fail-open defence-in-depth).
     */
    @Test
    void validate_runs_rules_when_toggle_check_throws() {
        FeatureToggleService broken = featureName -> {
            throw new RuntimeException("Toggle broken");
        };
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder()
                                .ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR)
                                .build(),
                        "Error found", null)));
        DefaultValidationService service = new DefaultValidationService(List.of(rule), broken, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder()
                .hearingId("h1")
                .build();

        DraftValidationResponse response = service.validate(request);

        assertThat(response.getMode()).isEqualTo("advisory");
        assertThat(response.getErrors().getValidationIssues()).hasSize(1);
        assertThat(response.getRulesEvaluated()).containsExactly("RULE-001");
    }

    /**
     * Verifies that a single defendant name in an error message is rendered as-is (no joining)
     * when the hearing has more than one defendant (AC5 — one of several defendants is affected).
     */
    @Test
    void formatDefendantNames_single_name_should_appear_unjoined() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Affects ${defendantNames}.", "Alice")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects Alice.");
    }

    /**
     * Verifies two defendant names are joined with " and " and no comma.
     */
    @Test
    void formatDefendantNames_two_names_should_be_joined_with_and() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Bob")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects Alice and Bob.");
    }

    /**
     * Verifies a defendant named by several results of the same template (e.g. one per offence)
     * is listed once when the results carry the same defendant key.
     */
    @Test
    void formatDefendantNames_same_defendant_key_from_multiple_results_should_appear_once() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice", "d1"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice", "d1"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Bob", "d2")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects Alice and Bob.");
        assertThat(response.getErrors().getValidationIssues()).hasSize(3);
    }

    /**
     * Verifies two distinct defendants who share a display name are both listed: dedupe is by
     * defendant key, never by name.
     */
    @Test
    void formatDefendantNames_distinct_defendant_keys_with_same_name_should_both_appear() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "John Smith", "d1"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "John Smith", "d2")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Affects John Smith and John Smith.");
    }

    /**
     * Regression guard for rules whose context carries no defendant key (DR-COEW-005,
     * DR-YRO-004): results without a key bypass deduplication, so their summary is built exactly
     * as before defendant-key deduplication was introduced.
     */
    @Test
    void formatDefendantNames_results_without_defendant_key_should_not_be_deduplicated() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects Alice and Alice.");
    }

    /**
     * A keyless result never consumes a key slot: a keyed result for the same name in the same
     * summary is still listed.
     */
    @Test
    void formatDefendantNames_keyed_and_keyless_results_should_both_be_listed() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Bob", "d2")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects Alice and Bob.");
    }

    /** Defendant deduplication must be scoped to each rule's summary, not the whole response. */
    @Test
    void same_defendant_key_in_different_rules_should_keep_both_error_summaries() {
        ValidationRule firstRule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Affects ${defendantNames}.", "Alice", "d1")));
        ValidationRule secondRule = stubRule("RULE-002",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-002")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Affects ${defendantNames}.", "Alice", "d1")));

        DraftValidationResponse response = new DefaultValidationService(
                List.of(firstRule, secondRule), ALWAYS_ENABLED, RESOLVER)
                .validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getValidationIssues()).hasSize(2);
        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Affects Alice.", "Affects Alice.");
    }

    /**
     * Verifies three+ defendant names use comma separation with "and" before the last name per spec AC4.
     */
    @Test
    void formatDefendantNames_three_names_should_use_comma_and_before_last() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Bob"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Charlie")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(3));

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Affects Alice, Bob and Charlie.");
    }

    /**
     * Verifies five defendant names use comma separation with "and" before the last name per spec AC4.
     */
    @Test
    void formatDefendantNames_five_names_should_use_comma_and_before_last() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Bob"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Charlie"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Dave"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Eve")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(5));

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Affects Alice, Bob, Charlie, Dave and Eve.");
    }

    /**
     * Verifies that two conditions on the same rule, each with a distinct errorMessageTemplate,
     * each produce their own error message independently. Previously putIfAbsent keyed by ruleId
     * silently dropped the second template's message.
     */
    @Test
    void rule_with_two_different_errorMessageTemplates_should_produce_separate_error_messages() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Condition A affects ${defendantNames}.", "Alice"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Condition B affects ${defendantNames}.", "Bob")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Condition A affects Alice.", "Condition B affects Bob.");
    }

    /**
     * AC1-AC4: when the current hearing contains only one defendant, the "This affects &lt;name&gt;"
     * clause must not appear in the error message at all, regardless of how many cases or offences
     * that defendant's triggered condition spans.
     */
    @Test
    void validate_should_omit_this_affects_clause_when_hearing_has_single_defendant() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Some offences are missing information. This affects ${defendantNames}.",
                        "Alex Driver")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(1));

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Some offences are missing information.");
    }

    /**
     * AC5: when the current hearing contains two or more defendants, the "This affects &lt;name&gt;"
     * clause is retained exactly as it does today.
     */
    @Test
    void validate_should_retain_this_affects_clause_when_hearing_has_multiple_defendants() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Some offences are missing information. This affects ${defendantNames}.",
                        "Alex Driver")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Some offences are missing information. This affects Alex Driver.");
    }

    /**
     * masterDefendantId linkage: two defendant records sharing the same non-blank
     * masterDefendantId represent the same person across linked cases and must be folded into a
     * single distinct defendant when deciding the "This affects" clause — mirroring the
     * masterDefendantId dedupe grouping already used by preprocessors (see
     * {@code PreprocessorHelper.buildDefendantDedupeKeys}). Without the fold, this hearing would
     * incorrectly look like a two-defendant hearing and retain the clause.
     */
    @Test
    void validate_should_omit_this_affects_clause_when_defendant_records_share_master_defendant_id() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Some offences are missing information. This affects ${defendantNames}.",
                        "Alex Driver")));
        DraftValidationRequest request = DraftValidationRequest.builder().hearingId("h1").defendants(List.of(
                DefendantDto.builder().defendantId("d1").masterDefendantId("m1")
                        .firstName("Alex").lastName("Driver").build(),
                DefendantDto.builder().defendantId("d2").masterDefendantId("m1")
                        .firstName("Alex").lastName("Driver").build())).build();

        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(request);

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Some offences are missing information.");
    }

    /**
     * Defensive edge case: a request with no defendants recorded at all is treated the same as a
     * single-defendant hearing, so the clause is omitted rather than substituting an empty name.
     */
    @Test
    void validate_should_omit_this_affects_clause_when_request_has_no_defendants_recorded() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Some offences are missing information. This affects ${defendantNames}.",
                        "Alex Driver")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(minimalRequest());

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Some offences are missing information.");
    }

    /**
     * Verifies that two ValidationIssueResults sharing an identical errorMessage AND identical
     * defendant key under the same rule collapse to a single occurrence of that name in the
     * aggregated "This affects" text -- the scenario a per-breach-occurrence preprocessor
     * (e.g. DR-APP-009's ApplicationResultOffencePreprocessor) produces when the same defendant
     * breaches with the same label on two different offences. In production, CelValidationRule
     * always supplies context.defendantId() as the key; deduplication is by key, not by name.
     * Identified during a second /speckit.analyze pass on feature
     * 010-application-result-offence-error (research.md R8).
     */
    @Test
    void appendDefendantName_shouldDedupeIdenticalNameUnderSameErrorMessage() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice", "d1"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice", "d1")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects Alice.");
    }

    /**
     * Verifies a blank ({@code ""}) affectedDefendantName is silently omitted from the aggregated
     * "This affects" text rather than rendered as an empty entry -- the fallback used when a
     * breaching result's defendant cannot be resolved to a real name (see DR-APP-009's
     * ApplicationResultBreachContext).
     */
    @Test
    void appendDefendantName_shouldOmitBlankNameFromAffectsList() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "Alice"),
                        ValidationIssueResult.forError(
                                ValidationIssue.builder().ruleId("RULE-001")
                                        .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                                "Affects ${defendantNames}.", "")));
        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects Alice.");
    }

    /**
     * Regression test for an NPE risk identified during a second /speckit.analyze pass: when
     * every ValidationIssueResult contributing to one errorMessage group has a blank
     * affectedDefendantName, the aggregated names list for that group must resolve to "no names"
     * rather than a null List reaching {@code MessageTemplateResolver.resolveDefendantNames} --
     * which would otherwise throw a NullPointerException on {@code names.isEmpty()} for any
     * multi-defendant hearing.
     */
    @Test
    void appendDefendantName_shouldNotThrowWhenEveryNameInGroupIsBlank() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Affects ${defendantNames}.", "")));

        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages()).containsExactly("Affects .");
    }

    /**
     * Verifies a null affectedDefendantName still takes the pre-existing "standalone message"
     * path -- unaffected by the dedup/blank-name guard, which only runs when appendDefendantName
     * is actually called. Documents unchanged framework behaviour alongside the new guards above.
     */
    @Test
    void nullAffectedDefendantName_shouldTakeStandaloneMessagePath() {
        ValidationRule rule = stubRule("RULE-001",
                List.of(ValidationIssueResult.forError(
                        ValidationIssue.builder().ruleId("RULE-001")
                                .severity(ValidationIssue.SeverityEnum.ERROR).build(),
                        "Standalone message with unresolved ${defendantNames} token.", null)));

        DraftValidationResponse response = new DefaultValidationService(
                List.of(rule), ALWAYS_ENABLED, RESOLVER).validate(requestWithDefendantCount(2));

        assertThat(response.getErrors().getErrorMessages())
                .containsExactly("Standalone message with unresolved ${defendantNames} token.");
    }

    private static DraftValidationRequest minimalRequest() {
        return DraftValidationRequest.builder().hearingId("h1").build();
    }

    /**
     * Builds a request carrying exactly {@code count} distinct defendants (no masterDefendantId
     * set, so each record is its own person), used to drive the hearing-defendant-count-dependent
     * "This affects" clause behaviour (AC1-AC5). Defendant identity/names are irrelevant to that
     * behaviour — only the distinct-defendant count matters.
     */
    private static DraftValidationRequest requestWithDefendantCount(final int count) {
        final List<DefendantDto> defendants = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            defendants.add(DefendantDto.builder()
                    .defendantId("d" + i)
                    .firstName("First" + i)
                    .lastName("Last" + i)
                    .build());
        }
        return DraftValidationRequest.builder().hearingId("h1").defendants(defendants).build();
    }

    private static ValidationRule stubRule(String ruleId, List<ValidationIssueResult> results) {
        return stubRule(ruleId, 1000, results);
    }

    private static ValidationRule stubRule(String ruleId, int priority, List<ValidationIssueResult> results) {
        return new ValidationRule() {
            @Override
            public RuleDetailResponse getRuleDetail() {
                return RuleDetailResponse.builder()
                        .ruleId(ruleId)
                        .title("Test rule " + ruleId)
                        .description("Test description")
                        .priority(priority)
                        .severity(RuleDetailResponse.SeverityEnum.ERROR)
                        .enabled(true)
                        .build();
            }

            @Override
            public List<ValidationIssueResult> evaluate(DraftValidationRequest request) {
                if (results == null) {
                    throw new RuntimeException("Simulated rule failure");
                }
                return results;
            }
        };
    }

    /**
     * Verifies the generated validation id is visible in the MDC while rules evaluate (so issue
     * logs can carry it) and is removed once evaluation completes.
     */
    @Test
    void validate_should_expose_validationId_in_mdc_during_evaluation_and_remove_after() {
        AtomicReference<String> mdcDuringEvaluation = new AtomicReference<>();
        ValidationRule capturingRule = capturingRule("RULE-001", mdcDuringEvaluation);
        DefaultValidationService service = new DefaultValidationService(List.of(capturingRule), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder().hearingId("h1").build();

        DraftValidationResponse response = service.validate(request);

        assertThat(mdcDuringEvaluation.get())
                .startsWith("val-")
                .isEqualTo(response.getValidationId());
        assertThat(MDC.get(MDC_VALIDATION_ID)).isNull();
    }

    /**
     * Verifies any pre-existing MDC validation id is restored after evaluation rather than removed.
     */
    @Test
    void validate_should_restore_previous_validationId_after_evaluation() {
        MDC.put(MDC_VALIDATION_ID, "pre-existing");
        DefaultValidationService service = new DefaultValidationService(List.of(), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder().hearingId("h1").build();

        service.validate(request);

        assertThat(MDC.get(MDC_VALIDATION_ID)).isEqualTo("pre-existing");
    }

    /**
     * Verifies the MDC validation id is cleaned up even when a rule throws during evaluation.
     */
    @Test
    void validate_should_remove_validationId_from_mdc_even_when_rule_throws() {
        ValidationRule throwingRule = stubRule("RULE-001", null);
        DefaultValidationService service = new DefaultValidationService(List.of(throwingRule), ALWAYS_ENABLED, RESOLVER);
        DraftValidationRequest request = DraftValidationRequest.builder().hearingId("h1").build();

        service.validate(request);

        assertThat(MDC.get(MDC_VALIDATION_ID)).isNull();
    }

    private static ValidationRule capturingRule(String ruleId, AtomicReference<String> mdcHolder) {
        return new ValidationRule() {
            @Override
            public RuleDetailResponse getRuleDetail() {
                return RuleDetailResponse.builder()
                        .ruleId(ruleId)
                        .title("Capturing rule " + ruleId)
                        .priority(1000)
                        .severity(RuleDetailResponse.SeverityEnum.ERROR)
                        .enabled(true)
                        .build();
            }

            @Override
            public List<ValidationIssueResult> evaluate(DraftValidationRequest request) {
                mdcHolder.set(MDC.get(MDC_VALIDATION_ID));
                return List.of();
            }
        };
    }

    @Nested
    @DisplayName("Civil hearings - gated by the ValidateCivilHearings flag (default off)")
    class CivilHearingExclusion {

        private static final String CIVIL_FLAG = FeatureToggleConstants.VALIDATE_CIVIL_HEARINGS.getFeatureName();

        /** Results validation on, civil validation off. */
        private final FeatureToggleService civilFlagOff = featureName -> !CIVIL_FLAG.equals(featureName);

        @Test
        void validate_anyOffenceCivil_and_civilFlagDisabled_should_skip_all_rules_and_return_valid() {
            AtomicBoolean evaluated = new AtomicBoolean(false);
            ValidationRule rule = trackingErrorRule("RULE-001", evaluated);
            DefaultValidationService service = new DefaultValidationService(List.of(rule), civilFlagOff, RESOLVER);

            DraftValidationResponse response = service.validate(requestWithOffences(
                    offence("off1", false), offence("off2", true)));

            assertThat(evaluated).isFalse();
            assertThat(response.getIsValid()).isTrue();
            assertThat(response.getValidationId()).startsWith("val-");
            assertThat(response.getMode()).isEqualTo("advisory");
            assertThat(response.getRulesEvaluated()).isEmpty();
            assertThat(response.getErrors().getValidationIssues()).isEmpty();
            assertThat(response.getErrors().getErrorMessages()).isEmpty();
            assertThat(response.getWarnings()).isEmpty();
        }

        @Test
        void validate_anyOffenceCivil_and_civilFlagEnabled_should_evaluate_all_rules() {
            AtomicBoolean evaluated = new AtomicBoolean(false);
            ValidationRule rule = trackingErrorRule("RULE-001", evaluated);
            DefaultValidationService service = new DefaultValidationService(List.of(rule), ALWAYS_ENABLED, RESOLVER);

            DraftValidationResponse response = service.validate(requestWithOffences(
                    offence("off1", false), offence("off2", true)));

            assertThat(evaluated).isTrue();
            assertThat(response.getIsValid()).isFalse();
            assertThat(response.getRulesEvaluated()).containsExactly("RULE-001");
        }

        @Test
        void validate_anyOffenceCivil_and_civilFlagCheckThrows_should_default_to_skipping_rules() {
            AtomicBoolean evaluated = new AtomicBoolean(false);
            ValidationRule rule = trackingErrorRule("RULE-001", evaluated);
            FeatureToggleService civilFlagBroken = featureName -> {
                if (CIVIL_FLAG.equals(featureName)) {
                    throw new IllegalStateException("Azure unavailable");
                }
                return true;
            };
            DefaultValidationService service = new DefaultValidationService(List.of(rule), civilFlagBroken, RESOLVER);

            DraftValidationResponse response = service.validate(requestWithOffences(offence("off1", true)));

            assertThat(evaluated).isFalse();
            assertThat(response.getIsValid()).isTrue();
            assertThat(response.getRulesEvaluated()).isEmpty();
        }

        @Test
        void validate_civilFlag_should_be_looked_up_with_default_false() {
            List<String> lookups = new ArrayList<>();
            FeatureToggleService recording = new FeatureToggleService() {
                @Override
                public boolean isFeatureEnabled(String featureName) {
                    throw new AssertionError("single-arg lookup must not be used");
                }

                @Override
                public boolean isFeatureEnabled(String featureName, boolean defaultValue) {
                    lookups.add(featureName + "=" + defaultValue);
                    return defaultValue;
                }
            };
            AtomicBoolean evaluated = new AtomicBoolean(false);
            DefaultValidationService service = new DefaultValidationService(
                    List.of(trackingErrorRule("RULE-001", evaluated)), recording, RESOLVER);

            service.validate(requestWithOffences(offence("off1", true)));

            assertThat(lookups).containsExactly("ResultsValidation=true", CIVIL_FLAG + "=false");
            assertThat(evaluated).isFalse();
        }

        @Test
        void validate_noOffenceCivil_and_civilFlagDisabled_should_evaluate_rules() {
            AtomicBoolean evaluated = new AtomicBoolean(false);
            ValidationRule rule = trackingErrorRule("RULE-001", evaluated);
            DefaultValidationService service = new DefaultValidationService(List.of(rule), civilFlagOff, RESOLVER);

            DraftValidationResponse response = service.validate(requestWithOffences(
                    offence("off1", false), offence("off2", null)));

            assertThat(evaluated).isTrue();
            assertThat(response.getIsValid()).isFalse();
            assertThat(response.getRulesEvaluated()).containsExactly("RULE-001");
        }

        @Test
        void validate_nullOffenceEntries_and_civilFlagDisabled_should_evaluate_rules() {
            AtomicBoolean evaluated = new AtomicBoolean(false);
            ValidationRule rule = trackingErrorRule("RULE-001", evaluated);
            DefaultValidationService service = new DefaultValidationService(List.of(rule), civilFlagOff, RESOLVER);
            List<OffenceDto> offences = new ArrayList<>();
            offences.add(null);
            DraftValidationRequest request = DraftValidationRequest.builder()
                    .hearingId("h1")
                    .offences(offences)
                    .build();

            DraftValidationResponse response = service.validate(request);

            assertThat(evaluated).isTrue();
            assertThat(response.getRulesEvaluated()).containsExactly("RULE-001");
        }

        private DraftValidationRequest requestWithOffences(OffenceDto... offences) {
            return DraftValidationRequest.builder()
                    .hearingId("h1")
                    .offences(List.of(offences))
                    .build();
        }

        private OffenceDto offence(String offenceId, Boolean isCivil) {
            return OffenceDto.builder()
                    .offenceId(offenceId)
                    .isCivil(isCivil)
                    .build();
        }

        private ValidationRule trackingErrorRule(String ruleId, AtomicBoolean evaluated) {
            ValidationRule delegate = stubRule(ruleId,
                    List.of(ValidationIssueResult.forError(
                            ValidationIssue.builder()
                                    .ruleId(ruleId)
                                    .severity(ValidationIssue.SeverityEnum.ERROR)
                                    .build(),
                            "Test error", null)));
            return new ValidationRule() {
                @Override
                public RuleDetailResponse getRuleDetail() {
                    return delegate.getRuleDetail();
                }

                @Override
                public List<ValidationIssueResult> evaluate(DraftValidationRequest request) {
                    evaluated.set(true);
                    return delegate.evaluate(request);
                }
            };
        }
    }
}
