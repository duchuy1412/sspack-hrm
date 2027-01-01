package vn.sspack.hrm.leave.infrastructure.persistence;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import vn.sspack.hrm.leave.domain.LeaveBalanceTransaction;

public interface LeaveBalanceTransactionRepository extends JpaRepository<LeaveBalanceTransaction, Long> {

    List<LeaveBalanceTransaction> findByBalanceIdAndLeaveRequestId(Long balanceId, Long leaveRequestId);
}
