package com.skillproof.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.skillproof.domain.EvidenceArtifact;

public interface EvidenceArtifactRepository extends JpaRepository<EvidenceArtifact, Long> {

    List<EvidenceArtifact> findBySubmissionIdOrderByCreatedAtAsc(Long submissionId);

    long countBySubmissionId(Long submissionId);
}