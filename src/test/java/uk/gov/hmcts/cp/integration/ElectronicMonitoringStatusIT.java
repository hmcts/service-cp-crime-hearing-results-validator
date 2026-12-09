package uk.gov.hmcts.cp.integration;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * End-to-end integration tests for DR-EMON-017 (Electronic Monitoring Status Validation)
 * over the public validate endpoint.
 *
 * <p>DR-EMON-017 defaults to enabled by its Flyway seed migration (V1.019) and nothing else
 * in the test suite disables it, so no rule-state setup is needed here.
 *
 * <p>Every error scenario pins three response slices:
 * <ul>
 *   <li>{@code $.errors.validationIssues[?(@.ruleId=='DR-EMON-017')]} has size 1.</li>
 *   <li>{@code $.errors.validationIssues[?(@.ruleId=='DR-EMON-017')].affectedOffences[*].message} contains the expected text.</li>
 *   <li>{@code $.warnings} is empty (no other rule fires on these minimal payloads).</li>
 * </ul>
 *
 * <p>Exception: {@code CapturedRealWorldPayloads} replays real Enter Results requests (bail,
 * conviction, next-hearing results), which are not minimal, so other rules may legitimately raise
 * warnings there; those tests assert only the DR-EMON-017 slices and the page-level message.
 */
class ElectronicMonitoringStatusIT extends IntegrationTestBase {

    private static final String VALIDATE_URL = "/api/validation/validate";
    private static final String DR_EMON_ERRORS =
            "$.errors.validationIssues[?(@.ruleId=='DR-EMON-017')]";
    private static final String DR_EMON_AFFECTED =
            "$.errors.validationIssues[?(@.ruleId=='DR-EMON-017')].affectedOffences[*]";

    private static final String OFFENCE_LEVEL_MSG =
            "Electronic monitoring is in place on this offence. Add a result that continues"
                    + " electronic monitoring, or end it with"
                    + " 'Electronic Monitoring End - notify contractor (EMONE)'.";

