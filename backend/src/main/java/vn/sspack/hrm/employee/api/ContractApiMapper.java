package vn.sspack.hrm.employee.api;

import org.mapstruct.Mapper;

import vn.sspack.hrm.employee.api.ContractDtos.ContractResponse;
import vn.sspack.hrm.employee.api.ContractDtos.CreateContractRequest;
import vn.sspack.hrm.employee.api.ContractDtos.ExpiringContractResponse;
import vn.sspack.hrm.employee.api.ContractDtos.UpdateContractRequest;
import vn.sspack.hrm.employee.application.ContractService.ContractView;
import vn.sspack.hrm.employee.application.ContractService.ExpiringContract;
import vn.sspack.hrm.employee.domain.Contract.Terms;

/** Mapping DTO của hợp đồng lao động (EMP-02). */
@Mapper
public interface ContractApiMapper {

    ContractResponse toResponse(ContractView view);

    ExpiringContractResponse toResponse(ExpiringContract contract);

    Terms toTerms(CreateContractRequest request);

    Terms toTerms(UpdateContractRequest request);
}
