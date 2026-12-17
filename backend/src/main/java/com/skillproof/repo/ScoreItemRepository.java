package com.skillproof.repo;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.skillproof.domain.ScoreItem;

public interface ScoreItemRepository extends JpaRepository<ScoreItem, Long> {

    List<ScoreItem> findBySubmissionIdOrderBySortOrderAsc(Long submissionId);

    long countBySubmissionId(Long submissionId);

    void deleteBySubmissionId(Long submissionId);

    @Query("select count(si) from ScoreItem si where si.submission.id = :submissionId "
            + "and (si.evaluationStatus is null or si.evaluationStatus = 'AUTO_EVALUATED')")
    long countAutoScored(@Param("submissionId") Long submissionId);

    @Query("select count(si) from ScoreItem si where si.submission.id = :submissionId "
            + "and si.evaluationStatus = 'MANUAL_REQUIRED'")
    long countManualRequired(@Param("submissionId") Long submissionId);

    @Query("select count(si) from ScoreItem si where si.submission.id = :submissionId and si.source = 'MOCK'")
    long countMockItems(@Param("submissionId") Long submissionId);

    /** 含 Mock 评分项的提交 ID（一次查询，避免统计时逐条 N+1）。 */
    @Query("select distinct si.submission.id from ScoreItem si where si.source = 'MOCK'")
    List<Long> findSubmissionIdsWithMockItems();

    /**
     * 维度薄弱点排行：按有效提交统计各维度平均达成率（升序，越低越薄弱）。
     * 已排除存在 Mock 评分项的演示提交，避免模拟分数进入真实统计。
     */
    @Query(value = """
            SELECT si.dimension_name AS dim,
                   AVG(si.score / si.max_score) AS ratio,
                   COUNT(*) AS cnt
            FROM score_items si
            JOIN submissions s ON si.submission_id = s.id
            WHERE (s.superseded = 0 OR s.superseded IS NULL)
              AND si.max_score > 0
              AND NOT EXISTS (SELECT 1 FROM score_items m WHERE m.submission_id = s.id AND m.source = 'MOCK')
            GROUP BY si.dimension_name
            ORDER BY ratio ASC
            """, nativeQuery = true)
    List<Object[]> aggregateDimensionRatios();
}