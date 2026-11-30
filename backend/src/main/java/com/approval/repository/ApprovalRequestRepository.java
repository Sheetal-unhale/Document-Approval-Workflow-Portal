package com.approval.repository;

import com.approval.entity.ApprovalRequest;
import com.approval.entity.ApprovalRequestStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ar FROM ApprovalRequest ar WHERE ar.id = :id")
    Optional<ApprovalRequest> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT ar FROM ApprovalRequest ar WHERE ar.document.id = :documentId ORDER BY ar.stepOrder ASC")
    List<ApprovalRequest> findByDocumentIdForUpdate(@Param("documentId") Long documentId);
    List<ApprovalRequest> findByDocumentIdOrderByStepOrderAsc(Long documentId);
    Optional<ApprovalRequest> findByDocumentIdAndStepOrder(Long documentId, Integer stepOrder);
    List<ApprovalRequest> findByApproverIdOrderByAssignedAtDesc(Long approverId);
    Page<ApprovalRequest> findByApproverIdOrderByAssignedAtDesc(Long approverId, Pageable pageable);
    List<ApprovalRequest> findByApproverIdAndStatusOrderByAssignedAtDesc(Long approverId, ApprovalRequestStatus status);
    Page<ApprovalRequest> findByApproverIdAndStatusOrderByAssignedAtDesc(
        Long approverId, ApprovalRequestStatus status, Pageable pageable);
    Page<ApprovalRequest> findByApproverIdAndStatusInOrderByActionAtDesc(
        Long approverId, Collection<ApprovalRequestStatus> statuses, Pageable pageable);
    long countByApproverIdAndStatus(Long approverId, ApprovalRequestStatus status);
    boolean existsByDocumentIdAndApproverId(Long documentId, Long approverId);
    boolean existsByDocumentIdAndApproverIdAndStatusIn(
        Long documentId, Long approverId, Collection<ApprovalRequestStatus> statuses);
}
