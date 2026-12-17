package com.skillproof.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.AiReview;
import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.domain.Teacher;
import com.skillproof.repo.AiReviewRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TeacherRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.ai.AiReviewDraft;
import com.skillproof.service.ai.AiReviewFingerprint;
import com.skillproof.service.ai.AiReviewInput;
import com.skillproof.service.ai.AiReviewOutputValidator;
import com.skillproof.service.ai.OpenAiCompatibleAiReviewClient;
import com.skillproof.service.ai.TemplateAiReviewClient;
import com.skillproof.web.ApiException;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI 复盘服务：生成可审核的复盘草稿、教师审批、按角色返回。
 * 约束：仅 SCORED/REVIEWED 可生成/审批；模型调用在事务外；输出做结构校验；评分变更后复盘过期；
 * AI 复盘不修改 score / finalScore / 通过状态；未审批或已过期草稿不展示给学生。
 */
@Service
public class AiReviewService {

    private static final Logger log = LoggerFactory.getLogger(AiReviewService.class);
    private static final String PROMPT_VERSION = "v1";

    private final SubmissionRepository submissionRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final AiReviewRepository aiReviewRepository;
    private final TeacherRepository teacherRepository;
    private final AccessScopeService accessScope;
    private final AuditService auditService;
    private final AiReviewDataLoader dataLoader;
    private final TemplateAiReviewClient templateClient;
    private final OpenAiCompatibleAiReviewClient modelClient;

    private final ObjectMapper mapper = JsonMapper.builder().build();

    public AiReviewService(SubmissionRepository submissionRepository,
                           ScoreItemRepository scoreItemRepository,
                           AiReviewRepository aiReviewRepository,
                           TeacherRepository teacherRepository,
                           AccessScopeService accessScope,
                           AuditService auditService,
                           AiReviewDataLoader dataLoader,
                           TemplateAiReviewClient templateClient,
                           OpenAiCompatibleAiReviewClient modelClient) {
        this.submissionRepository = submissionRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.aiReviewRepository = aiReviewRepository;
        this.teacherRepository = teacherRepository;
        this.accessScope = accessScope;
        this.auditService = auditService;
        this.dataLoader = dataLoader;
        this.templateClient = templateClient;
        this.modelClient = modelClient;
    }

    /** 生成/重新生成草稿：数据准备与落库各自成事务，模型 HTTP 调用在事务之外。 */
    public Map<String, Object> generate(JwtUserPrincipal principal, Long submissionId) {
        AiReviewDataLoader.Context ctx = dataLoader.prepare(principal, submissionId);
        ModelOutcome outcome = modelReview(ctx.input());

        AiReview entity = new AiReview();
        entity.setSubmissionId(submissionId);
        entity.setStatus("DRAFT");
        entity.setModel(outcome.modelName());
        entity.setPromptVersion(PROMPT_VERSION);
        entity.setContentJson(toJson(draftToContent(outcome.draft(), outcome.source(), outcome.fallbackReason())));
        entity.setScoreFingerprint(ctx.fingerprint());
        entity.setCreatedAt(Instant.now());
        entity = aiReviewRepository.save(entity);

        auditService.record("AI_REVIEW_GENERATED", "GENERATE", "submission", submissionId, "SUCCESS",
                "ai review generated", Map.of("source", outcome.source(), "model", outcome.modelName()));
        return toView(entity, ctx.fingerprint());
    }

    @Transactional
    public Map<String, Object> approve(JwtUserPrincipal principal, Long submissionId) {
        Submission submission = submissionRepository.findById(submissionId)
                .orElseThrow(() -> ApiException.notFound("提交记录不存在"));
        assertTeacherStatus(principal, submission);

        AiReview draft = aiReviewRepository
                .findFirstBySubmissionIdAndStatusOrderByCreatedAtDesc(submissionId, "DRAFT")
                .orElseThrow(() -> ApiException.badRequest("没有可审批的 AI 复盘草稿，请先生成"));
        String currentFp = fingerprintOf(submission);
        if (draft.getScoreFingerprint() == null || !draft.getScoreFingerprint().equals(currentFp)) {
            throw ApiException.badRequest("评分已变更，旧 AI 复盘已过期，请重新生成后再审批");
        }
        draft.setStatus("APPROVED");
        draft.setApprovedBy(teacherName(principal));
        draft.setApprovedAt(Instant.now());
        draft = aiReviewRepository.save(draft);

        auditService.record("AI_REVIEW_APPROVED", "APPROVE", "submission", submissionId, "SUCCESS",
                "ai review approved", Map.of("reviewId", draft.getId()));
        return toView(draft, currentFp);
    }

