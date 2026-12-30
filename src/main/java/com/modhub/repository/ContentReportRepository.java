package com.modhub.repository;

import com.modhub.model.ContentReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface ContentReportRepository extends JpaRepository<ContentReport, Long> {
    Page<ContentReport> findByHandledOrderByCreatedAtAsc(boolean handled, Pageable pageable);
}
