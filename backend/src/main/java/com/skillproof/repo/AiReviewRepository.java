package com.skillproof.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.skillproof.domain.AiReview;

public interface AiReviewRepository extends JpaRepository<AiReview, Long> {

    Optional<AiReview> findFirstBySubmissionIdOrderByCreatedAtDesc(Long submissionId);

    Optional<AiReview> findFirstBySubmissionIdAndStatusOrderByCreatedAtDesc(Long submissionId, String status);

    List<AiReview> findBySubmissionIdOrderByCreatedAtDesc(Long submissionId);
}