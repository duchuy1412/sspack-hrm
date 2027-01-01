package vn.sspack.hrm.leave.api;

import org.mapstruct.Mapper;

import vn.sspack.hrm.leave.api.LeaveRequestDtos.BatchItem;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.BatchItemResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.LeavePreviewResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.LeaveRequestDetailResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.LeaveRequestResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.PendingLeaveResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.PreviewLeaveRequest;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.SubmitLeaveRequest;
import vn.sspack.hrm.leave.application.LeaveApprovalService;
import vn.sspack.hrm.leave.application.LeaveRequestService;
import vn.sspack.hrm.leave.application.LeaveRequestViews;
import vn.sspack.hrm.leave.domain.LeaveRequest.Period;

/** Mapping DTO của đơn nghỉ. */
@Mapper
public interface LeaveRequestApiMapper {

    Period toPeriod(PreviewLeaveRequest request);

    Period toPeriod(SubmitLeaveRequest request);

    LeavePreviewResponse toResponse(LeaveRequestService.PreviewView view);

    LeaveRequestResponse toResponse(LeaveRequestViews.LeaveRequestView view);

    LeaveRequestDetailResponse toResponse(LeaveRequestService.LeaveRequestDetail detail);

    PendingLeaveResponse toResponse(LeaveApprovalService.PendingLeaveView view);

    LeaveApprovalService.ApproveCommand toCommand(BatchItem item);

    BatchItemResponse toResponse(LeaveApprovalService.BatchItemResult result);
}
