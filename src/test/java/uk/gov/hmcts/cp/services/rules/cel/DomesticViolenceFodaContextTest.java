package uk.gov.hmcts.cp.services.rules.cel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link DomesticViolenceFodaContext}.
 */
class DomesticViolenceFodaContextTest {

    private static final String DEFENDANT_ID = "def-1";
    private static final String DEFENDANT_NAME = "Alex Smith";
    private static final String CASE_URN = "32DN1111111";
    private static final String UNKNOWN_SET = "unknownSet";

    private static DomesticViolenceFodaContext context() {
        return new DomesticViolenceFodaContext(
                DEFENDANT_ID, DEFENDANT_NAME, CASE_URN,
                1L, 3L, 2L, 1L, 0L,
                List.of("off-1", "off-2", "off-3"));
    }

    @Nested
    @DisplayName("toCelContext")
    class ToCelContext {

        @Test
        void toCelContext_allCounts_should_expose_exactly_five_variables() {
            final Map<String, Long> cel = context().toCelContext();

            assertThat(cel).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "dvMarkerCount", 1L,
                    "offenceCount", 3L,
                    "finalOffenceCount", 2L,
                    "substantiveFinalOffenceCount", 1L,
                    "fodaCount", 0L));
        }
    }

    @Nested
    @DisplayName("getDefendantIdSet")
    class GetDefendantIdSet {

        @Test
        void getDefendantIdSet_defendantId_should_return_single_element_list() {
            assertThat(context().getDefendantIdSet("defendantId")).containsExactly(DEFENDANT_ID);
        }

        @Test
        void getDefendantIdSet_unknownName_should_throw_illegal_argument_exception() {
            assertThatThrownBy(() -> context().getDefendantIdSet(UNKNOWN_SET))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(UNKNOWN_SET);
        }
    }

    @Nested
    @DisplayName("getOffenceIdSet")
    class GetOffenceIdSet {

        @Test
        void getOffenceIdSet_allOffenceIds_should_return_configured_list() {
            assertThat(context().getOffenceIdSet("allOffenceIds"))
                    .containsExactly("off-1", "off-2", "off-3");
        }

        @Test
        void getOffenceIdSet_unknownName_should_throw_illegal_argument_exception() {
            assertThatThrownBy(() -> context().getOffenceIdSet(UNKNOWN_SET))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(UNKNOWN_SET);
        }
    }

    @Nested
    @DisplayName("accessors")
    class Accessors {

        @Test
        void defendantId_configured_should_return_value() {
            assertThat(context().defendantId()).isEqualTo(DEFENDANT_ID);
        }

        @Test
        void defendantName_configured_should_return_value() {
            assertThat(context().defendantName()).isEqualTo(DEFENDANT_NAME);
        }

        @Test
        void caseUrn_configured_should_return_value() {
            assertThat(context().caseUrn()).isEqualTo(CASE_URN);
        }

        @Test
        void allOffenceIds_configured_should_return_all_ids() {
            assertThat(context().allOffenceIds()).containsExactly("off-1", "off-2", "off-3");
        }
    }
}
