package com.approval.repository;

import com.approval.entity.WorkflowStep;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowStepRepository extends JpaRepository<WorkflowStep, Long> {
    List<WorkflowStep> findByDocumentTypeIdOrderByStepOrderAsc(Long documentTypeId);
    List<WorkflowStep> findByDocumentTypeIdAndActiveTrueOrderByStepOrderAsc(Long documentTypeId);
    Optional<WorkflowStep> findByDocumentTypeIdAndStepOrder(Long documentTypeId, Integer stepOrder);
    List<WorkflowStep> findByApproverIdOrderByStepOrderAsc(Long approverId);
}
