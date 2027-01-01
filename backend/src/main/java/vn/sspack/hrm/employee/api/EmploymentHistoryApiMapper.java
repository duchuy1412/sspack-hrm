package vn.sspack.hrm.employee.api;

import org.mapstruct.Mapper;

import vn.sspack.hrm.employee.api.EmploymentHistoryDtos.EmploymentHistoryResponse;
import vn.sspack.hrm.employee.api.EmploymentHistoryDtos.RecordEmploymentEventRequest;
import vn.sspack.hrm.employee.api.EmploymentHistoryDtos.RecordEmploymentEventResponse;
import vn.sspack.hrm.employee.application.EmploymentHistoryService.HistoryView;
import vn.sspack.hrm.employee.application.EmploymentHistoryService.RecordResult;
import vn.sspack.hrm.employee.domain.EmploymentHistory.Event;

/** Mapping DTO của quá trình công tác (EMP-03). */
@Mapper
public interface EmploymentHistoryApiMapper {

    EmploymentHistoryResponse toResponse(HistoryView view);

    RecordEmploymentEventResponse toResponse(RecordResult result);

    Event toEvent(RecordEmploymentEventRequest request);
}
