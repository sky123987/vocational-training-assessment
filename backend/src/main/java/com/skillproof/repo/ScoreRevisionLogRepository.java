package com.skillproof.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.skillproof.domain.ScoreRevisionLog;

public interface ScoreRevisionLogRepository extends JpaRepository<ScoreRevisionLog, Long> {

    List<ScoreRevisionLog> findBySubmissionIdOrderByCreatedAtDesc(Long submissionId);
}