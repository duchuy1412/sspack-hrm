package vn.sspack.hrm.employee.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import vn.sspack.hrm.employee.application.EmployeeScopeService.EmployeeScope;

class EmployeeScopeTest {

    @Test
    void allCoversEveryone() {
        assertThat(new EmployeeScope(true, Set.of(), null).covers(1, null)).isTrue();
    }

    @Test
    void departmentScopeCoversMembersAndSelfOnly() {
        EmployeeScope scope = new EmployeeScope(false, Set.of(10L), 5L);

        assertThat(scope.covers(1, 10L)).isTrue();
        assertThat(scope.covers(5, 99L)).isTrue();
        assertThat(scope.covers(1, 99L)).isFalse();
        assertThat(scope.covers(1, null)).isFalse();
    }

    @Test
    void accountWithoutProfileSeesNobody() {
        assertThat(new EmployeeScope(false, Set.of(), null).covers(1, 10L)).isFalse();
    }
}
