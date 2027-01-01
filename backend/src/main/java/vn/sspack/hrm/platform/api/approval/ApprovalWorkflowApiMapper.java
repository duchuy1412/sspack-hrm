package vn.sspack.hrm.platform.api.approval;

import org.mapstruct.Mapper;

import vn.sspack.hrm.platform.api.approval.ApprovalWorkflowDtos.ApproverOptionsResponse;
import vn.sspack.hrm.platform.api.approval.ApprovalWorkflowDtos.SaveWorkflowRequest;
import vn.sspack.hrm.platform.api.approval.ApprovalWorkflowDtos.WorkflowResponse;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.ApproverOptions;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.SaveWorkflowCommand;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.WorkflowView;

@Mapper
public interface ApprovalWorkflowApiMapper {

    WorkflowResponse toResponse(WorkflowView view);

    ApproverOptionsResponse toResponse(ApproverOptions options);

    SaveWorkflowCommand toCommand(SaveWorkflowRequest request);
}
