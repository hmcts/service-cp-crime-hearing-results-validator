package uk.gov.hmcts.cp.services.rules.cel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.cp.openapi.model.DefendantDto;
import uk.gov.hmcts.cp.openapi.model.DraftValidationRequest;
import uk.gov.hmcts.cp.openapi.model.OffenceDto;
import uk.gov.hmcts.cp.openapi.model.ResultLineDto;

/**
 * Unit tests for {@link DomesticViolenceFodaPreprocessor} (DR-DV-018, CRA-383).
 *
 * <p>Config mirrors {@code rules/DR-DV-018.yaml}. Counts are asserted in the order
 * {@code dvMarkerCount, offenceCount, finalOffenceCount, substantiveFinalOffenceCount, fodaCount}.
 */
class DomesticViolenceFodaPreprocessorTest {

    static final List<String> EXCLUDED_CODES = List.of(
            "WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE",
            "ERR", "ERRF", "DHD", "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH",
            "RESTRAO", "STAYP", "RBBH", "SOCOR", "PDW", "RBBO", "DNULL");

    private static final PreprocessingDefinition CONFIG = PreprocessingDefinition.builder()
            .type(DomesticViolenceFodaPreprocessor.QUALIFIER)
            .caseMarkerCodes(List.of("DV"))
            .suppressingShortCodes(List.of("FODA"))
            .excludedFinalShortCodes(EXCLUDED_CODES)
            .build();

    private static final String DEF_1 = "def-1";
    private static final String CASE_1 = "32DN1111111";
    private static final String CASE_2 = "32DN2222222";
    private static final List<String> DV = List.of("DV");

    private final DomesticViolenceFodaPreprocessor preprocessor = new DomesticViolenceFodaPreprocessor();

    // ── fixture helpers ───────────────────────────────────────────────────────

    static OffenceDto offence(final String offenceId, final String defendantId, final String caseUrn,
                              final Integer orderIndex, final List<String> caseMarkers) {
        return OffenceDto.builder()
                .offenceId(offenceId)
                .defendantId(defendantId)
                .offenceCode("TH68001")
                .offenceTitle("Theft from the person")
                .orderIndex(orderIndex)
                .caseUrn(caseUrn)
                .isConvicted(true)
                .caseMarkers(caseMarkers)
                .build();
    }

    static ResultLineDto line(final String offenceId, final String defendantId, final String shortCode,
                              final ResultLineDto.CategoryEnum category) {
        return ResultLineDto.builder()
                .resultLineId("rl-" + offenceId + "-" + shortCode)
                .shortCode(shortCode)
                .label(shortCode)
                .defendantId(defendantId)
                .offenceId(offenceId)
                .category(category)
                .build();
    }

    static ResultLineDto finalLine(final String offenceId, final String shortCode) {
        return line(offenceId, DEF_1, shortCode, ResultLineDto.CategoryEnum.F);
    }

    static DefendantDto defendant(final String defendantId, final String first, final String last,
                                  final String masterDefendantId) {
        return DefendantDto.builder()
                .defendantId(defendantId)
                .firstName(first)
                .lastName(last)
                .masterDefendantId(masterDefendantId)
                .build();
    }

    static DraftValidationRequest request(final List<DefendantDto> defendants,
                                          final List<OffenceDto> offences,
                                          final List<ResultLineDto> lines) {
        return DraftValidationRequest.builder()
                .hearingId("h-dv")
                .courtType(DraftValidationRequest.CourtTypeEnum.MAGISTRATES)
                .defendants(defendants)
                .offences(offences)
                .resultLines(lines)
                .build();
    }

    static DraftValidationRequest singleDefendant(final List<OffenceDto> offences,
                                                  final ResultLineDto... lines) {
        return request(List.of(defendant(DEF_1, "Alex", "Smith", null)), offences,
                new ArrayList<>(Arrays.asList(lines)));
    }

    private Map<String, DomesticViolenceFodaContext> run(final DraftValidationRequest request) {
        return preprocessor.preprocess(request, CONFIG);
    }

    /** Every built context is a DV-marked group, so {@code dvMarkerCount} is always 1 (FR-013). */
    private static void assertCounts(final DomesticViolenceFodaContext ctx, final long offences,
                                     final long finals, final long substantive, final long foda) {
        assertThat(List.of(ctx.dvMarkerCount(), ctx.offenceCount(), ctx.finalOffenceCount(),
                ctx.substantiveFinalOffenceCount(), ctx.fodaCount()))
                .containsExactly(1L, offences, finals, substantive, foda);
    }

