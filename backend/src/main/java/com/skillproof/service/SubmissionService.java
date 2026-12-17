package com.skillproof.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.skillproof.domain.ReviewRecord;
import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.ScoreRevisionLog;
import com.skillproof.domain.Student;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.domain.TaskStatus;
import com.skillproof.domain.Teacher;
import com.skillproof.domain.TrainingTask;
import com.skillproof.domain.UserRole;
import com.skillproof.repo.EvidenceArtifactRepository;
import com.skillproof.repo.ReviewRecordRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.ScoreRevisionLogRepository;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TeacherRepository;
import com.skillproof.repo.TrainingTaskRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricCatalog;
import com.skillproof.service.rubric.RubricDimension;
import com.skillproof.web.ApiException;
import com.skillproof.web.dto.CreateSubmissionRequest;
import com.skillproof.web.dto.ReviewAdjustment;
import com.skillproof.web.dto.ReviewRequest;

@Service
public class SubmissionService {

    private static final String DEFAULT_REVIEW_REASON = "教师复核调整";

    private final SubmissionRepository submissionRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final TrainingTaskRepository taskRepository;
    private final StudentRepository studentRepository;
    private final TeacherRepository teacherRepository;
    private final EvaluationEngine evaluationEngine;
    private final RubricCatalog rubricCatalog;
    private final ReviewRecordRepository reviewRecordRepository;
    private final ScoreRevisionLogRepository scoreRevisionLogRepository;
    private final EvidenceArtifactRepository evidenceArtifactRepository;
    private final AuditService auditService;
    private final AccessScopeService accessScope;
    private final AiReviewService aiReviewService;
    private final RepoUrlPolicy repoUrlPolicy;

    public SubmissionService(SubmissionRepository submissionRepository,
                             ScoreItemRepository scoreItemRepository,
                             TrainingTaskRepository taskRepository,
                             StudentRepository studentRepository,
                             TeacherRepository teacherRepository,
                             EvaluationEngine evaluationEngine,
                             RubricCatalog rubricCatalog,
                             ReviewRecordRepository reviewRecordRepository,
                             ScoreRevisionLogRepository scoreRevisionLogRepository,
                             EvidenceArtifactRepository evidenceArtifactRepository,
                             AuditService auditService,
                             AccessScopeService accessScope,
                             AiReviewService aiReviewService,
                             RepoUrlPolicy repoUrlPolicy) {
        this.submissionRepository = submissionRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.taskRepository = taskRepository;
        this.studentRepository = studentRepository;
        this.teacherRepository = teacherRepository;
        this.evaluationEngine = evaluationEngine;
        this.rubricCatalog = rubricCatalog;
        this.reviewRecordRepository = reviewRecordRepository;
        this.scoreRevisionLogRepository = scoreRevisionLogRepository;
        this.evidenceArtifactRepository = evidenceArtifactRepository;
        this.auditService = auditService;
        this.accessScope = accessScope;
        this.aiReviewService = aiReviewService;
        this.repoUrlPolicy = repoUrlPolicy;
    }

