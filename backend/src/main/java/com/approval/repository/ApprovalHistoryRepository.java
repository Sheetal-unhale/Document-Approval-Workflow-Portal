package com.approval.repository;

import com.approval.entity.ApprovalHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalHistoryRepository extends JpaRepository<ApprovalHistory, Long> {
    List<ApprovalHistory> findByDocumentIdOrderByActionAtAsc(Long documentId);
}
