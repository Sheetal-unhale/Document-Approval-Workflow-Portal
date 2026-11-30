package com.approval.repository;

import com.approval.entity.DocumentType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentTypeRepository extends JpaRepository<DocumentType, Long> {
    Optional<DocumentType> findByCodeIgnoreCase(String code);
    List<DocumentType> findByActiveTrueOrderByCodeAsc();
}
