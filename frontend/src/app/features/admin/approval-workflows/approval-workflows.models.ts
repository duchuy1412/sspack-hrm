/** Kiểu dữ liệu API cấu hình luồng phê duyệt (PLT-06), khớp DTO trong backend `platform.api.approval`. */

export const APPROVER_TYPES = ['DIRECT_MANAGER', 'DEPARTMENT_HEAD', 'ROLE', 'USER'] as const;
export type ApproverType = (typeof APPROVER_TYPES)[number];

export type ApprovalRequestType =
  'LEAVE' | 'LEAVE_CANCEL' | 'ATTENDANCE_ADJUST' | 'PROFILE_CHANGE' | 'REQUISITION';

export const MAX_STEPS = 3;

export interface WorkflowStep {
  stepOrder: number;
  approverType: ApproverType;
  roleId: number | null;
  roleName: string | null;
  userId: number | null;
  userEmail: string | null;
}

export interface ApprovalWorkflow {
  requestType: ApprovalRequestType;
  configured: boolean;
  name: string | null;
  active: boolean;
  steps: WorkflowStep[];
  version: number | null;
  updatedAt: string | null;
}

export interface SaveWorkflowPayload {
  name: string;
  active: boolean;
  steps: {
    stepOrder: number;
    approverType: ApproverType;
    roleId: number | null;
    userId: number | null;
  }[];
  version: number | null;
}

export interface ApproverOptions {
  roles: { id: number; code: string; name: string }[];
  users: { id: number; email: string }[];
}
