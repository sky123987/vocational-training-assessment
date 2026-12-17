package com.skillproof.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.EvidenceArtifact;
import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.domain.TrainingTask;
import com.skillproof.repo.EvidenceArtifactRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.ai.AiReviewFingerprint;
import com.skillproof.service.ai.AiReviewInput;
import com.skillproof.service.evidence.EvidenceStorage;
import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricCatalog;
import com.skillproof.service.rubric.RubricDimension;
import com.skillproof.service.rubric.RubricItem;
import com.skillproof.web.ApiException;

/**
 * AI 复盘的数据准备（在只读事务内完成，避免把外部模型 HTTP 调用包在数据库事务里）：
 * 校验教师权限与提交状态、构建精简输入、计算评分指纹。返回的均为脱离实体事务的普通数据。
 */
@Component
public class AiReviewDataLoader {

    private static final int MAX_LOG_EXCERPT = 1500;
    private static final int MAX_EVIDENCE_FILES = 20;

    private final SubmissionRepository submissionRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final EvidenceArtifactRepository evidenceArtifactRepository;
    private final EvidenceStorage evidenceStorage;
    private final RubricCatalog rubricCatalog;
    private final AccessScopeService accessScope;

    public AiReviewDataLoader(SubmissionRepository submissionRepository,
                              ScoreItemRepository scoreItemRepository,
                              EvidenceArtifactRepository evidenceArtifactRepository,
                              EvidenceStorage evidenceStorage,
                              RubricCatalog rubricCatalog,
                              AccessScopeService accessScope) {
        this.submissionRepository = submissionRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.evidenceArtifactRepository = evidenceArtifactRepository;
        this.evidenceStorage = evidenceStorage;
        this.rubricCatalog = rubricCatalog;
        this.accessScope = accessScope;
    }

    public record Context(Long submissionId, AiReviewInput input, String fingerprint) {
    }

    @Transactional(readOnly = true)
    public Context prepare(JwtUserPrincipal principal, Long submissionId) {
        Submission submission = submissionRepository.findById(submissionId)
                .orElseThrow(() -> ApiException.notFound("提交记录不存在"));
        if (principal == null || !principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以操作 AI 复盘");
        }
        accessScope.assertTeacherTaskAccess(principal, submission.getTask());
        SubmissionStatus status = submission.getStatus();
        if (status != SubmissionStatus.SCORED && status != SubmissionStatus.REVIEWED) {
            throw ApiException.badRequest("提交尚未完成评测（当前状态："
                    + SubmissionService.statusLabel(status) + "），不能生成 AI 复盘");
        }
        AiReviewInput input = buildInput(submission);
        List<ScoreItem> items = scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(submissionId);
        String fingerprint = AiReviewFingerprint.compute(
                submission.getRubricVersion(), submission.getTotalScore(), items);
        return new Context(submissionId, input, fingerprint);
    }

    private AiReviewInput buildInput(Submission submission) {
        TrainingTask task = submission.getTask();
        String rubricJson = submission.getRubricSnapshot() != null ? submission.getRubricSnapshot()
                : (task != null ? task.getRubricJson() : null);

        Map<String, String> metricByKey = new HashMap<>();
        String rubricTitle = task != null ? task.getTitle() : "实训任务";
        if (rubricJson != null) {
            try {
                Rubric rubric = rubricCatalog.parse(rubricJson);
                if (rubric.title() != null && !rubric.title().isBlank()) {
                    rubricTitle = rubric.title();
                }
                for (RubricDimension d : rubric.dimensions()) {
                    for (RubricItem it : d.items()) {
                        metricByKey.put(d.code() + "::" + it.code(), it.metric());
                        metricByKey.putIfAbsent(it.code(), it.metric());
                    }
                }
            } catch (Exception ignore) {
                // rubric 解析失败时降级为仅使用评分项
            }
        }

        List<ScoreItem> scoreItems = scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(submission.getId());
        List<AiReviewInput.ScoreItemView> views = new ArrayList<>();
        for (ScoreItem si : scoreItems) {
            String metric = metricByKey.get(si.getDimensionCode() + "::" + si.getItemCode());
            if (metric == null) {
                metric = metricByKey.get(si.getItemCode());
            }
            views.add(new AiReviewInput.ScoreItemView(
                    si.getDimensionName(), si.getItemName(), si.getItemCode(),
                    metric,
                    si.getScore(), si.getMaxScore(),
                    si.getEvaluationStatus() == null ? "AUTO_EVALUATED" : si.getEvaluationStatus(),
                    si.getAiComment() != null ? si.getAiComment() : si.getComment(),
                    si.getSource()));
        }

        List<EvidenceArtifact> artifacts = evidenceArtifactRepository
                .findBySubmissionIdOrderByCreatedAtAsc(submission.getId());
        List<String> evidenceFiles = new ArrayList<>();
        for (EvidenceArtifact a : artifacts) {
            if (evidenceFiles.size() >= MAX_EVIDENCE_FILES) {
                break;
            }
            if (a.getFileName() != null) {
                evidenceFiles.add(a.getFileName());
            }
        }
        String buildLog = readArtifactExcerpt(artifacts, "build.log");
        String testReport = readArtifactExcerpt(artifacts, "test-report.txt");

        double total = submission.getTotalScore() != null ? submission.getTotalScore()
                : (submission.getFinalScore() != null ? submission.getFinalScore() : 0.0);

        return new AiReviewInput(
                task != null ? task.getCode() : "",
                task != null ? task.getTitle() : "",
                rubricTitle,
                total,
                views,
                evidenceFiles,
                buildLog,
                testReport);
    }

    private String readArtifactExcerpt(List<EvidenceArtifact> artifacts, String fileName) {
        for (EvidenceArtifact a : artifacts) {
            if (fileName.equals(a.getFileName())) {
                try {
                    byte[] data = evidenceStorage.read(a.getStorageKey());
                    String text = new String(data, StandardCharsets.UTF_8);
                    return text.length() > MAX_LOG_EXCERPT ? text.substring(0, MAX_LOG_EXCERPT) + "…（已截断）" : text;
                } catch (Exception e) {
                    return "";
                }
            }
        }
        return "";
    }
}