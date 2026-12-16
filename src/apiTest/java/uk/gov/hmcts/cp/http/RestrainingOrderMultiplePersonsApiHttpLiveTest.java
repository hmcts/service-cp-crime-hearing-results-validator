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
 * Live HTTP coverage for DR-RESTRAO-010 (restraining order naming more than one protected person)
 * against a running service instance.
 *
 * <p>Per-rule live test classes must not toggle rule state, so {@link #assumeRuleEnabled()} reads
 * the live enabled flag and skips the suite when the rule is off.
 *
 * <p>Acceptance criteria covered:
 * <ul>
 *   <li>AC1 — a RESTRAO result whose protected person's name contains a separator for more than
 *       one person → offence-level WARNING that does not block sharing</li>
 *   <li>Bypass — a single protected person's name → no warning</li>
 *   <li>Scoping — with two RESTRAO offences, only the breaching offence is warned</li>
 * </ul>
 */
class RestrainingOrderMultiplePersonsApiHttpLiveTest {

    private static final String IS_VALID = "isValid";
    private static final String ERRORS = "errors";
    private static final String VALIDATION_ISSUES = "validationIssues";
    private static final String WARNINGS = "warnings";
    private static final String RULES_EVALUATED = "rulesEvaluated";
    private static final String RULE_ID_FIELD = "ruleId";
    private static final String AFFECTED_OFFENCES = "affectedOffences";
    private static final String RULE_ID = "DR-RESTRAO-010";

    private static final String EXPECTED_MESSAGE =
            "A restraining order result can only include one protected person's "
                    + "details. Add a separate restraining order result for each protected person.";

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
     * AC1: an ampersand in the protected person's name means more than one person, so the rule
     * must raise one offence-level warning that does not block sharing.
     */
    @Test
    void multiplePersonsInProtectedPersonName_shouldRaiseWarning() throws Exception {
        final String body = """
                {
                  "hearingId": "h-restrao-1",
                  "hearingDay": "2026-05-06",
                  "courtType": "MAGISTRATES",
                  "resultLines": [
                    {"resultLineId": "rl1", "shortCode": "RESTRAO", "label": "Restraining order",
                     "defendantId": "d1", "offenceId": "off1",
                     "prompts": [{"promptRef": "protectedPersonsName", "promptValue": "John Smith & Jane Smith"}]}
                  ],
                  "defendants": [{"defendantId": "d1", "firstName": "Alex", "lastName": "Jones"}],
                  "offences": [
                    {"offenceId": "off1", "defendantId": "d1", "offenceCode": "TH68001",
                     "offenceTitle": "Restraining order offence", "orderIndex": 1, "caseUrn": "32AH9105826"}
                  ]
                }
                """;

        final JsonNode json = postValidate(body);

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(json.get(ERRORS).get(VALIDATION_ISSUES)).isEmpty();
        final JsonNode warning = findByRuleId(json.get(WARNINGS));
        assertThat(warning).isNotNull();
        assertThat(warning.get("severity").asText()).isEqualTo("WARNING");
        assertThat(warning.get(AFFECTED_OFFENCES)).hasSize(1);
        assertThat(warning.get(AFFECTED_OFFENCES).get(0).get("offenceId").asText()).isEqualTo("off1");
        assertThat(warning.get(AFFECTED_OFFENCES).get(0).get("message").asText())
                .isEqualToIgnoringWhitespace(EXPECTED_MESSAGE);
    }

    /**
     * A single protected person's name must not raise a warning.
     */
    @Test
    void singleProtectedPerson_shouldNotRaiseWarning() throws Exception {
        final String body = """
                {
                  "hearingId": "h-restrao-2",
                  "hearingDay": "2026-05-06",
                  "courtType": "MAGISTRATES",
                  "resultLines": [
                    {"resultLineId": "rl1", "shortCode": "RESTRAO", "label": "Restraining order",
                     "defendantId": "d1", "offenceId": "off1",
                     "prompts": [{"promptRef": "protectedPersonsName", "promptValue": "Jane Smith"}]}
                  ],
                  "defendants": [{"defendantId": "d1", "firstName": "Alex", "lastName": "Jones"}],
                  "offences": [
                    {"offenceId": "off1", "defendantId": "d1", "offenceCode": "TH68001",
                     "offenceTitle": "Restraining order offence", "orderIndex": 1, "caseUrn": "32AH9105826"}
                  ]
                }
                """;

        final JsonNode json = postValidate(body);

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        assertThat(findByRuleId(json.get(WARNINGS))).isNull();
        assertThat(rulesEvaluated(json)).contains(RULE_ID);
    }

    /**
     * With two RESTRAO offences where only one names more than one person, the warning must be
     * scoped to the breaching offence only.
     */
    @Test
    void twoRestraoOffences_oneBreaching_shouldWarnOnBreachingOffenceOnly() throws Exception {
        final String body = """
                {
                  "hearingId": "h-restrao-3",
                  "hearingDay": "2026-05-06",
                  "courtType": "MAGISTRATES",
                  "resultLines": [
                    {"resultLineId": "rl1", "shortCode": "RESTRAO", "label": "Restraining order",
                     "defendantId": "d1", "offenceId": "off1",
                     "prompts": [{"promptRef": "protectedPersonsName", "promptValue": "John Smith, Jane Smith"}]},
                    {"resultLineId": "rl2", "shortCode": "RESTRAO", "label": "Restraining order",
                     "defendantId": "d1", "offenceId": "off2",
                     "prompts": [{"promptRef": "protectedPersonsName", "promptValue": "Jane Smith"}]}
                  ],
                  "defendants": [{"defendantId": "d1", "firstName": "Alex", "lastName": "Jones"}],
                  "offences": [
                    {"offenceId": "off1", "defendantId": "d1", "offenceCode": "TH68001",
                     "offenceTitle": "Restraining order offence 1", "orderIndex": 1, "caseUrn": "32AH9105826"},
                    {"offenceId": "off2", "defendantId": "d1", "offenceCode": "TH68001",
                     "offenceTitle": "Restraining order offence 2", "orderIndex": 2, "caseUrn": "32AH9105826"}
                  ]
                }
                """;

        final JsonNode json = postValidate(body);

        assertThat(json.get(IS_VALID).asBoolean()).isTrue();
        final JsonNode warning = findByRuleId(json.get(WARNINGS));
        assertThat(warning).isNotNull();
        assertThat(warning.get(AFFECTED_OFFENCES)).hasSize(1);
        assertThat(warning.get(AFFECTED_OFFENCES).get(0).get("offenceId").asText()).isEqualTo("off1");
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
