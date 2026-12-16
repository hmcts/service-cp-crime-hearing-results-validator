package uk.gov.hmcts.cp.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

/**
 * Live HTTP coverage for DR-SENT-011 (custodial sentence recorded against a non-imprisonable
 * offence) against a running service instance.
 *
 * <p>The docker-compose WireMock container mounts {@code ./wiremock/mappings/}, which includes
 * {@code referencedataoffences-nonimprisonable-stub.json}. Each offence code used here maps to a
 * stubbed reference-data response: {@code live-nonimprisonable-n} (custodial indicator N),
 * {@code live-nonimprisonable-y} (custodial indicator Y) and {@code live-nonimprisonable-fail-open}
 * (HTTP 500).
 *
 * <p>Per-rule live test classes must not toggle rule state, so {@link #assumeRuleEnabled()} reads
 * the live enabled flag and skips the suite when the rule is off.
 *
 * <p>Acceptance criteria covered:
 * <ul>
 *   <li>AC1 — custodial result on an offence whose custodial indicator is N → WARNING</li>
 *   <li>Bypass — custodial result on an imprisonable offence (indicator Y) → no warning</li>
 *   <li>Bypass — non-custodial result → no warning</li>
 *   <li>Fail-open — reference-data lookup returns 500 → no warning, rule still evaluated</li>
 * </ul>
 */
class NonImprisonableOffenceApiHttpLiveTest {

    private static final String IS_VALID = "isValid";
    private static final String ERRORS = "errors";
    private static final String VALIDATION_ISSUES = "validationIssues";
    private static final String WARNINGS = "warnings";
    private static final String RULES_EVALUATED = "rulesEvaluated";
    private static final String RULE_ID_FIELD = "ruleId";
    private static final String RULE_ID = "DR-SENT-011";
    private static final String CUSTODIAL_SHORT_CODE = "IMP";

    private static final String EXPECTED_MESSAGE =
            "A custodial sentence may not be available for this offence. "
                    + "Check the sentence is correct before continuing.";

    private final String baseUrl = System.getProperty("app.baseUrl", "http://localhost:8082");
    private final RestTemplate http = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void assumeRuleEnabled() throws Exception {
        final HttpHeaders headers = new HttpHeaders();
        headers.set("CJSCPPUID", "test-user");

        final ResponseEntity<String> response = http.exchange(
                baseUrl + "/api/validation/rules/" + RULE_ID,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        final boolean enabled = mapper.readTree(response.getBody()).get("enabled").asBoolean();
        assumeTrue(enabled, RULE_ID + " is disabled in this environment; skipping rather than "
                + "toggling it from this suite.");
    }

    /**
     * AC1: a custodial result recorded against an offence whose reference-data custodial
     * indicator is N must produce one non-blocking offence-level warning.
     */
    @Test
    void custodialResult_onNonImprisonableOffence_shouldRaiseWarning() throws Exception {
        final JsonNode json = postValidate(singleOffenceRequest("live-nonimprisonable-n", CUSTODIAL_SHORT_CODE));

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(json.get(ERRORS).get(VALIDATION_ISSUES)).isEmpty();
        final JsonNode warning = findByRuleId(json.get(WARNINGS));
        assertThat(warning).isNotNull();
        assertThat(warning.get("severity").asText()).isEqualTo("WARNING");
        assertThat(warning.get("affectedOffences")).hasSize(1);
        assertThat(warning.get("affectedOffences").get(0).get("offenceId").asText()).isEqualTo("off1");
        assertThat(warning.get("affectedOffences").get(0).get("message").asText())
                .isEqualToIgnoringWhitespace(EXPECTED_MESSAGE);
    }

    /**
     * A custodial result on an imprisonable offence (custodial indicator Y) must not warn.
     */
    @Test
    void custodialResult_onImprisonableOffence_shouldNotRaiseWarning() throws Exception {
        final JsonNode json = postValidate(singleOffenceRequest("live-nonimprisonable-y", CUSTODIAL_SHORT_CODE));

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(ruleIdsOf(json.get(WARNINGS))).doesNotContain(RULE_ID);
        assertThat(rulesEvaluated(json)).contains(RULE_ID);
    }

    /**
     * A non-custodial result (fine) on a non-imprisonable offence must not warn: the rule only
     * applies to custodial results.
     */
    @Test
    void nonCustodialResult_onNonImprisonableOffence_shouldNotRaiseWarning() throws Exception {
        final JsonNode json = postValidate(singleOffenceRequest("live-nonimprisonable-n", "FO"));

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(ruleIdsOf(json.get(WARNINGS))).doesNotContain(RULE_ID);
    }

    /**
     * Fail-open: when the reference-data lookup returns 500 the offence is treated as
     * imprisonable, so no warning is raised and the request still succeeds.
     */
    @Test
    void refDataServerError_shouldNotRaiseWarning() throws Exception {
        final JsonNode json = postValidate(
                singleOffenceRequest("live-nonimprisonable-fail-open", CUSTODIAL_SHORT_CODE));

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(ruleIdsOf(json.get(WARNINGS))).doesNotContain(RULE_ID);
        assertThat(rulesEvaluated(json)).contains(RULE_ID);
    }

    private static String singleOffenceRequest(final String offenceCode, final String shortCode) {
        return """
                {
                  "hearingId": "h-sent011",
                  "hearingDay": "2026-03-11",
                  "courtType": "MAGISTRATES",
                  "resultLines": [
                    {"resultLineId": "rl1", "shortCode": "%s", "label": "%s label",
                     "defendantId": "d1", "offenceId": "off1"}
                  ],
                  "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                  "offences": [
                    {"offenceId": "off1", "defendantId": "d1", "offenceCode": "%s",
                     "offenceTitle": "Test offence", "orderIndex": 1, "caseUrn": "32AH9105826"}
                  ]
                }
                """.formatted(shortCode, shortCode, offenceCode);
    }

    private static JsonNode findByRuleId(final JsonNode issues) {
        JsonNode match = null;
        for (final JsonNode issue : issues) {
            if (match == null && RULE_ID.equals(issue.get(RULE_ID_FIELD).asText())) {
                match = issue;
            }
        }
        return match;
    }

    private static List<String> ruleIdsOf(final JsonNode issues) {
        final List<String> ids = new ArrayList<>();
        issues.forEach(n -> ids.add(n.get(RULE_ID_FIELD).asText()));
        return ids;
    }

    private List<String> rulesEvaluated(final JsonNode json) {
        final List<String> ids = new ArrayList<>();
        json.get(RULES_EVALUATED).forEach(n -> ids.add(n.asText()));
        return ids;
    }

    private JsonNode postValidate(final String body) throws Exception {
        final HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("CJSCPPUID", "test-user");

        final ResponseEntity<String> response = http.exchange(
                baseUrl + "/api/validation/validate",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return mapper.readTree(response.getBody());
    }
}
