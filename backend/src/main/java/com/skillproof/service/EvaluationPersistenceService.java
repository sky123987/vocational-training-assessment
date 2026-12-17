package com.skillproof.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.SubmissionRepository;

/**
 * 评测过程的事务边界：将"置为运行中 / 写入评分结果 / 标记失败"拆成独立事务，
 * 保证前端轮询能观察到 QUEUED -> RUNNING -> SCORED 的状态变化。
 */
@Service
public class EvaluationPersistenceService {

    public record EvalContext(Long submissionId, String taskCode, String taskTitle,
                              String studentName, String rubricJson, Integer rubricVersion,
                              String repoUrl, String commitId) {
    }

    private final SubmissionRepository submissionRepository;
    private final ScoreItemRepository scoreItemRepository;

    public EvaluationPersistenceService(SubmissionRepository submissionRepository,
                                        ScoreItemRepository scoreItemRepository) {
        this.submissionRepository = submissionRepository;
        this.scoreItemRepository = scoreItemRepository;
    }

    @Transactional
    public void markRunning(Long submissionId) {
        Submission submission = submissionRepository.findById(submissionId).orElse(null);
        if (submission == null) {
            return;
        }
        if (submission.getStatus() == SubmissionStatus.QUEUED) {
            submission.setStatus(SubmissionStatus.RUNNING);
            submissionRepository.save(submission);
        }
    }

    @Transactional(readOnly = true)
    public EvalContext loadContext(Long submissionId) {
        Submission submission = submissionRepository.findById(submissionId)
                .orElseThrow(() -> new IllegalStateException("submission not found: " + submissionId));
        var task = submission.getTask();
        var student = submission.getStudent();
        String rubricJson = submission.getRubricSnapshot() != null
                ? submission.getRubricSnapshot()
                : task.getRubricJson();
        Integer rubricVersion = submission.getRubricVersion() != null
                ? submission.getRubricVersion()
                : task.getRubricVersion();
        return new EvalContext(
                submission.getId(),
                task.getCode(),
                task.getTitle(),
                student == null ? "未知学生" : student.getName(),
                rubricJson,
                rubricVersion,
                submission.getRepoUrl(),
                submission.getCommitId());
    }

    @Transactional
    public void complete(Long submissionId, List<ItemResult> results, double totalScore,
                         long durationMs, String summaryText) {
        Submission submission = submissionRepository.findById(submissionId)
                .orElseThrow(() -> new IllegalStateException("submission not found: " + submissionId));
        EvaluationSummary.Summary summary = EvaluationSummary.from(results);

        scoreItemRepository.deleteBySubmissionId(submissionId);
        scoreItemRepository.flush();

        Instant now = Instant.now();
        int order = 0;
        for (ItemResult r : results) {
            ScoreItem item = new ScoreItem();
            item.setSubmission(submission);
            item.setDimensionCode(r.dimensionCode());
            item.setDimensionName(r.dimensionName());
            item.setItemCode(r.itemCode());
            item.setItemName(r.itemName());
            item.setWeight(r.weight());
            item.setScore(r.score());
            item.setAiScore(r.score());
            item.setMaxScore(r.maxScore());
            item.setEvidence(r.evidence());
            item.setComment(r.comment());
            item.setAiComment(r.comment());
            item.setSource(r.source());
            item.setConfidence(r.confidence());
            item.setSortOrder(r.sortOrder() == null ? order : r.sortOrder());
            item.setEvaluationStatus(r.evaluationStatus());
            item.setEvaluationReason(r.evaluationReason());
            scoreItemRepository.save(item);
            order++;
        }

        if (submission.getRubricVersion() == null && submission.getTask() != null) {
            submission.setRubricVersion(submission.getTask().getRubricVersion());
        }
        if (submission.getRubricSnapshot() == null && submission.getTask() != null) {
            submission.setRubricSnapshot(submission.getTask().getRubricJson());
        }
        submission.setStatus(SubmissionStatus.SCORED);
        submission.setTotalScore(summary.scoreAvailable() ? totalScore : null);
        submission.setEvaluatedAt(now);
        submission.setDurationMs(durationMs);
        submission.setSummaryText(summaryText);
        submissionRepository.save(submission);
    }

    @Transactional
    public void markFailed(Long submissionId, String reason) {
        submissionRepository.findById(submissionId).ifPresent(submission -> {
            if (submission.getStatus() == SubmissionStatus.QUEUED
                    || submission.getStatus() == SubmissionStatus.RUNNING) {
                submission.setStatus(SubmissionStatus.FAILED);
                submission.setSummaryText("评测失败：" + reason);
                submissionRepository.save(submission);
            }
        });
    }
}