package vn.sspack.hrm.employee.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import vn.sspack.hrm.employee.domain.Contract.Terms;

@DisplayName("Quy tắc hợp đồng lao động (EMP-02)")
class ContractTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 9);
    static final LocalDate HIRE = LocalDate.of(2026, 1, 5);
    static final OffsetDateTime T0 = OffsetDateTime.of(2026, 11, 9, 8, 0, 0, 0, ZoneOffset.ofHours(7));
    static final OffsetDateTime T1 = T0.plusHours(1);
    static final BigDecimal SALARY = new BigDecimal("18450000");

    static Terms terms(ContractType type, LocalDate start, LocalDate end) {
        return new Terms("HD-01", type, start, end, SALARY, null, null);
    }

    static Terms salary(String base, String insurance) {
        return new Terms("HD-01", ContractType.INDEFINITE, HIRE, null, base == null ? null : new BigDecimal(base),
                insurance == null ? null : new BigDecimal(insurance), null);
    }

    static Contract draft(Terms terms) {
        return Contract.draft(1L, 2L, HIRE, terms, TODAY, T0);
    }

    static Contract active(ContractType type, LocalDate start, LocalDate end) {
        Contract contract = draft(terms(type, start, end));
        contract.activate(HIRE, T1);
        return contract;
    }

    static String codeOf(Executable action) {
        ContractRuleException e = catchThrowableOfType(ContractRuleException.class, action::execute);
        return e == null ? null : e.code();
    }

    @Nested
    @DisplayName("Nội dung")
    class Content {

        @Test
        void newContractIsDraftWithNormalizedNumberAndScaleZeroSalary() {
            Contract c = draft(new Terms("  hđlđ-2026 /  01 ", ContractType.INDEFINITE, HIRE, null,
                    new BigDecimal("18450000.00"), new BigDecimal("1.2E+7"), TODAY));

            assertThat(c.statusOn(TODAY)).isEqualTo(ContractStatus.DRAFT);
            assertThat(c.getContractNo()).isEqualTo("HĐLĐ-2026 / 01");
            assertThat(c.getBaseSalary()).isEqualTo(new BigDecimal("18450000"));
            assertThat(c.getInsuranceSalary()).isEqualTo(new BigDecimal("12000000"));
            assertThat(c.getSignedDate()).isEqualTo(TODAY);
            assertThat(c.getUpdatedAt()).isEqualTo(T0);
        }

        @Test
        void numberIsRequiredAndAtMost50Characters() {
            assertThat(codeOf(() -> draft(withNumber(null)))).isEqualTo("CONTRACT_NO_INVALID");
            assertThat(codeOf(() -> draft(withNumber("   ")))).isEqualTo("CONTRACT_NO_INVALID");
            assertThat(codeOf(() -> draft(withNumber("A".repeat(51))))).isEqualTo("CONTRACT_NO_INVALID");
            assertThat(codeOf(() -> draft(withNumber("A".repeat(50))))).isNull();
        }

        private Terms withNumber(String number) {
            return new Terms(number, ContractType.INDEFINITE, HIRE, null, SALARY, null, null);
        }

        @Test
        void indefiniteHasNoEndDate() {
            assertThat(codeOf(() -> draft(terms(ContractType.INDEFINITE, HIRE, HIRE.plusYears(1)))))
                    .isEqualTo("CONTRACT_END_DATE_NOT_ALLOWED");
            assertThat(codeOf(() -> draft(terms(ContractType.INDEFINITE, HIRE, null)))).isNull();
        }

        @ParameterizedTest
        @EnumSource(names = {"PROBATION", "FIXED_TERM"})
        void otherTypesNeedEndDateNotBeforeStart(ContractType type) {
            assertThat(codeOf(() -> draft(terms(type, HIRE, null)))).isEqualTo("CONTRACT_END_DATE_REQUIRED");
            assertThat(codeOf(() -> draft(terms(type, HIRE, HIRE.minusDays(1)))))
                    .isEqualTo("CONTRACT_END_BEFORE_START");
            assertThat(codeOf(() -> draft(terms(type, HIRE, HIRE)))).isNull();
        }

        @Test
        void startIsNotBeforeHireDate() {
            assertThat(codeOf(() -> draft(terms(ContractType.INDEFINITE, HIRE.minusDays(1), null))))
                    .isEqualTo("CONTRACT_START_BEFORE_HIRE");
        }

        @Test
        void signedDateIsNotInFuture() {
            assertThat(codeOf(() -> draft(new Terms("HD-01", ContractType.INDEFINITE, HIRE, null, SALARY, null,
                    TODAY.plusDays(1))))).isEqualTo("CONTRACT_SIGNED_DATE_INVALID");
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-1", "1000.5", "1000000000000000"})
        void baseSalaryIsPositiveWholeVnd(String value) {
            assertThat(codeOf(() -> draft(salary(value, null)))).isEqualTo("CONTRACT_SALARY_INVALID");
        }

        @Test
        void baseSalaryIsRequiredInsuranceMayBeZeroButNotNegativeOrFractional() {
            assertThat(codeOf(() -> draft(salary(null, null)))).isEqualTo("CONTRACT_SALARY_INVALID");
            assertThat(codeOf(() -> draft(salary("999999999999999", "0")))).isNull();
            assertThat(codeOf(() -> draft(salary("1", "-1")))).isEqualTo("CONTRACT_SALARY_INVALID");
            assertThat(codeOf(() -> draft(salary("1", "0.5")))).isEqualTo("CONTRACT_SALARY_INVALID");
        }
    }

    @Nested
    @DisplayName("Vòng đời")
    class Lifecycle {

        @Test
        void draftCanBeRevisedFreely() {
            Contract c = draft(terms(ContractType.INDEFINITE, HIRE, null));
            LocalDate start = HIRE.plusDays(3);
            c.revise(new Terms("HD-02", ContractType.PROBATION, start, start.plusDays(59), BigDecimal.TEN,
                    BigDecimal.ONE, null), HIRE, TODAY, T1);

            assertThat(c.getContractNo()).isEqualTo("HD-02");
            assertThat(c.getType()).isEqualTo(ContractType.PROBATION);
            assertThat(c.getStartDate()).isEqualTo(start);
            assertThat(c.getEndDate()).isEqualTo(start.plusDays(59));
            assertThat(c.getUpdatedAt()).isEqualTo(T1);
        }

        @Test
        void invalidRevisionLeavesDraftUntouched() {
            Contract c = draft(terms(ContractType.INDEFINITE, HIRE, null));

            assertThat(codeOf(() -> c.revise(new Terms("HD-02", ContractType.PROBATION, HIRE, HIRE.plusDays(1),
                    BigDecimal.ONE.negate(), null, null), HIRE, TODAY, T1))).isEqualTo("CONTRACT_SALARY_INVALID");
            assertThat(c.getContractNo()).isEqualTo("HD-01");
            assertThat(c.getType()).isEqualTo(ContractType.INDEFINITE);
        }

        @Test
        void activeContractCannotBeRevisedOrActivatedAgain() {
            Contract c = active(ContractType.INDEFINITE, HIRE, null);

            assertThat(c.statusOn(TODAY)).isEqualTo(ContractStatus.ACTIVE);
            assertThat(codeOf(() -> c.revise(terms(ContractType.INDEFINITE, HIRE, null), HIRE, TODAY, T1)))
                    .isEqualTo("CONTRACT_NOT_DRAFT");
            assertThat(codeOf(() -> c.activate(HIRE, T1))).isEqualTo("CONTRACT_NOT_DRAFT");
        }

        @Test
        void activationRechecksHireDateChangedAfterDrafting() {
            Contract c = draft(terms(ContractType.INDEFINITE, HIRE, null));

            assertThat(codeOf(() -> c.activate(HIRE.plusDays(1), T1))).isEqualTo("CONTRACT_START_BEFORE_HIRE");
            assertThat(c.statusOn(TODAY)).isEqualTo(ContractStatus.DRAFT);
        }

        @Test
        void expiresTheDayAfterEndDateAndIsThenReadOnly() {
            Contract c = active(ContractType.FIXED_TERM, HIRE, TODAY);

            assertThat(c.statusOn(TODAY)).isEqualTo(ContractStatus.ACTIVE);
            LocalDate tomorrow = TODAY.plusDays(1);
            assertThat(c.statusOn(tomorrow)).isEqualTo(ContractStatus.EXPIRED);
            assertThat(codeOf(() -> c.terminate(TODAY, tomorrow, T1))).isEqualTo("CONTRACT_NOT_ACTIVE");
            assertThat(codeOf(() -> c.revise(terms(ContractType.INDEFINITE, HIRE, null), HIRE, tomorrow, T1)))
                    .isEqualTo("CONTRACT_NOT_DRAFT");
        }

        @Test
        void draftPastItsEndDateIsStillDraft() {
            assertThat(draft(terms(ContractType.FIXED_TERM, HIRE, HIRE)).statusOn(TODAY))
                    .isEqualTo(ContractStatus.DRAFT);
        }

        @Test
        void terminationNeedsDateFromStartToToday() {
            Contract c = active(ContractType.INDEFINITE, HIRE, null);

            assertThat(codeOf(() -> c.terminate(null, TODAY, T1))).isEqualTo("CONTRACT_TERMINATION_DATE_INVALID");
            assertThat(codeOf(() -> c.terminate(HIRE.minusDays(1), TODAY, T1)))
                    .isEqualTo("CONTRACT_TERMINATION_DATE_INVALID");
            assertThat(codeOf(() -> c.terminate(TODAY.plusDays(1), TODAY, T1)))
                    .isEqualTo("CONTRACT_TERMINATION_DATE_INVALID");

            c.terminate(HIRE, TODAY, T1);
            assertThat(c.statusOn(TODAY)).isEqualTo(ContractStatus.TERMINATED);
            assertThat(c.getTerminatedOn()).isEqualTo(HIRE);
            assertThat(codeOf(() -> c.terminate(TODAY, TODAY, T1))).isEqualTo("CONTRACT_NOT_ACTIVE");
        }

        @Test
        void contractNotStartedYetCanBeCancelledTodayOnly() {
            Contract c = active(ContractType.INDEFINITE, TODAY.plusDays(10), null);

            assertThat(codeOf(() -> c.terminate(TODAY.minusDays(1), TODAY, T1)))
                    .isEqualTo("CONTRACT_TERMINATION_DATE_INVALID");
            c.terminate(TODAY, TODAY, T1);
            assertThat(c.getTerminatedOn()).isEqualTo(TODAY);
        }

        @Test
        void draftCannotBeTerminated() {
            assertThat(codeOf(() -> draft(terms(ContractType.INDEFINITE, HIRE, null)).terminate(TODAY, TODAY, T1)))
                    .isEqualTo("CONTRACT_NOT_ACTIVE");
        }
    }
}
