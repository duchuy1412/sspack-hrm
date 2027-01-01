package vn.sspack.hrm.leave.api;

import org.mapstruct.Mapper;

import vn.sspack.hrm.leave.api.LeaveDtos.CloseYearResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.CopyHolidaysResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.CreateHolidayRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.CreateLeaveTypeRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.EmployeeLeaveBalanceResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.HolidayResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.LeaveBalanceResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.LeaveTypeResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.LeaveTypeStatusRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.UpdateHolidayRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.UpdateLeaveTypeRequest;
import vn.sspack.hrm.leave.application.HolidayService;
import vn.sspack.hrm.leave.application.LeaveBalanceService;
import vn.sspack.hrm.leave.application.LeaveTypeService;

/** Mapping DTO của cấu hình nghỉ phép và quỹ phép. */
@Mapper
public interface LeaveApiMapper {

    LeaveTypeResponse toResponse(LeaveTypeService.LeaveTypeView view);

    LeaveTypeService.CreateCommand toCommand(CreateLeaveTypeRequest request);

    LeaveTypeService.UpdateCommand toCommand(UpdateLeaveTypeRequest request);

    LeaveTypeService.StatusCommand toCommand(LeaveTypeStatusRequest request);

    HolidayResponse toResponse(HolidayService.HolidayView view);

    HolidayService.SaveCommand toCommand(CreateHolidayRequest request);

    HolidayService.UpdateCommand toCommand(UpdateHolidayRequest request);

    CopyHolidaysResponse toResponse(HolidayService.CopyResult result);

    LeaveBalanceResponse toResponse(LeaveBalanceService.BalanceView view);

    EmployeeLeaveBalanceResponse toResponse(LeaveBalanceService.EmployeeBalanceView view);

    CloseYearResponse toResponse(LeaveBalanceService.CloseResult result);
}
