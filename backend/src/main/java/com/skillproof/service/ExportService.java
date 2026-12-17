package com.skillproof.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.repo.EvidenceArtifactRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.security.JwtUserPrincipal;

@Service
public class ExportService {

    private final SubmissionRepository submissionRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final EvidenceArtifactRepository evidenceArtifactRepository;
    private final AccessScopeService accessScope;

    public ExportService(SubmissionRepository submissionRepository,
                         ScoreItemRepository scoreItemRepository,
                         EvidenceArtifactRepository evidenceArtifactRepository,
                         AccessScopeService accessScope) {
        this.submissionRepository = submissionRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.evidenceArtifactRepository = evidenceArtifactRepository;
        this.accessScope = accessScope;
    }

    @Transactional(readOnly = true)
    public byte[] exportSubmissionsCsv(JwtUserPrincipal principal, Long taskId, String className, String statusParam) {
        SubmissionStatus status = null;
        if (statusParam != null && !statusParam.isBlank() && !"ALL".equalsIgnoreCase(statusParam)) {
            status = SubmissionStatus.valueOf(statusParam.trim().toUpperCase());
        }
        String cls = className == null || className.isBlank() ? null : className.trim();
        List<Long> taskIds = accessScope.visibleTaskIds(principal);
        boolean scopedEmpty = principal.isTeacher() && !accessScope.isAdmin(principal) && taskIds != null && taskIds.isEmpty();

        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF');
        sb.append("任务编号,任务标题,学生姓名,学号,班级,提交时间,状态,数据来源,AI初评分,教师终评分,自动评分项数,待人工评分项数,评分细项数,证据文件数,复核教师,复核时间,复核意见,是否补交,是否最新\n");
        if (scopedEmpty) {
            return sb.toString().getBytes(StandardCharsets.UTF_8);
        }
        List<Submission> submissions = submissionRepository.search(null, status, taskId, taskIds, cls, null,
                PageRequest.of(0, 10000, Sort.by(Sort.Direction.ASC, "submittedAt"))).getContent();

        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(ZoneId.systemDefault());
        for (Submission s : submissions) {
            String submittedAt = s.getSubmittedAt() == null ? "" : fmt.format(s.getSubmittedAt());
            String reviewedAt = s.getReviewedAt() == null ? "" : fmt.format(s.getReviewedAt());
            long scoreItemCount = scoreItemRepository.countBySubmissionId(s.getId());
            long artifactCount = evidenceArtifactRepository.countBySubmissionId(s.getId());
            long autoCount = scoreItemRepository.countAutoScored(s.getId());
            long manualCount = scoreItemRepository.countManualRequired(s.getId());
            long mockCount = scoreItemRepository.countMockItems(s.getId());
            String dataSource = mockCount > 0 ? "MOCK模拟" : (autoCount > 0 ? "AUTO" : "MANUAL");
            Object aiScore = autoCount > 0 ? s.getTotalScore() : "";
            sb.append(csv(s.getTask() == null ? "" : s.getTask().getCode())).append(',')
                    .append(csv(s.getTask() == null ? "" : s.getTask().getTitle())).append(',')
                    .append(csv(s.getStudent() == null ? "" : s.getStudent().getName())).append(',')
                    .append(csv(s.getStudent() == null ? "" : s.getStudent().getStudentNo())).append(',')
                    .append(csv(s.getStudent() == null ? "" : s.getStudent().getClassName())).append(',')
                    .append(csv(submittedAt)).append(',')
                    .append(csv(SubmissionService.statusLabel(s.getStatus()))).append(',')
                    .append(csv(dataSource)).append(',')
                    .append(aiScore == null ? "" : aiScore).append(',')
                    .append(s.getFinalScore() == null ? "" : s.getFinalScore()).append(',')
                    .append(autoCount).append(',')
                    .append(manualCount).append(',')
                    .append(scoreItemCount).append(',')
                    .append(artifactCount).append(',')
                    .append(csv(s.getReviewer() == null ? "" : s.getReviewer().getName())).append(',')
                    .append(csv(reviewedAt)).append(',')
                    .append(csv(s.getReviewComment() == null ? "" : s.getReviewComment())).append(',')
                    .append(Boolean.TRUE.equals(s.getSubmittedLate()) ? "是" : "否").append(',')
                    .append(Boolean.TRUE.equals(s.getSuperseded()) ? "否" : "是").append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    public String fileName() {
        return "skillproof_submissions_" + Instant.now().toEpochMilli() + ".csv";
    }

    private String csv(String value) {
        if (value == null) {
            return "";
        }
        String v = value.replace("\"", "\"\"");
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v + "\"";
        }
        return v;
    }
}