    /**
     * 提交详情展示：教师可见最新草稿/已审批（含过期标记）；学生仅可见已审批且未过期的复盘。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getForDetail(JwtUserPrincipal principal, Long submissionId) {
        Submission submission = submissionRepository.findById(submissionId).orElse(null);
        if (submission == null) {
            return null;
        }
        String currentFp = fingerprintOf(submission);
        if (principal != null && principal.isTeacher()) {
            return aiReviewRepository.findFirstBySubmissionIdOrderByCreatedAtDesc(submissionId)
                    .map(e -> toView(e, currentFp)).orElse(null);
        }
        AiReview approved = aiReviewRepository
                .findFirstBySubmissionIdAndStatusOrderByCreatedAtDesc(submissionId, "APPROVED").orElse(null);
        if (approved == null) {
            return null;
        }
        if (currentFp == null
                || approved.getScoreFingerprint() == null
                || AiReviewFingerprint.isExpired(approved.getScoreFingerprint(), currentFp)) {
            return null;
        }
        return toView(approved, currentFp);
    }

    private record ModelOutcome(AiReviewDraft draft, String source, String modelName, String fallbackReason) {
    }

    private ModelOutcome modelReview(AiReviewInput input) {
        Set<String> allowedRefs = allowedRefs(input);
        if (modelClient.isConfigured()) {
            try {
                AiReviewDraft draft = modelClient.generate(input);
                AiReviewOutputValidator.validate(draft, allowedRefs);
                return new ModelOutcome(draft, "MODEL", modelClient.modelName(), null);
            } catch (Exception e) {
                log.warn("ai review model rejected submissionId not logged; reason={}", brief(e.getMessage()));
                AiReviewDraft draft = templateClient.generate(input);
                return new ModelOutcome(draft, "TEMPLATE", "template-fallback",
                        "模型输出校验或调用失败，已回退模板：" + brief(e.getMessage()));
            }
        }
        AiReviewDraft draft = templateClient.generate(input);
        return new ModelOutcome(draft, "TEMPLATE", "template-fallback", modelClient.disabledReason());
    }

    private Set<String> allowedRefs(AiReviewInput input) {
        Set<String> refs = new HashSet<>();
        if (input.items() != null) {
            for (AiReviewInput.ScoreItemView it : input.items()) {
                if (it.itemCode() != null && !it.itemCode().isBlank()) {
                    refs.add(it.itemCode());
                }
            }
        }
        if (input.evidenceFiles() != null) {
            refs.addAll(input.evidenceFiles());
        }
        return refs;
    }

    private void assertTeacherStatus(JwtUserPrincipal principal, Submission submission) {
        if (principal == null || !principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以操作 AI 复盘");
        }
        accessScope.assertTeacherTaskAccess(principal, submission.getTask());
        SubmissionStatus status = submission.getStatus();
        if (status != SubmissionStatus.SCORED && status != SubmissionStatus.REVIEWED) {
            throw ApiException.badRequest("提交尚未完成评测（当前状态："
                    + SubmissionService.statusLabel(status) + "），不能审批 AI 复盘");
        }
    }

    private String fingerprintOf(Submission submission) {
        List<ScoreItem> items = scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(submission.getId());
        return AiReviewFingerprint.compute(submission.getRubricVersion(), submission.getTotalScore(), items);
    }

    private String teacherName(JwtUserPrincipal principal) {
        if (principal != null && principal.getTeacherId() != null) {
            Teacher t = teacherRepository.findById(principal.getTeacherId()).orElse(null);
            if (t != null && t.getName() != null) {
                return t.getName();
            }
        }
        return "教师";
    }

    private Map<String, Object> draftToContent(AiReviewDraft draft, String source, String fallbackReason) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("summary", draft.summary());
        content.put("strengths", pointsToList(draft.strengths()));
        content.put("weaknesses", pointsToList(draft.weaknesses()));
        content.put("nextSteps", draft.nextSteps());
        content.put("confidence", draft.confidence());
        content.put("source", source);
        if (fallbackReason != null) {
            content.put("fallbackReason", fallbackReason);
        }
        return content;
    }

    private List<Map<String, Object>> pointsToList(List<AiReviewDraft.Point> points) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (points == null) {
            return list;
        }
        for (AiReviewDraft.Point p : points) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("text", p.text());
            m.put("ref", p.ref());
            list.add(m);
        }
        return list;
    }

    private String toJson(Map<String, Object> content) {
        try {
            return mapper.writeValueAsString(content);
        } catch (Exception e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toView(AiReview entity, String currentFingerprint) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", entity.getId());
        result.put("status", entity.getStatus());
        result.put("model", entity.getModel());
        result.put("promptVersion", entity.getPromptVersion());
        result.put("createdAt", entity.getCreatedAt());
        result.put("approvedBy", entity.getApprovedBy());
        result.put("approvedAt", entity.getApprovedAt());
        boolean expired = AiReviewFingerprint.isExpired(entity.getScoreFingerprint(), currentFingerprint);
        result.put("expired", expired);
        Map<String, Object> content;
        try {
            content = mapper.readValue(entity.getContentJson(), Map.class);
        } catch (Exception e) {
            content = new LinkedHashMap<>();
        }
        result.put("content", content);
        result.put("source", content.get("source"));
        result.put("fallbackReason", content.get("fallbackReason"));
        return result;
    }

    private String brief(String message) {
        if (message == null) {
            return "未知错误";
        }
        return message.length() > 200 ? message.substring(0, 200) : message;
    }
}