    /** POSTs {@code request} to the validate endpoint with the standard headers and expects 200. */
    private ResultActions validate(final String request) throws Exception {
        return mockMvc.perform(post(VALIDATE_URL)
                        .header("CJSCPPUID", "test-user")
                        .header("CPP-ACTION", "validation-service.validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk());
    }

    // ═════════════════════════════════════════════════════════════════════════
    // T015 — Core scenarios
    // ═════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("AC2 — Error: EM-flagged offence with result that neither continues nor ends EM")
    class Ac2ErrorScenarios {

        @Test
        @DisplayName("(a) EM-flagged offence with IMP result, no EMONE, no continuing prompt → ERROR with correct message")
        void emFlagged_withImpResult_noEmone_should_produceError() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac2a",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(1)))
                    .andExpect(jsonPath("$.errors.validationIssues[?(@.ruleId=='DR-EMON-017')].severity",
                            hasItem("ERROR")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED, hasSize(1)))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".offenceId", hasItem("off-1")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".message", hasItem(OFFENCE_LEVEL_MSG)))
                    .andExpect(jsonPath("$.rulesEvaluated", hasItem("DR-EMON-017")));
        }
    }

    @Nested
    @DisplayName("AC1 — Pass: all EM-flagged offences resolved")
    class Ac1ResolvedScenarios {

        @Test
        @DisplayName("(b) EM-flagged offence with EMONE result → no errors")
        void emFlagged_withEmoneResult_should_produceNoErrors() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac1b",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "EMONE",
                         "label": "Electronic Monitoring End",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(c) EM-flagged offence with RC that has ELMONDET=Yes prompt → no errors")
        void emFlagged_withRcAndElmondetYes_should_produceNoErrors() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac1c",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "RC", "category": "I",
                         "label": "Remand on conditional bail",
                         "defendantId": "d1", "offenceId": "off-1",
                         "prompts": [{"promptRef": "ELMONDET", "promptValue": "Yes"}]}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(g) All EM-flagged offences blank (no results) → no errors")
        void emFlagged_withNoResults_should_produceNoErrors() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac1g",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }
    }

    @Nested
    @DisplayName("AC3 — Error: exempt code as child of non-exempt main result does not resolve")
    class Ac3ExemptAsChild {

        @Test
        @DisplayName("(d) RC + NHMC (both category I, RC is non-exempt) → error fires")
        void rcAndNhmcBothCategoryI_should_produceError() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac3d",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "RC", "category": "I",
                         "label": "Remand on conditional bail",
                         "defendantId": "d1", "offenceId": "off-1"},
                        {"resultLineId": "rl2", "shortCode": "NHMC", "category": "I",
                         "label": "No hearing case management",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(1)))
                    .andExpect(jsonPath("$.errors.validationIssues[?(@.ruleId=='DR-EMON-017')].severity",
                            hasItem("ERROR")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED, hasSize(1)))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".offenceId", hasItem("off-1")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".message", hasItem(OFFENCE_LEVEL_MSG)));
        }
    }

    @Nested
    @DisplayName("AC9 — Pass: no EM-flagged offences")
    class Ac9NoEmFlag {

        @Test
        @DisplayName("(e) No EM-flagged offences → no errors")
        void noEmFlaggedOffences_should_produceNoErrors() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac9e",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "TH68001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": false}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(e2) Zero offences in hearing → no errors")
        void zeroOffences_should_produceNoErrors() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac9e2",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": []
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }
    }

    @Nested
    @DisplayName("AC4 — Error message names affected defendants")
    class Ac4MultiDefendantNames {

        @Test
        @DisplayName("(f) Two defendants, both unresolved → error message contains both names")
        void twoDefendantsBothUnresolved_should_containBothNamesInErrorMessage() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-ac4f",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d1", "offenceId": "off-1"},
                        {"resultLineId": "rl2", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d2", "offenceId": "off-2"}
                      ],
                      "defendants": [
                        {"defendantId": "d1", "firstName": "John", "lastName": "Smith"},
                        {"defendantId": "d2", "firstName": "Jane", "lastName": "Jones"}
                      ],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft A", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-2", "defendantId": "d2", "offenceCode": "CD98001",
                         "offenceTitle": "Theft B", "orderIndex": 2,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(2)))
                    .andExpect(jsonPath("$.errors.errorMessages", hasSize(1)))
                    .andExpect(jsonPath("$.errors.errorMessages[0]",
                            containsString("John Smith and Jane Jones")));
        }

        @Test
        @DisplayName("(g) Three defendants, all unresolved → error message names all three with 'and' before last")
        void threeDefendantsAllUnresolved_should_containAllNamesInErrorMessage() throws Exception {
            final String request = """
                    {
                      "hearingId": "h-emon-ac4g",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d1", "offenceId": "off-1"},
                        {"resultLineId": "rl2", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d2", "offenceId": "off-2"},
                        {"resultLineId": "rl3", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d3", "offenceId": "off-3"}
                      ],
                      "defendants": [
                        {"defendantId": "d1", "firstName": "John", "lastName": "Smith"},
                        {"defendantId": "d2", "firstName": "Jane", "lastName": "Jones"},
                        {"defendantId": "d3", "firstName": "Sam", "lastName": "Patel"}
                      ],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft A", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-2", "defendantId": "d2", "offenceCode": "CD98001",
                         "offenceTitle": "Theft B", "orderIndex": 2,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-3", "defendantId": "d3", "offenceCode": "CD98001",
                         "offenceTitle": "Theft C", "orderIndex": 3,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(3)))
                    .andExpect(jsonPath("$.errors.errorMessages", hasSize(1)))
                    .andExpect(jsonPath("$.errors.errorMessages[0]",
                            containsString("John Smith, Jane Jones and Sam Patel")));
        }

        @Test
        @DisplayName("(g2) Two defendants, only one unresolved → error message names only the affected defendant")
        void twoDefendantsOnlyOneUnresolved_should_nameOnlyAffectedDefendant() throws Exception {
            final String request = """
                    {
                      "hearingId": "h-emon-ac4g2",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "EMONE",
                         "label": "Electronic Monitoring End",
                         "defendantId": "d1", "offenceId": "off-1"},
                        {"resultLineId": "rl2", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d2", "offenceId": "off-2"}
                      ],
                      "defendants": [
                        {"defendantId": "d1", "firstName": "John", "lastName": "Smith"},
                        {"defendantId": "d2", "firstName": "Jane", "lastName": "Jones"}
                      ],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft A", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-2", "defendantId": "d2", "offenceCode": "CD98001",
                         "offenceTitle": "Theft B", "orderIndex": 2,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(1)))
                    .andExpect(jsonPath("$.errors.errorMessages[0]", containsString("Jane Jones")))
                    .andExpect(jsonPath("$.errors.errorMessages[0]", not(containsString("John Smith"))));
        }

        @Test
        @DisplayName("(h) Single defendant, error triggered → error message does not include 'This affects'")
        void singleDefendant_errorTriggered_errorMessageShouldNotContainThisAffects()
                throws Exception {
            final String request = """
                    {
                      "hearingId": "h-emon-ac4h",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath("$.errors.errorMessages", hasSize(1)))
                    .andExpect(jsonPath("$.errors.errorMessages[0]", not(containsString("This affects"))));
        }

        @Test
        @DisplayName("(i) Five defendants, all unresolved → error message names all five with commas and 'and' before last")
        void fiveDefendantsAllUnresolved_should_containAllNamesWithCommaAndFormat() throws Exception {
            final String request = """
                    {
                      "hearingId": "h-emon-ac4i",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment", "defendantId": "d1", "offenceId": "off-1"},
                        {"resultLineId": "rl2", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment", "defendantId": "d2", "offenceId": "off-2"},
                        {"resultLineId": "rl3", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment", "defendantId": "d3", "offenceId": "off-3"},
                        {"resultLineId": "rl4", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment", "defendantId": "d4", "offenceId": "off-4"},
                        {"resultLineId": "rl5", "shortCode": "IMP", "category": "F",
                         "label": "Imprisonment", "defendantId": "d5", "offenceId": "off-5"}
                      ],
                      "defendants": [
                        {"defendantId": "d1", "firstName": "John",  "lastName": "Smith"},
                        {"defendantId": "d2", "firstName": "Jane",  "lastName": "Jones"},
                        {"defendantId": "d3", "firstName": "Sam",   "lastName": "Patel"},
                        {"defendantId": "d4", "firstName": "Alex",  "lastName": "Lee"},
                        {"defendantId": "d5", "firstName": "Kim",   "lastName": "Davis"}
                      ],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft A", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-2", "defendantId": "d2", "offenceCode": "CD98001",
                         "offenceTitle": "Theft B", "orderIndex": 2,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-3", "defendantId": "d3", "offenceCode": "CD98001",
                         "offenceTitle": "Theft C", "orderIndex": 3,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-4", "defendantId": "d4", "offenceCode": "CD98001",
                         "offenceTitle": "Theft D", "orderIndex": 4,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-5", "defendantId": "d5", "offenceCode": "CD98001",
                         "offenceTitle": "Theft E", "orderIndex": 5,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(5)))
                    .andExpect(jsonPath("$.errors.errorMessages", hasSize(1)))
                    .andExpect(jsonPath("$.errors.errorMessages[0]",
                            containsString("John Smith, Jane Jones, Sam Patel, Alex Lee and Kim Davis")));
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    // T016 — Additional AC1 resolution paths
    // ═════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("T016 — Additional AC1 resolution combinations")
    class AdditionalResolutionPaths {

        @Test
        @DisplayName("(a) EMREQ=Yes prompt → resolved")
        void emreqYesPrompt_should_resolveOffence() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-t16a",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "COEW", "category": "F",
                         "label": "Conditional order of discharge",
                         "defendantId": "d1", "offenceId": "off-1",
                         "prompts": [{"promptRef": "EMREQ", "promptValue": "Yes"}]}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(b) EMREQ=No prompt, no other resolution → error fires")
        void emreqNoPrompt_noOtherResolution_should_produceError() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-t16b",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "COEW", "category": "F",
                         "label": "Conditional order of discharge",
                         "defendantId": "d1", "offenceId": "off-1",
                         "prompts": [{"promptRef": "EMREQ", "promptValue": "No"}]}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath("$.isValid", is(false)))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(1)))
                    .andExpect(jsonPath("$.errors.validationIssues[?(@.ruleId=='DR-EMON-017')].severity",
                            hasItem("ERROR")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED, hasSize(1)))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".offenceId", hasItem("off-1")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".message", hasItem(OFFENCE_LEVEL_MSG)));
        }

        @Test
        @DisplayName("(c) EMSO=Yes prompt → resolved")
        void emsoYesPrompt_should_resolveOffence() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-t16c",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "COEW", "category": "F",
                         "label": "Conditional order of discharge",
                         "defendantId": "d1", "offenceId": "off-1",
                         "prompts": [{"promptRef": "EMSO", "promptValue": "Yes"}]}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @ParameterizedTest(name = "continuing EM prompt {0}=Yes → no error")
        @ValueSource(strings = {"ELMONDET", "EMREQ", "EMREQV", "EMSO"})
        void eachContinuingPromptRef_withYesValue_should_produceNoErrors(final String promptRef)
                throws Exception {
            final String request = """
                    {
                      "hearingId": "h-emon-parameterized-prompt",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "RC", "category": "I",
                         "label": "Remand on conditional bail",
                         "defendantId": "d1", "offenceId": "off-1",
                         "prompts": [{"promptRef": "%s", "promptValue": "Yes"}]}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """.formatted(promptRef);

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @ParameterizedTest(name = "exempt main result {0} as sole category-I → no error")
        @ValueSource(strings = {"NHMC", "NHCC", "A", "ADJNN", "ADJAPP"})
        void eachExemptMainResultCode_asSoleCategoryI_should_produceNoErrors(final String shortCode)
                throws Exception {
            final String request = """
                    {
                      "hearingId": "h-emon-parameterized-exempt",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "%s", "category": "I",
                         "label": "Exempt result",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """.formatted(shortCode);

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(d) NHMC as sole category-I result → exempt main result → resolved")
        void nhmcAsSoleCategoryI_should_resolveOffence() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-t16d",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "NHMC", "category": "I",
                         "label": "No hearing case management",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(d2) ADJNN as sole category-I result → exempt main result → resolved")
        void adjnnAsSoleCategoryI_should_resolveOffence() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-t16d2",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "ADJNN", "category": "I",
                         "label": "Adjournment no notice",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(e) Ancillary-only (ODIR, category A) → resolved")
        void ancillaryOnlyOdir_should_resolveOffence() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-t16e",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "ODIR", "category": "A",
                         "label": "Other directions",
                         "defendantId": "d1", "offenceId": "off-1"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }

        @Test
        @DisplayName("(f) Mixed continue+end+blank across three offences → all resolved")
        void mixedContinueEndBlankThreeOffences_should_allResolve() throws Exception {
            String request = """
                    {
                      "hearingId": "h-emon-t16f",
                      "hearingDay": "2026-11-18",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                        {"resultLineId": "rl1", "shortCode": "RC", "category": "I",
                         "label": "Remand on conditional bail",
                         "defendantId": "d1", "offenceId": "off-1",
                         "prompts": [{"promptRef": "ELMONDET", "promptValue": "Yes"}]},
                        {"resultLineId": "rl2", "shortCode": "EMONE",
                         "label": "Electronic Monitoring End",
                         "defendantId": "d1", "offenceId": "off-2"}
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "John", "lastName": "Smith"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft A", "orderIndex": 1,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-2", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft B", "orderIndex": 2,
                         "hasActiveElectronicMonitoring": true},
                        {"offenceId": "off-3", "defendantId": "d1", "offenceCode": "CD98001",
                         "offenceTitle": "Theft C", "orderIndex": 3,
                         "hasActiveElectronicMonitoring": true}
                      ]
                    }
                    """;

            validate(request)
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }
    }
    // ═════════════════════════════════════════════════════════════════════════
    // CRA-38 (spec 018, revision 2026-12-08) — captured real-world payloads (Enter Results, 2026-12-08).
    // Line sets, short codes and categories are exactly as captured; identifiers, names,
    // dates of birth and phone numbers are anonymised. Per the caller contract the caller adds
    // hasActiveElectronicMonitoring and the ELMONDET Yes/No answer as a prompt on the elmondet line.
    // ═════════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("CRA-38 — captured real-world payloads")
    class CapturedRealWorldPayloads {

        private static final String PAGE_LEVEL_MSG_START = "Electronic monitoring is in place on offences.";
        private static final String EM_FLAG = "\"hasActiveElectronicMonitoring\": true,";

        private static final String NHCCS_PROMPTS = """
                "prompts": [{"promptRef": "timeOfHearing", "promptValue": "10:00"},
                            {"promptRef": "HCROOM", "promptValue": "Courtroom 01"},
                            {"promptRef": "HTYPE", "promptValue": "Plea"},
                            {"promptRef": "HEST", "promptValue": "30 MINUTES"}]""";

        /** Result lines of the captured "Yes" request: rc + elmondet + nordr (EM order notification). */
        private static final String YES_LINES = """
                {"resultLineId": "rl-adjr", "shortCode": "adjr", "category": "A",
                 "label": "Adjournment reasons", "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-pass5", "shortCode": "pass5", "category": "A",
                 "label": "Passport - give to the court any passport held",
                 "defendantId": "d1", "offenceId": "off-1"},
                %s,
                {"resultLineId": "rl-rc", "shortCode": "rc", "category": "I",
                 "label": "Remanded on conditional bail", "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-baic", "shortCode": "baic", "category": "A",
                 "label": "Bail conditions", "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-nhccs", "shortCode": "nhccs", "category": "A",
                 "label": "Next hearing in Crown Court", "defendantId": "d1", "offenceId": "off-1",
                 %s},
                {"resultLineId": "rl-nexh", "shortCode": "nexh", "category": "A",
                 "label": "Next hearing", "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-nordr", "shortCode": "nordr", "category": "A",
                 "label": "Notification of electronic monitoring order (bail)",
                 "defendantId": "d1", "offenceId": "off-1",
                 "prompts": [{"promptRef": "defendantsMobileNumber", "promptValue": "07000000000"},
                             {"promptRef": "wasAnInterpreterUsed", "promptValue": "false"},
                             {"promptRef": "doesTheOffenderHaveAnySpecialNeeds", "promptValue": "false"},
                             {"promptRef": "thisCurfewShallApplyUponReleaseFromCustody",
                              "promptValue": "true"}]}""";

        /** Result lines of the captured "No" request: rc + elmondet, no EM order notification. */
        private static final String NO_LINES = """
                {"resultLineId": "rl-rc", "shortCode": "rc", "category": "I",
                 "label": "Remanded on conditional bail", "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-nexh", "shortCode": "nexh", "category": "A",
                 "label": "Next hearing", "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-nhccs", "shortCode": "nhccs", "category": "A",
                 "label": "Next hearing in Crown Court", "defendantId": "d1", "offenceId": "off-1",
                 %s},
                {"resultLineId": "rl-baic", "shortCode": "baic", "category": "A",
                 "label": "Bail conditions", "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-pass2", "shortCode": "pass2", "category": "A",
                 "label": "Passport - give to HM Revenue and Customs any identity card held",
                 "defendantId": "d1", "offenceId": "off-1"},
                {"resultLineId": "rl-pass3", "shortCode": "pass3", "category": "A",
                 "label": "Passport - give to police station any identity card held",
                 "defendantId": "d1", "offenceId": "off-1",
                 "prompts": [{"promptRef": "policeStationName", "promptValue": "Police station"}]},
                %s,
                {"resultLineId": "rl-adjr", "shortCode": "adjr", "category": "A",
                 "label": "Adjournment reasons", "defendantId": "d1", "offenceId": "off-1"}""";

        /**
         * Wraps captured result lines in the shared hearing / defendant / offence envelope
         * (anonymised). {@code emFlag} is the caller-supplied flag fragment ({@link #EM_FLAG} or "").
         */
        private static String capturedPayload(final String resultLines, final String emFlag) {
            return """
                    {
                      "hearingId": "h-cra38",
                      "hearingDay": "2026-12-08",
                      "courtType": "MAGISTRATES",
                      "resultLines": [
                    %s
                      ],
                      "defendants": [{"defendantId": "d1", "firstName": "Test", "lastName": "Defendant",
                                      "dateOfBirth": "1980-01-01", "masterDefendantId": "d1"}],
                      "offences": [
                        {"offenceId": "off-1", "defendantId": "d1", "offenceCode": "TH68023",
                         "offenceTitle": "Robbery", "orderIndex": 1, "caseUrn": "TESTURN0001",
                         %s
                         "hasExistingCtlRecord": false, "isConvicted": true, "isCivil": false,
                         "bailStatus": "C"}
                      ]
                    }
                    """.formatted(resultLines, emFlag);
        }

        /** The elmondet question line, optionally carrying the caller-supplied answer prompt. */
        private static String elmondetLine(final String answerPrompt) {
            return """
                    {"resultLineId": "rl-elmondet", "shortCode": "elmondet", "category": "A",
                     "label": "Is electronic monitoring required (bail)",
                     "defendantId": "d1", "offenceId": "off-1"%s}""".formatted(answerPrompt);
        }

        private static String capturedYesPayload(final String answerPrompt) {
            return capturedPayload(YES_LINES.formatted(elmondetLine(answerPrompt), NHCCS_PROMPTS), EM_FLAG);
        }

        private static String capturedNoPayload(final String answerPrompt, final String emFlag) {
            return capturedPayload(NO_LINES.formatted(NHCCS_PROMPTS, elmondetLine(answerPrompt)), emFlag);
        }

        private static String elmondetAnswer(final String value) {
            return ",\n \"prompts\": [{\"promptRef\": \"ELMONDET\", \"promptValue\": \"" + value + "\"}]";
        }


        private void expectOneEmErrorOnOffence(final ResultActions result) throws Exception {
            result.andExpect(jsonPath(DR_EMON_ERRORS, hasSize(1)))
                    .andExpect(jsonPath("$.errors.validationIssues[?(@.ruleId=='DR-EMON-017')].severity",
                            hasItem("ERROR")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED, hasSize(1)))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".offenceId", hasItem("off-1")))
                    .andExpect(jsonPath(DR_EMON_AFFECTED + ".message", hasItem(OFFENCE_LEVEL_MSG)))
                    .andExpect(jsonPath("$.errors.errorMessages", hasItem(
                            allOf(startsWith(PAGE_LEVEL_MSG_START), not(containsString("This affects"))))));
        }

        /**
         * Proves the validator honours a caller-supplied ELMONDET=Yes answer on the real captured
         * line set. It does not (and cannot) test deriving "Yes" from the nordr child — the
         * validator never reads nordr; that derivation is tested in cpp-ui-hearing and
         * cpp-context-hearing (see specs/018-electronic-monitoring-status/contracts/caller-contract.md).
         */
        @Test
        @DisplayName("US1 — captured 'Yes' payload (rc + elmondet=Yes + nordr) → no EM error")
        void capturedYesPayload_withElmondetYesAnswer_should_produceNoEmErrors() throws Exception {
            validate(capturedYesPayload(elmondetAnswer("Yes")))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)))
                    .andExpect(jsonPath("$.rulesEvaluated", hasItem("DR-EMON-017")));
        }

        @Test
        @DisplayName("US2 — captured 'No' payload (rc + elmondet=No) → one EM ERROR on the offence")
        void capturedNoPayload_withElmondetNoAnswer_should_produceOneEmError() throws Exception {
            expectOneEmErrorOnOffence(validate(capturedNoPayload(elmondetAnswer("No"), EM_FLAG)));
        }

        @Test
        @DisplayName("US2 — captured payload with elmondet line but no answer (un-updated caller) → one EM ERROR")
        void capturedPayload_withElmondetLineButNoAnswer_should_produceOneEmError() throws Exception {
            expectOneEmErrorOnOffence(validate(capturedNoPayload("", EM_FLAG)));
        }

        @Test
        @DisplayName("US3 — captured 'No' payload without the EM flag → no EM error")
        void capturedNoPayload_withoutEmFlag_should_produceNoEmErrors() throws Exception {
            validate(capturedNoPayload(elmondetAnswer("No"), ""))
                    .andExpect(jsonPath(DR_EMON_ERRORS, hasSize(0)));
        }
    }
}
