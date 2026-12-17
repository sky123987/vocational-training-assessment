package com.skillproof.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.skillproof.domain.ReviewRecord;

public interface ReviewRecordRepository extends JpaRepository<ReviewRecord, Long> {

    List<ReviewRecord> findBySubmissionIdOrderByCreatedAtDesc(Long submissionId);

    long countByReviewerId(Long reviewerId);

    @Query("select r.reviewerName, count(r), avg(r.finalScore) from ReviewRecord r "
            + "group by r.reviewerName order by count(r) desc")
    List<Object[]> aggregateWorkload();
}