    @Transactional
    public Map<String, Object> create(JwtUserPrincipal principal, Long taskId, CreateSubmissionRequest req) {
        Long studentId = principal.getStudentId();
        if (studentId == null) {
            throw ApiException.forbidden("仅学生账号可以提交实训任务");
        }
        TrainingTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> ApiException.notFound("实训任务不存在"));
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> ApiException.notFound("学生信息不存在"));

        if (!accessScope.studentInTargetScope(student, task)) {
            throw ApiException.forbidden("该任务不在你的目标班级范围内，禁止提交");
        }
        if (task.getStatus() == TaskStatus.DRAFT) {
            throw ApiException.badRequest("任务尚未发布，暂不可提交");
        }
        if (task.getStatus() == TaskStatus.ARCHIVED) {
            throw ApiException.badRequest("任务已归档，不可提交");
        }
        boolean expired = task.getDeadline() != null && Instant.now().isAfter(task.getDeadline());
        boolean lateAllowed = Boolean.TRUE.equals(task.getLateSubmissionAllowed());
        if (task.getStatus() == TaskStatus.CLOSED || expired) {
            if (!lateAllowed) {
                throw ApiException.badRequest("任务已截止，禁止提交");
            }
        }

        submissionRepository.supersedePrevious(taskId, studentId);

        try {
            repoUrlPolicy.validate(req.repoUrl());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }

        Submission submission = new Submission();
        submission.setTask(task);
        submission.setStudent(student);
        submission.setRepoUrl(req.repoUrl().trim());
        submission.setCommitId(req.commitId() == null || req.commitId().isBlank() ? null : req.commitId().trim());
        submission.setStatus(SubmissionStatus.QUEUED);
        submission.setSubmittedAt(Instant.now());
        submission.setRubricVersion(task.getRubricVersion() == null ? 1 : task.getRubricVersion());
        submission.setRubricSnapshot(task.getRubricJson());
        submission.setSuperseded(false);
        submission.setSubmittedLate(expired || task.getStatus() == TaskStatus.CLOSED);
        submission = submissionRepository.save(submission);

        final Long submissionId = submission.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evaluationEngine.evaluateAsync(submissionId);
                }
            });
        } else {
            evaluationEngine.evaluateAsync(submissionId);
        }

        auditService.record("SUBMISSION_CREATED", "CREATE", "submission", submissionId, "SUCCESS",
                "submission created", Map.of(
                        "taskId", taskId,
                        "taskCode", task.getCode(),
                        "late", submission.getSubmittedLate(),
                        "rubricVersion", submission.getRubricVersion()));
        return toSummary(submission);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(JwtUserPrincipal principal, Integer page, Integer size,
                                    String sortParam, String keyword, String statusParam,
                                    Long taskId, String className) {
        int pageNo = page == null ? 0 : Math.max(0, page);
        int pageSize = size == null ? 10 : Math.min(Math.max(1, size), 100);
        Sort sort = buildSort(sortParam);
        Pageable pageable = PageRequest.of(pageNo, pageSize, sort);

        Long studentId;
        if (principal.isTeacher()) {
            studentId = null;
        } else {
            studentId = principal.getStudentId();
            if (studentId == null) {
                throw ApiException.forbidden("当前账号未关联学生信息");
            }
        }
        List<Long> taskIds = accessScope.visibleSubmissionTaskIds(principal);
        if (!accessScope.isAdmin(principal) && taskIds != null && taskIds.isEmpty()) {
            return emptyPage(pageNo, pageSize);
        }
        SubmissionStatus status = parseStatus(statusParam);
        String kw = keyword == null || keyword.isBlank() ? null : "%" + keyword.trim().toLowerCase() + "%";
        String cls = className == null || className.isBlank() ? null : className.trim();

        Page<Submission> result = submissionRepository.search(studentId, status, taskId, taskIds, cls, kw, pageable);
        List<Map<String, Object>> content = new ArrayList<>();
        for (Submission s : result.getContent()) {
            Map<String, Object> summary = toSummary(s);
            List<Map<String, Object>> history = new ArrayList<>();
            if (s.getTask() != null && s.getStudent() != null) {
                for (Submission h : submissionRepository.findHistory(
                        s.getTask().getId(), s.getStudent().getId(), s.getId())) {
                    Map<String, Object> hm = toSummary(h);
                    hm.put("replacedBySubmissionId", s.getId());
                    history.add(hm);
                }
            }
            summary.put("history", history);
            content.add(summary);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        body.put("page", pageNo);
        body.put("size", pageSize);
        body.put("totalElements", result.getTotalElements());
        body.put("totalPages", result.getTotalPages());
        return body;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(JwtUserPrincipal principal, Long id) {
        Submission submission = submissionRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("提交记录不存在"));
        assertCanView(principal, submission);
        if (principal.isTeacher()) {
            accessScope.assertTeacherTaskAccess(principal, submission.getTask());
        } else {
            TrainingTask task = submission.getTask();
            Student student = accessScope.studentOf(principal);
            if (task == null
                    || task.getStatus() == TaskStatus.DRAFT
                    || !accessScope.studentInTargetScope(student, task)) {
                throw ApiException.forbidden("无权查看该任务下的提交");
            }
        }
        return toDetail(principal, submission);
    }

    @Transactional
    public Map<String, Object> review(JwtUserPrincipal principal, Long id, ReviewRequest request) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以复核评分");
        }
        Submission submission = submissionRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("提交记录不存在"));
        if (submission.getStatus() != SubmissionStatus.SCORED) {
            throw ApiException.badRequest("只有处于「待复核」状态的提交可以复核");
        }
        Teacher reviewer = principal.getTeacherId() == null ? null
                : teacherRepository.findById(principal.getTeacherId()).orElse(null);
        if (reviewer == null) {
            throw ApiException.forbidden("当前教师账号信息无效，无法复核");
        }
        TrainingTask task = submission.getTask();
        if (!canReviewTask(principal, reviewer, task)) {
            throw ApiException.forbidden("无权复核该任务：不在你的任课/班级范围内");
        }

        double fromScore = submission.getFinalScore() != null ? submission.getFinalScore()
                : (submission.getTotalScore() != null ? submission.getTotalScore() : 0.0);

        List<ScoreItem> items = scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(id);
        Map<Long, ScoreItem> itemMap = new LinkedHashMap<>();
        for (ScoreItem item : items) {
            if (item.getAiScore() == null) {
                item.setAiScore(item.getScore());
            }
            if (item.getAiComment() == null) {
                item.setAiComment(item.getComment());
            }
            itemMap.put(item.getId(), item);
        }

        int changedCount = 0;
        List<ScoreRevisionLog> revisions = new ArrayList<>();
        if (request.adjustments() != null) {
            for (ReviewAdjustment adj : request.adjustments()) {
                if (adj.itemId() == null) {
                    continue;
                }
                ScoreItem item = itemMap.get(adj.itemId());
                if (item == null) {
                    throw ApiException.badRequest("评分项不属于该提交：" + adj.itemId());
                }
                if (adj.score() != null) {
                    double max = item.getMaxScore() == null ? 0 : item.getMaxScore();
                    double newScore = Math.max(0, Math.min(adj.score(), max));
                    newScore = round1(newScore);
                    Double oldScore = item.getScore();
                    if (oldScore == null || Math.abs(oldScore - newScore) > 0.0001) {
                        item.setScore(newScore);
                        ScoreRevisionLog log = new ScoreRevisionLog();
                        log.setSubmissionId(id);
                        log.setScoreItemId(item.getId());
                        log.setItemCode(item.getItemCode());
                        log.setItemName(item.getItemName());
                        log.setDimensionName(item.getDimensionName());
                        log.setReviewerId(reviewer.getId());
                        log.setReviewerName(reviewer.getName());
                        log.setOldScore(oldScore);
                        log.setNewScore(newScore);
                        log.setReason(adj.reason() == null || adj.reason().isBlank()
                                ? DEFAULT_REVIEW_REASON : adj.reason().trim());
                        log.setCreatedAt(Instant.now());
                        revisions.add(log);
                        changedCount++;
                    }
                }
                if (adj.comment() != null && !adj.comment().isBlank()) {
                    item.setComment(adj.comment().trim());
                }
                scoreItemRepository.save(item);
            }
        }

        double finalScore = 0.0;
        for (ScoreItem item : items) {
            finalScore += item.getScore() == null ? 0 : item.getScore();
        }
        finalScore = round1(finalScore);

        submission.setStatus(SubmissionStatus.REVIEWED);
        submission.setFinalScore(finalScore);
        submission.setReviewer(reviewer);
        submission.setReviewComment(request.comment() == null ? null : request.comment().trim());
        submission.setReviewedAt(Instant.now());
        submissionRepository.save(submission);

        if (!revisions.isEmpty()) {
            scoreRevisionLogRepository.saveAll(revisions);
        }
        ReviewRecord record = new ReviewRecord();
        record.setSubmissionId(id);
        record.setTaskId(task == null ? null : task.getId());
        record.setReviewerId(reviewer.getId());
        record.setReviewerName(reviewer.getName());
        record.setFinalScore(finalScore);
        record.setComment(request.comment());
        record.setCreatedAt(Instant.now());
        reviewRecordRepository.save(record);

        auditService.record("REVIEW_SUBMITTED", "REVIEW", "submission", id, "SUCCESS",
                "teacher review submitted", Map.of(
                        "fromScore", round1(fromScore),
                        "toScore", finalScore,
                        "adjustmentCount", changedCount,
                        "itemCount", items.size()));

        return toDetail(principal, submission);
    }

    public Map<String, Object> toSummary(Submission s) {
        Map<String, Object> m = new LinkedHashMap<>();
        Student st = s.getStudent();
        TrainingTask t = s.getTask();
        m.put("id", s.getId());
        m.put("studentId", st != null ? st.getId() : null);
        m.put("studentName", st != null ? st.getName() : null);
        m.put("studentNo", st != null ? st.getStudentNo() : null);
        m.put("className", st != null ? st.getClassName() : null);
        m.put("avatarColor", st != null ? st.getAvatarColor() : null);
        m.put("taskId", t != null ? t.getId() : null);
        m.put("taskTitle", t != null ? t.getTitle() : null);
        m.put("taskCode", t != null ? t.getCode() : null);
        m.put("submittedAt", s.getSubmittedAt());
        m.put("status", s.getStatus().name());
        m.put("statusLabel", statusLabel(s.getStatus()));
        long autoScoredCount = scoreItemRepository.countAutoScored(s.getId());
        long manualRequiredCount = scoreItemRepository.countManualRequired(s.getId());
        long mockItemCount = scoreItemRepository.countMockItems(s.getId());
        boolean scoredStatus = s.getStatus() == SubmissionStatus.SCORED || s.getStatus() == SubmissionStatus.REVIEWED;
        Double aiTotalScore = autoScoredCount > 0 ? s.getTotalScore() : null;
        m.put("score", s.getFinalScore() != null ? s.getFinalScore() : aiTotalScore);
        m.put("totalScore", aiTotalScore);
        m.put("finalScore", s.getFinalScore());
        m.put("superseded", Boolean.TRUE.equals(s.getSuperseded()));
        m.put("submittedLate", Boolean.TRUE.equals(s.getSubmittedLate()));
        m.put("rubricVersion", s.getRubricVersion());
        m.put("evidenceCount", scoreItemRepository.countBySubmissionId(s.getId()));
        m.put("artifactCount", evidenceArtifactRepository.countBySubmissionId(s.getId()));
        m.put("autoScoredCount", autoScoredCount);
        m.put("manualRequiredCount", manualRequiredCount);
        m.put("scoreAvailable", scoredStatus && autoScoredCount > 0);
        m.put("mockData", mockItemCount > 0);
        return m;
    }

    Map<String, Object> toDetail(JwtUserPrincipal principal, Submission s) {
        Map<String, Object> m = new LinkedHashMap<>(toSummary(s));
        Student st = s.getStudent();
        TrainingTask t = s.getTask();
        m.put("repoUrl", s.getRepoUrl());
        m.put("commitId", s.getCommitId());
        m.put("evaluatedAt", s.getEvaluatedAt());
        m.put("durationMs", s.getDurationMs());
        m.put("summaryText", s.getSummaryText());
        m.put("reviewComment", s.getReviewComment());
        m.put("reviewedAt", s.getReviewedAt());
        m.put("reviewerName", s.getReviewer() != null ? s.getReviewer().getName() : null);
        boolean scoreAvailable = Boolean.TRUE.equals(m.get("scoreAvailable"));
        m.put("aiTotalScore", scoreAvailable ? s.getTotalScore() : null);
        m.put("rubricSnapshotAvailable", s.getRubricSnapshot() != null);
        if (st != null) {
            Map<String, Object> studentInfo = new LinkedHashMap<>();
            studentInfo.put("id", st.getId());
            studentInfo.put("name", st.getName());
            studentInfo.put("studentNo", st.getStudentNo());
            studentInfo.put("className", st.getClassName());
            studentInfo.put("avatarColor", st.getAvatarColor());
            m.put("student", studentInfo);
        }
        if (t != null) {
            Map<String, Object> taskInfo = new LinkedHashMap<>();
            taskInfo.put("id", t.getId());
            taskInfo.put("code", t.getCode());
            taskInfo.put("title", t.getTitle());
            taskInfo.put("maxScore", t.getMaxScore());
            taskInfo.put("track", t.getTrack());
            taskInfo.put("difficulty", t.getDifficulty());
            taskInfo.put("rubricVersion", t.getRubricVersion());
            taskInfo.put("ownerTeacherId", t.getOwnerTeacherId());
            m.put("task", taskInfo);
        }

        boolean canReview = false;
        if (principal.isTeacher() && s.getStatus() == SubmissionStatus.SCORED) {
            if (principal.getRole() == UserRole.ADMIN) {
                canReview = true;
            } else if (principal.getTeacherId() != null && t != null) {
                Teacher reviewer = teacherRepository.findById(principal.getTeacherId()).orElse(null);
                canReview = reviewer != null && canReviewTask(principal, reviewer, t);
            }
        }
        m.put("canReview", canReview);

        String rubricJson = s.getRubricSnapshot() != null ? s.getRubricSnapshot()
                : (t != null ? t.getRubricJson() : null);
        Map<String, String> colorByCode = new LinkedHashMap<>();
        Map<String, Integer> weightByCode = new LinkedHashMap<>();
        if (rubricJson != null) {
            try {
                Rubric rubric = rubricCatalog.parse(rubricJson);
                for (RubricDimension d : rubric.dimensions()) {
                    colorByCode.put(d.code(), d.color());
                    weightByCode.put(d.code(), d.weight());
                }
            } catch (Exception ignore) {
                // rubric 解析失败不影响详情展示
            }
        }

        List<ScoreItem> items = scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(s.getId());
        List<Map<String, Object>> itemList = new ArrayList<>();
        Map<String, Map<String, Object>> dimensions = new LinkedHashMap<>();
        for (ScoreItem item : items) {
            Map<String, Object> im = new LinkedHashMap<>();
            im.put("id", item.getId());
            im.put("dimensionCode", item.getDimensionCode());
            im.put("dimensionName", item.getDimensionName());
            im.put("itemCode", item.getItemCode());
            im.put("itemName", item.getItemName());
            im.put("weight", item.getWeight());
            im.put("score", item.getScore());
            im.put("aiScore", item.getAiScore());
            im.put("scoreDiff", diff(item.getAiScore(), item.getScore()));
            im.put("maxScore", item.getMaxScore());
            im.put("evidence", item.getEvidence());
            im.put("comment", item.getComment());
            im.put("aiComment", item.getAiComment());
            im.put("source", item.getSource());
            im.put("confidence", item.getConfidence());
            im.put("sortOrder", item.getSortOrder());
            im.put("evaluationStatus", item.getEvaluationStatus() == null ? "AUTO_EVALUATED" : item.getEvaluationStatus());
            im.put("evaluationReason", item.getEvaluationReason());
            itemList.add(im);

            Map<String, Object> dim = dimensions.computeIfAbsent(item.getDimensionCode(), k -> {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("code", item.getDimensionCode());
                d.put("name", item.getDimensionName());
                d.put("color", colorByCode.getOrDefault(item.getDimensionCode(), "#6366f1"));
                d.put("weight", weightByCode.getOrDefault(item.getDimensionCode(), item.getWeight()));
                d.put("score", 0.0);
                d.put("aiScore", 0.0);
                d.put("max", 0.0);
                return d;
            });
            dim.put("score", (Double) dim.get("score") + (item.getScore() == null ? 0 : item.getScore()));
            dim.put("aiScore", (Double) dim.get("aiScore") + (item.getAiScore() == null ? 0 : item.getAiScore()));
            dim.put("max", (Double) dim.get("max") + (item.getMaxScore() == null ? 0 : item.getMaxScore()));
        }
        List<Map<String, Object>> dimensionList = new ArrayList<>();
        for (Map<String, Object> dim : dimensions.values()) {
            double max = (Double) dim.get("max");
            double score = (Double) dim.get("score");
            double aiScore = (Double) dim.get("aiScore");
            dim.put("score", round1(score));
            dim.put("aiScore", round1(aiScore));
            dim.put("max", round1(max));
            dim.put("percent", max > 0 ? Math.round(score / max * 1000.0) / 10.0 : 0.0);
            dimensionList.add(dim);
        }
        m.put("scoreItems", itemList);
        m.put("dimensions", dimensionList);

        List<Map<String, Object>> history = new ArrayList<>();
        for (ReviewRecord r : reviewRecordRepository.findBySubmissionIdOrderByCreatedAtDesc(s.getId())) {
            Map<String, Object> hm = new LinkedHashMap<>();
            hm.put("id", r.getId());
            hm.put("reviewerName", r.getReviewerName());
            hm.put("finalScore", r.getFinalScore());
            hm.put("comment", r.getComment());
            hm.put("createdAt", r.getCreatedAt());
            history.add(hm);
        }
        m.put("reviewHistory", history);

        List<Map<String, Object>> revisionList = new ArrayList<>();
        for (ScoreRevisionLog r : scoreRevisionLogRepository.findBySubmissionIdOrderByCreatedAtDesc(s.getId())) {
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("id", r.getId());
            rm.put("itemName", r.getItemName());
            rm.put("dimensionName", r.getDimensionName());
            rm.put("oldScore", r.getOldScore());
            rm.put("newScore", r.getNewScore());
            rm.put("reason", r.getReason());
            rm.put("reviewerName", r.getReviewerName());
            rm.put("createdAt", r.getCreatedAt());
            revisionList.add(rm);
        }
        m.put("scoreRevisions", revisionList);
        m.put("aiReview", aiReviewService.getForDetail(principal, s.getId()));
        return m;
    }

    private Map<String, Object> emptyPage(int pageNo, int pageSize) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", List.of());
        body.put("page", pageNo);
        body.put("size", pageSize);
        body.put("totalElements", 0);
        body.put("totalPages", 0);
        return body;
    }

    private boolean canReviewTask(JwtUserPrincipal principal, Teacher reviewer, TrainingTask task) {
        if (principal != null && principal.getRole() == UserRole.ADMIN) {
            return true;
        }
        return accessScope.teacherCanSeeTask(reviewer, task);
    }

    private void assertCanView(JwtUserPrincipal principal, Submission submission) {
        if (principal.isTeacher()) {
            return;
        }
        Long studentId = principal.getStudentId();
        if (studentId == null || submission.getStudent() == null
                || !studentId.equals(submission.getStudent().getId())) {
            throw ApiException.forbidden("无权查看其他学生的提交");
        }
    }

    private Sort buildSort(String sortParam) {
        String property = "submittedAt";
        Sort.Direction direction = Sort.Direction.DESC;
        if (sortParam != null && !sortParam.isBlank()) {
            String[] parts = sortParam.split(",");
            String prop = parts[0].trim();
            property = switch (prop) {
                case "submittedAt", "totalScore", "finalScore", "id" -> prop;
                case "score" -> "finalScore";
                default -> "submittedAt";
            };
            if (parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim())) {
                direction = Sort.Direction.ASC;
            }
        }
        return Sort.by(direction, property);
    }

    private Double pickScore(Submission s) {
        if (s.getFinalScore() != null) {
            return s.getFinalScore();
        }
        return s.getTotalScore();
    }

    private Double diff(Double ai, Double current) {
        if (ai == null || current == null) {
            return null;
        }
        return round1(current - ai);
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private SubmissionStatus parseStatus(String statusParam) {
        if (statusParam == null || statusParam.isBlank() || "ALL".equalsIgnoreCase(statusParam)) {
            return null;
        }
        try {
            return SubmissionStatus.valueOf(statusParam.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("无效的状态筛选：" + statusParam);
        }
    }

    public static String statusLabel(SubmissionStatus status) {
        return switch (status) {
            case QUEUED -> "排队中";
            case RUNNING -> "评测中";
            case SCORED -> "待复核";
            case REVIEWED -> "已复核";
            case FAILED -> "评测失败";
        };
    }
}