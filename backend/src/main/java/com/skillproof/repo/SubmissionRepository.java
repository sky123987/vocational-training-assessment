package com.skillproof.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;

public interface SubmissionRepository extends JpaRepository<Submission, Long> {

    List<Submission> findAllByOrderBySubmittedAtDesc();

    List<Submission> findByStudentIdOrderBySubmittedAtDesc(Long studentId);

    List<Submission> findByStatusOrderBySubmittedAtDesc(SubmissionStatus status);

    List<Submission> findByStudentIdAndStatusOrderBySubmittedAtDesc(Long studentId, SubmissionStatus status);

    List<Submission> findByTaskIdOrderBySubmittedAtDesc(Long taskId);

    List<Submission> findByStatus(SubmissionStatus status);

    long countByStatus(SubmissionStatus status);

    long countByStudentId(Long studentId);

    long countByStudentIdAndStatus(Long studentId, SubmissionStatus status);

    Optional<Submission> findFirstByTaskIdAndStudentIdOrderBySubmittedAtDesc(Long taskId, Long studentId);

    /**
     * 组合筛选 + 分页。默认只统计“最终提交”（superseded=false），
     * 历史提交由 findHistory 关联返回，避免列表被旧记录淹没。
     */
    @Query("""
            select s from Submission s
            where (:studentId is null or s.student.id = :studentId)
              and (:status is null or s.status = :status)
              and (:taskId is null or s.task.id = :taskId)
              and (:taskIds is null or s.task.id in :taskIds)
              and (:className is null or s.student.className = :className)
              and (s.superseded is null or s.superseded = false)
              and (:kw is null
                   or lower(s.student.name) like :kw
                   or s.student.studentNo like :kw
                   or lower(s.task.title) like :kw
                   or lower(s.task.code) like :kw)
            """)
    Page<Submission> search(@Param("studentId") Long studentId,
                            @Param("status") SubmissionStatus status,
                            @Param("taskId") Long taskId,
                            @Param("taskIds") Collection<Long> taskIds,
                            @Param("className") String className,
                            @Param("kw") String kw,
                            Pageable pageable);

    /**
     * 同一学生同一任务下、除当前最终提交以外的历史提交（按时间倒序）。
     */
    @Query("""
            select s from Submission s
            where s.task.id = :taskId and s.student.id = :studentId and s.id <> :latestId
            order by s.submittedAt desc
            """)
    List<Submission> findHistory(@Param("taskId") Long taskId,
                                 @Param("studentId") Long studentId,
                                 @Param("latestId") Long latestId);

    @Query("""
            select s.task.id, count(distinct s.student.id), avg(coalesce(s.finalScore, s.totalScore))
            from Submission s
            where (s.superseded is null or s.superseded = false)
            group by s.task.id
            """)
    List<Object[]> aggregateByTask();

    @Query("""
            select count(s), sum(case when coalesce(s.finalScore, s.totalScore) >= 60 then 1 else 0 end),
                   sum(case when coalesce(s.finalScore, s.totalScore) >= 85 then 1 else 0 end),
                   avg(coalesce(s.finalScore, s.totalScore))
            from Submission s
            where (s.superseded is null or s.superseded = false)
              and coalesce(s.finalScore, s.totalScore) is not null
            """)
    List<Object[]> aggregateScoreStats();

    @Query(value = """
            SELECT CASE
                     WHEN sc < 60 THEN '0-59'
                     WHEN sc < 70 THEN '60-69'
                     WHEN sc < 80 THEN '70-79'
                     WHEN sc < 90 THEN '80-89'
                     ELSE '90-100'
                   END AS bucket, COUNT(*) AS cnt
            FROM (
              SELECT COALESCE(final_score, total_score) AS sc
              FROM submissions
              WHERE (superseded = 0 OR superseded IS NULL)
                AND COALESCE(final_score, total_score) IS NOT NULL
            ) t
            GROUP BY bucket
            """, nativeQuery = true)
    List<Object[]> aggregateScoreDistribution();

    @Query("""
            select s from Submission s
            where (s.superseded is null or s.superseded = false)
            order by s.submittedAt desc
            """)
    List<Submission> findAllEffective();

    @Query("""
            select s from Submission s
            where s.student.id = :studentId
              and (s.superseded is null or s.superseded = false)
            order by s.submittedAt asc
            """)
    List<Submission> findEffectiveByStudent(@Param("studentId") Long studentId);

    @Query("""
            select count(s) from Submission s
            where (s.superseded is null or s.superseded = false)
            """)
    long countEffective();

    @Modifying
    @Query("""
            update Submission s set s.superseded = true
            where s.task.id = :taskId and s.student.id = :studentId
              and (s.superseded is null or s.superseded = false)
            """)
    int supersedePrevious(@Param("taskId") Long taskId, @Param("studentId") Long studentId);
}