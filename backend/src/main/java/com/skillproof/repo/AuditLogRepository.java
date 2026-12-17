package com.skillproof.repo;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.skillproof.domain.AuditLog;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    Page<AuditLog> findAllByOrderByOccurredAtDesc(Pageable pageable);

    @Query("""
            select a from AuditLog a
            where (:action is null or a.action = :action)
              and (:result is null or a.result = :result)
            order by a.occurredAt desc
            """)
    Page<AuditLog> search(@Param("action") String action,
                          @Param("result") String result,
                          Pageable pageable);
}