    private static String key(final String defendantId, final String caseUrn) {
        return defendantId + "|" + caseUrn;
    }

    // ── US1 ───────────────────────────────────────────────────────────────────

    @Test
    void type_default_should_return_qualifier() {
        assertThat(preprocessor.type()).isEqualTo("dv-marker-foda-missing");
    }

    @Nested
    @DisplayName("AC1 – single substantive final result on a DV case without FODA")
    class Ac1WarningShown {

        @Test
        void preprocess_singleSubstantiveFinal_should_produce_qualifying_context() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO")));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            final DomesticViolenceFodaContext ctx = result.get(key(DEF_1, CASE_1));
            assertCounts(ctx, 1, 1, 1, 0);
            assertThat(ctx.defendantId()).isEqualTo(DEF_1);
            assertThat(ctx.defendantName()).isEqualTo("Alex Smith");
            assertThat(ctx.caseUrn()).isEqualTo(CASE_1);
            assertThat(ctx.allOffenceIds()).containsExactly("off-1");
        }

        @Test
        void preprocess_finalAndInterimOnSameOffence_should_count_offence_as_final() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    line("off-1", DEF_1, "RI", ResultLineDto.CategoryEnum.I),
                    finalLine("off-1", "FO")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }

        @Test
        void preprocess_offencesOutOfOrder_should_order_ids_by_order_index_with_nulls_last() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-c", DEF_1, CASE_1, null, DV),
                            offence("off-b", DEF_1, CASE_1, 2, DV),
                            offence("off-a", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-a", "FO"), finalLine("off-b", "FO"), finalLine("off-c", "FO")));

            assertThat(result.get(key(DEF_1, CASE_1)).allOffenceIds())
                    .containsExactly("off-a", "off-b", "off-c");
        }

        @Test
        void preprocess_defendantMissingFromDefendants_should_use_unknown_name() {
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(),
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    List.of(finalLine("off-1", "FO"))));

            assertThat(result.get(key(DEF_1, CASE_1)).defendantName()).isEqualTo("Unknown");
        }
    }

    @Nested
    @DisplayName("AC2 – excluded and substantive final results mixed")
    class Ac2MixedResults {

        @Test
        void preprocess_excludedPlusSubstantive_should_count_one_substantive_of_two_finals() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "WDRN"),
                    finalLine("off-2", "FO")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 2, 1, 0);
        }

        @Test
        void preprocess_excludedAndSubstantiveOnSameOffence_should_count_offence_as_substantive() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "DISM"),
                    finalLine("off-1", "FO")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }
    }

    // ── US2 ───────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("AC3 – an offence without a final result")
    class Ac3NotAllFinal {

        @Test
        void preprocess_secondOffenceInterimOnly_should_count_one_final_of_two() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "FO"),
                    line("off-2", DEF_1, "RI", ResultLineDto.CategoryEnum.I)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 1, 1, 0);
        }

        @Test
        void preprocess_secondOffenceUnresulted_should_count_one_final_of_two() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "FO")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 1, 1, 0);
        }

        @Test
        void preprocess_ancillaryOnly_should_not_count_as_final() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    line("off-1", DEF_1, "COSTS", ResultLineDto.CategoryEnum.A)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 0, 0, 0);
        }
    }

    @Nested
    @DisplayName("AC4 – every final result is excluded")
    class Ac4AllExcluded {

        @Test
        void preprocess_twoExcludedFinals_should_count_no_substantive() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "WDRN"),
                    finalLine("off-2", "DISM")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 2, 0, 0);
        }

        /** The 25 excluded results listed in Jira CRA-383 v2, written literally (the test oracle). */
        @ParameterizedTest(name = "excluded {0}")
        @ValueSource(strings = {
            "WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE", "ERR", "ERRF", "DHD",
            "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH", "RESTRAO", "STAYP", "RBBH", "SOCOR", "PDW", "RBBO", "DNULL"})
        void preprocess_eachExcludedCode_should_be_final_but_not_substantive(final String code) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", code)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 0, 0);
        }

        @ParameterizedTest(name = "excluded lower-case {0}")
        @ValueSource(strings = {
            "wdrn", "wdrnoff", "dism", "dine", "dini", "disch", "disc", "ctrof", "iremfile", "err", "errf", "dhd",
            "oni", "dcs", "dccfsa", "dccfsta", "cquash", "iquash", "restrao", "stayp", "rbbh", "socor", "pdw", "rbbo", "dnull"})
        void preprocess_eachExcludedCodeLowerCase_should_be_final_but_not_substantive(final String code) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", code)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 0, 0);
        }

        @ParameterizedTest(name = "excluded {0} + substantive FO")
        @ValueSource(strings = {
            "WDRN", "WDRNOFF", "DISM", "DINE", "DINI", "DISCH", "DISC", "CTROF", "IREMFILE", "ERR", "ERRF", "DHD",
            "ONI", "DCS", "DCCFSA", "DCCFSTA", "CQUASH", "IQUASH", "RESTRAO", "STAYP", "RBBH", "SOCOR", "PDW", "RBBO", "DNULL"})
        void preprocess_eachExcludedCodeWithSubstantiveOffence_should_count_one_substantive(final String code) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", code),
                    finalLine("off-2", "FO")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 2, 1, 0);
        }

        @Test
        void preprocess_substantiveCodeAsInterim_should_not_count_as_final() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    line("off-1", DEF_1, "FO", ResultLineDto.CategoryEnum.I)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 0, 0, 0);
        }
    }

    @Nested
    @DisplayName("AC5 – FODA entered on an offence for the defendant on the case")
    class Ac5FodaPresent {

        @Test
        void preprocess_fodaOnSameOffence_should_count_foda() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"),
                    line("off-1", DEF_1, "FODA", ResultLineDto.CategoryEnum.A)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 1);
        }

        @Test
        void preprocess_fodaOnDifferentOffence_should_count_foda() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "FO"),
                    finalLine("off-2", "FO"),
                    line("off-2", DEF_1, "FODA", ResultLineDto.CategoryEnum.A)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 2, 2, 1);
        }

        @Test
        void preprocess_lowerCaseFodaAsFinal_should_count_foda() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"),
                    finalLine("off-1", "foda")));

            assertThat(result.get(key(DEF_1, CASE_1)).fodaCount()).isEqualTo(1L);
        }

        @ParameterizedTest(name = "suppressing {0}")
        @ValueSource(strings = {"FODA", "foda", "Foda"})
        void preprocess_eachFodaForm_should_count_foda(final String code) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"),
                    line("off-1", DEF_1, code, ResultLineDto.CategoryEnum.A)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 1);
        }

        @ParameterizedTest(name = "FODA as category {0}")
        @EnumSource(ResultLineDto.CategoryEnum.class)
        void preprocess_fodaWithAnyCategory_should_count_foda(final ResultLineDto.CategoryEnum category) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"),
                    line("off-1", DEF_1, "FODA", category)));

            assertThat(result.get(key(DEF_1, CASE_1)).fodaCount()).isEqualTo(1L);
        }

        @ParameterizedTest(name = "non-suppressing {0}")
        @ValueSource(strings = {"FOD", "FODAX", "DA", "FO"})
        void preprocess_nonFodaAncillary_should_not_count_foda(final String code) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"),
                    line("off-1", DEF_1, code, ResultLineDto.CategoryEnum.A)));

            assertThat(result.get(key(DEF_1, CASE_1)).fodaCount()).isZero();
        }

        /** Suppression is scoped to "any offence for that defendant on that case" — not the whole case. */
        @Test
        void preprocess_fodaOnCoDefendantOffenceInSameCase_should_count_foda_for_co_defendant_only() {
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(defendant(DEF_1, "Alex", "Smith", null), defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(finalLine("off-1", "FO"),
                            line("off-2", "def-2", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-2", "def-2", "FODA", ResultLineDto.CategoryEnum.A))));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1), key("def-2", CASE_1));
            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
            assertCounts(result.get(key("def-2", CASE_1)), 1, 1, 1, 1);
        }

        /**
         * FODA is an offence result (BA, 2026-12-07): it is attributed by {@code offenceId} only, so a
         * FODA line with no offence linkage does not suppress.
         */
        @Test
        void preprocess_fodaWithoutOffenceId_should_not_count_foda() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO"),
                    line(null, DEF_1, "FODA", ResultLineDto.CategoryEnum.A)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }
    }

    @Nested
    @DisplayName("AC6 – Domestic Violence marker matching")
    class Ac6Marker {

        @Test
        void preprocess_noCaseMarkers_should_not_be_dv() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, null)),
                    finalLine("off-1", "FO")));

            assertThat(result).isEmpty();
        }

        @Test
        void preprocess_otherMarkerOnly_should_not_be_dv() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of("VW", "YC"))),
                    finalLine("off-1", "FO")));

            assertThat(result).isEmpty();
        }

        @Test
        void preprocess_paddedLowerCaseMarker_should_be_dv() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, Arrays.asList(null, " dv "))),
                    finalLine("off-1", "FO")));

            assertThat(result.get(key(DEF_1, CASE_1)).dvMarkerCount()).isEqualTo(1L);
        }

        /** AC10: markers are read per offence — an unmarked offence is not a DV case offence. */
        @Test
        void preprocess_markerOnlyOnCoDefendantOffence_should_not_mark_unmarked_defendant() {
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(defendant(DEF_1, "Alex", "Smith", null), defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", DEF_1, CASE_1, 1, null),
                            offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(finalLine("off-1", "FO"))));

            assertThat(result).containsOnlyKeys(key("def-2", CASE_1));
            assertThat(result.get(key("def-2", CASE_1)).dvMarkerCount()).isEqualTo(1L);
        }

        @ParameterizedTest(name = "DV marker form \"{0}\"")
        @ValueSource(strings = {"DV", "dv", "Dv", " DV", "DV ", " dv "})
        void preprocess_eachDvMarkerForm_should_be_dv(final String marker) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of(marker))),
                    finalLine("off-1", "FO")));

            assertThat(result.get(key(DEF_1, CASE_1)).dvMarkerCount()).isEqualTo(1L);
        }

        /** Matching is on the marker type code only — never the display label or a near-miss code. */
        @ParameterizedTest(name = "non-DV marker \"{0}\"")
        @ValueSource(strings = {"VW", "YC", "DVX", "XDV", "D V", "", " ", "Domestic Violence"})
        void preprocess_eachNonDvMarker_should_not_be_dv(final String marker) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, List.of(marker))),
                    finalLine("off-1", "FO")));

            assertThat(result).isEmpty();
        }
    }

    // ── US3 ───────────────────────────────────────────────────────────────────

    @Nested
    @DisplayName("AC7 – evaluated per defendant and per case")
    class Ac7PerDefendantPerCase {

        @Test
        void preprocess_samePersonTwoCasesAndCoDefendant_should_produce_context_per_defendant_case() {
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(defendant("def-1a", "Alex", "Smith", "master-1"),
                            defendant("def-1b", "Alex", "Smith", "master-1"),
                            defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", "def-1a", CASE_1, 1, DV),
                            offence("off-2", "def-1b", CASE_2, 1, DV),
                            offence("off-3", "def-2", CASE_1, 2, DV)),
                    List.of(line("off-1", "def-1a", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-2", "def-1b", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-2", "def-1b", "FODA", ResultLineDto.CategoryEnum.A),
                            line("off-3", "def-2", "RI", ResultLineDto.CategoryEnum.I))));

            assertThat(result).containsOnlyKeys(
                    key("def-1a", CASE_1), key("def-1b", CASE_2), key("def-2", CASE_1));
            assertCounts(result.get(key("def-1a", CASE_1)), 1, 1, 1, 0);
            assertCounts(result.get(key("def-1b", CASE_2)), 1, 1, 1, 1);
            assertCounts(result.get(key("def-2", CASE_1)), 1, 0, 0, 0);
        }

        @Test
        void preprocess_sameDefendantIdOnDvAndUnmarkedCase_should_evaluate_cases_separately() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, "32DN3333333", 2, null)),
                    finalLine("off-1", "FO"),
                    finalLine("off-2", "FO")));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            assertThat(result.get(key(DEF_1, CASE_1)).dvMarkerCount()).isEqualTo(1L);
        }

        /** Same per-case defendant id on two DV cases: FODA on one case must not leak into the other. */
        @Test
        void preprocess_sameDefendantIdTwoDvCasesFodaOnOne_should_count_foda_per_case() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_2, 1, DV)),
                    finalLine("off-1", "FO"),
                    finalLine("off-2", "FO"),
                    line("off-2", DEF_1, "FODA", ResultLineDto.CategoryEnum.A)));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1), key(DEF_1, CASE_2));
            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
            assertCounts(result.get(key(DEF_1, CASE_2)), 1, 1, 1, 1);
        }

        @Test
        void preprocess_threeQualifyingOffencesOnOneCase_should_produce_single_context() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV),
                            offence("off-3", DEF_1, CASE_1, 3, DV)),
                    finalLine("off-1", "FO"), finalLine("off-2", "FO"), finalLine("off-3", "FO")));

            assertThat(result).hasSize(1);
            assertCounts(result.get(key(DEF_1, CASE_1)), 3, 3, 3, 0);
        }
    }

    @Nested
    @DisplayName("AC10 – linked court application offences are ignored")
    class Ac10ApplicationOffences {

        /** Callers send application offences with the case's URN and defendant id but no case markers. */
        private static OffenceDto applicationOffence(final String offenceId) {
            return offence(offenceId, DEF_1, CASE_1, 9, null);
        }

        @Test
        void preprocess_adjournedApplicationWithSentencedDvCase_should_ignore_application_offence() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), applicationOffence("app-1")),
                    finalLine("off-1", "FO"),
                    line("app-1", DEF_1, "RI", ResultLineDto.CategoryEnum.I)));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
            assertThat(result.get(key(DEF_1, CASE_1)).allOffenceIds()).containsExactly("off-1");
        }

        /** The hearing backend sends an empty list (the UI omits the field) for application offences. */
        @Test
        void preprocess_applicationOffenceWithEmptyMarkerList_should_be_ignored() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("app-1", DEF_1, CASE_1, 9, List.of())),
                    finalLine("off-1", "FO"),
                    line("app-1", DEF_1, "RI", ResultLineDto.CategoryEnum.I)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }

        @Test
        void preprocess_unresultedApplicationWithSentencedDvCase_should_ignore_application_offence() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), applicationOffence("app-1")),
                    finalLine("off-1", "IMP")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }

        @Test
        void preprocess_fodaOnApplicationOffence_should_not_count_foda() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), applicationOffence("app-1")),
                    finalLine("off-1", "FO"),
                    line("app-1", DEF_1, "FODA", ResultLineDto.CategoryEnum.A)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }

        @Test
        void preprocess_substantiveResultOnApplicationOffence_should_not_count_as_substantive() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), applicationOffence("app-1")),
                    finalLine("off-1", "WDRN"),
                    finalLine("app-1", "IMP")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 0, 0);
        }

        /** Filtering is per group: each defendant's own application offence is ignored independently. */
        @Test
        void preprocess_twoDefendantsEachWithApplication_should_ignore_each_application_offence() {
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(defendant(DEF_1, "Alex", "Smith", null), defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", "def-2", CASE_1, 2, DV),
                            offence("app-1", DEF_1, CASE_1, 3, List.of()), offence("app-2", "def-2", CASE_1, 4, null)),
                    List.of(finalLine("off-1", "FO"),
                            line("app-1", DEF_1, "RI", ResultLineDto.CategoryEnum.I),
                            line("off-2", "def-2", "IMP", ResultLineDto.CategoryEnum.F),
                            line("app-2", "def-2", "FODA", ResultLineDto.CategoryEnum.A))));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1), key("def-2", CASE_1));
            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
            assertCounts(result.get(key("def-2", CASE_1)), 1, 1, 1, 0);
            assertThat(result.get(key(DEF_1, CASE_1)).allOffenceIds()).containsExactly("off-1");
            assertThat(result.get(key("def-2", CASE_1)).allOffenceIds()).containsExactly("off-2");
        }

        @Test
        void preprocess_applicationOffenceOnly_should_not_be_dv() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(applicationOffence("app-1")),
                    finalLine("app-1", "FO")));

            assertThat(result).isEmpty();
        }
    }

    @Nested
    @DisplayName("Case URN normalisation – one case however the caller formats its URN")
    class CaseUrnNormalisation {

        @ParameterizedTest(name = "marked offence URN \"{0}\" joins the normalised case")
        @ValueSource(strings = {"32dn1111111", " 32DN1111111", "32DN1111111 ", " 32Dn1111111 "})
        void preprocess_markedOffenceWithDifferentlyFormattedUrn_should_join_normalised_case(final String urn) {
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(defendant(DEF_1, "Alex", "Smith", null), defendant("def-2", "Sam", "Jones", null)),
                    List.of(offence("off-1", DEF_1, urn, 1, DV),
                            offence("off-2", "def-2", CASE_1, 2, DV)),
                    List.of(finalLine("off-1", "FO"))));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1), key("def-2", CASE_1));
            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
            assertThat(result.get(key(DEF_1, CASE_1)).caseUrn()).isEqualTo(CASE_1);
        }

        @Test
        void preprocess_sameDefendantOffencesWithDifferentlyFormattedUrns_should_form_one_group() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, " 32dn1111111 ", 2, DV)),
                    finalLine("off-1", "FO"),
                    line("off-2", DEF_1, "RI", ResultLineDto.CategoryEnum.I)));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 1, 1, 0);
            assertThat(result.get(key(DEF_1, CASE_1)).allOffenceIds()).containsExactly("off-1", "off-2");
        }

        /** The defendant id is stripped for grouping like the URN (case kept: ids are case-sensitive). */
        @Test
        void preprocess_paddedDefendantId_should_join_same_group() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", " " + DEF_1 + " ", CASE_1, 2, DV)),
                    finalLine("off-1", "FO"),
                    line("off-2", DEF_1, "RI", ResultLineDto.CategoryEnum.I)));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            assertThat(result.get(key(DEF_1, CASE_1)).defendantId()).isEqualTo(DEF_1);
            assertThat(result.get(key(DEF_1, CASE_1)).allOffenceIds()).containsExactly("off-1", "off-2");
        }

        /**
         * The padded id is on the first (lowest orderIndex) offence: grouping and the name lookup tolerate
         * the padding, but the warning carries the id exactly as the caller sent it, so the UI can match it.
         */
        @Test
        void preprocess_paddedDefendantIdOnFirstOffence_should_emit_caller_id_and_name() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", " " + DEF_1 + " ", CASE_1, 1, DV)),
                    finalLine("off-1", "FO")));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            assertThat(result.get(key(DEF_1, CASE_1)).defendantId()).isEqualTo(" " + DEF_1 + " ");
            assertThat(result.get(key(DEF_1, CASE_1)).defendantName()).isEqualTo("Alex Smith");
        }

        /** A caller padding the id in both offences[] and defendants[] still resolves the name. */
        @Test
        void preprocess_defendantIdPaddedInOffencesAndDefendants_should_resolve_name() {
            final String padded = " " + DEF_1 + " ";
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(defendant(padded, "Alex", "Smith", null)),
                    List.of(offence("off-1", padded, CASE_1, 1, DV)),
                    List.of(line("off-1", padded, "FO", ResultLineDto.CategoryEnum.F))));

            assertThat(result.get(key(DEF_1, CASE_1)).defendantId()).isEqualTo(padded);
            assertThat(result.get(key(DEF_1, CASE_1)).defendantName()).isEqualTo("Alex Smith");
        }

        /** Group keys escape the separator: "A|B"+"C" and "A"+"B|C" are different defendant–case pairs. */
        @Test
        void preprocess_separatorInIds_should_not_merge_different_pairs() {
            final Map<String, DomesticViolenceFodaContext> result = run(request(
                    List.of(defendant("A|B", "Alex", "Smith", null), defendant("A", "Sam", "Jones", null)),
                    List.of(offence("off-1", "A|B", "C", 1, DV), offence("off-2", "A", "B|C", 2, DV)),
                    List.of(line("off-1", "A|B", "FO", ResultLineDto.CategoryEnum.F),
                            line("off-2", "A", "RI", ResultLineDto.CategoryEnum.I))));

            assertThat(result).hasSize(2);
            assertThat(result.values()).extracting(DomesticViolenceFodaContext::defendantId)
                    .containsExactlyInAnyOrder("A|B", "A");
        }

        @Test
        void preprocess_differentCaseUrns_should_stay_separate_groups() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_2.toLowerCase(Locale.ROOT), 2, DV)),
                    finalLine("off-1", "FO"),
                    finalLine("off-2", "FO")));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1), key(DEF_1, CASE_2));
            assertThat(result.get(key(DEF_1, CASE_2)).allOffenceIds()).containsExactly("off-2");
        }
    }

    @Nested
    @DisplayName("Edge cases – attribution and empty input")
    class EdgeCases {

        @Test
        void preprocess_paddedConfigCodes_should_match_like_trimmed_codes() {
            final PreprocessingDefinition padded = PreprocessingDefinition.builder()
                    .type(DomesticViolenceFodaPreprocessor.QUALIFIER)
                    .caseMarkerCodes(List.of(" dv "))
                    .suppressingShortCodes(List.of("FODA "))
                    .excludedFinalShortCodes(List.of(" WDRN"))
                    .build();
            final Map<String, DomesticViolenceFodaContext> result = preprocessor.preprocess(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "WDRN"),
                    finalLine("off-2", "FO"),
                    line("off-2", DEF_1, "FODA", ResultLineDto.CategoryEnum.A)), padded);

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 2, 1, 1);
        }

        @Test
        void preprocess_blankOrMissingCaseUrnOrDefendant_should_skip_offence() {
            final OffenceDto noDefendant = offence("off-4", DEF_1, CASE_1, 4, DV);
            noDefendant.setDefendantId(" ");
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV),
                            offence("off-2", DEF_1, " ", 2, DV),
                            offence("off-3", DEF_1, null, 3, DV),
                            noDefendant),
                    finalLine("off-1", "FO")));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            assertThat(result.get(key(DEF_1, CASE_1)).allOffenceIds()).containsExactly("off-1");
        }

        /** A category F line with no short code is final but never a substantive outcome. */
        @ParameterizedTest(name = "F line with short code \"{0}\" is not substantive")
        @NullAndEmptySource
        @ValueSource(strings = {" ", "\t"})
        void preprocess_finalLineWithoutShortCode_should_not_count_as_substantive(final String code) {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV), offence("off-2", DEF_1, CASE_1, 2, DV)),
                    finalLine("off-1", "WDRN"), finalLine("off-1", code), finalLine("off-2", code)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 2, 2, 0, 0);
        }

        /** Result-line short codes are trimmed like the configured codes. */
        @ParameterizedTest(name = "padded line codes {0} → excluded and suppressing")
        @ValueSource(strings = {" WDRN|FODA ", "wdrn |\tfoda", " Wdrn | Foda "})
        void preprocess_paddedLineShortCodes_should_match_configured_codes(final String codes) {
            final String[] parts = codes.split("\\|");
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", parts[0]),
                    line("off-1", DEF_1, parts[1], ResultLineDto.CategoryEnum.A)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 0, 1);
        }

        @Test
        void preprocess_lineForUnknownOffence_should_be_ignored() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    line("off-1", DEF_1, "RI", ResultLineDto.CategoryEnum.I),
                    finalLine("off-unknown", "FO")));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 0, 0, 0);
        }

        @Test
        void preprocess_nullCategoryLineOnly_should_not_count_as_final() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    line("off-1", DEF_1, "FO", null)));

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 0, 0, 0);
        }

        @Test
        void preprocess_lineDefendantDiffersFromOffenceOwner_should_count_against_offence_owner() {
            final Map<String, DomesticViolenceFodaContext> result = run(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    line("off-1", "someone-else", "FO", ResultLineDto.CategoryEnum.F)));

            assertThat(result).containsOnlyKeys(key(DEF_1, CASE_1));
            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }

        @Test
        void preprocess_emptyOffences_should_return_empty_map() {
            assertThat(run(request(List.of(), List.of(), List.of(finalLine("off-1", "FO"))))).isEmpty();
        }

        @Test
        void preprocess_nullOffences_should_return_empty_map() {
            assertThat(run(request(List.of(), null, List.of(finalLine("off-1", "FO"))))).isEmpty();
        }

        @Test
        void preprocess_nullConfigLists_should_treat_lists_as_empty() {
            final PreprocessingDefinition markersOnly = PreprocessingDefinition.builder()
                    .type(DomesticViolenceFodaPreprocessor.QUALIFIER).caseMarkerCodes(DV).build();
            final Map<String, DomesticViolenceFodaContext> result = preprocessor.preprocess(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "WDRN"),
                    finalLine("off-1", "FODA")), markersOnly);

            assertCounts(result.get(key(DEF_1, CASE_1)), 1, 1, 1, 0);
        }

        @Test
        void preprocess_nullCaseMarkerCodes_should_produce_no_context() {
            final PreprocessingDefinition empty = PreprocessingDefinition.builder()
                    .type(DomesticViolenceFodaPreprocessor.QUALIFIER).build();

            assertThat(preprocessor.preprocess(singleDefendant(
                    List.of(offence("off-1", DEF_1, CASE_1, 1, DV)),
                    finalLine("off-1", "FO")), empty)).isEmpty();
        }
    }
}
