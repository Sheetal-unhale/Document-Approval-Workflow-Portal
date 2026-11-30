package com.approval.repository;

import com.approval.entity.Document;
import com.approval.entity.DocumentStatus;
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

public interface DocumentRepository extends JpaRepository<Document, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Document d WHERE d.id = :id")
    Optional<Document> findByIdForUpdate(@Param("id") Long id);
    List<Document> findBySubmittedByIdOrderBySubmittedAtDesc(Long submittedById);
    Page<Document> findBySubmittedByIdOrderBySubmittedAtDesc(Long submittedById, Pageable pageable);
    List<Document> findTop5BySubmittedByIdOrderBySubmittedAtDesc(Long submittedById);
    List<Document> findAllByOrderBySubmittedAtDesc();
    Page<Document> findAllByOrderBySubmittedAtDesc(Pageable pageable);
    List<Document> findTop10ByOrderBySubmittedAtDesc();
    long countByStatus(DocumentStatus status);
    long countByStatusIn(Collection<DocumentStatus> statuses);
    long countBySubmittedById(Long submittedById);
    long countBySubmittedByIdAndStatus(Long submittedById, DocumentStatus status);
    long countBySubmittedByIdAndStatusIn(Long submittedById, Collection<DocumentStatus> statuses);
}
