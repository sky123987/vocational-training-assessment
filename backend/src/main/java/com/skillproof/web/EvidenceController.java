package com.skillproof.web;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.EvidenceArtifact;
import com.skillproof.domain.Submission;
import com.skillproof.domain.TaskStatus;
import com.skillproof.repo.EvidenceArtifactRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.AccessScopeService;
import com.skillproof.service.evidence.EvidenceStorage;

@RestController
@RequestMapping("/api")
@Transactional(readOnly = true)
public class EvidenceController {

    private final EvidenceArtifactRepository evidenceRepository;
    private final SubmissionRepository submissionRepository;
    private final AccessScopeService accessScope;
    private final EvidenceStorage evidenceStorage;

    public EvidenceController(EvidenceArtifactRepository evidenceRepository,
                              SubmissionRepository submissionRepository,
                              AccessScopeService accessScope,
                              EvidenceStorage evidenceStorage) {
        this.evidenceRepository = evidenceRepository;
        this.submissionRepository = submissionRepository;
        this.accessScope = accessScope;
        this.evidenceStorage = evidenceStorage;
    }

    @GetMapping("/submissions/{id}/artifacts")
    public List<Map<String, Object>> artifacts(@AuthenticationPrincipal JwtUserPrincipal principal,
                                               @PathVariable Long id) {
        requireVisible(principal, id);
        List<Map<String, Object>> result = new ArrayList<>();
        for (EvidenceArtifact a : evidenceRepository.findBySubmissionIdOrderByCreatedAtAsc(id)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("type", a.getType());
            m.put("fileName", a.getFileName());
            m.put("contentType", a.getContentType());
            m.put("sizeBytes", a.getSizeBytes());
            m.put("sha256", a.getSha256());
            m.put("createdAt", a.getCreatedAt());
            m.put("url", "/api/evidence/" + a.getId() + "/content");
            result.add(m);
        }
        return result;
    }

    @GetMapping("/evidence/{artifactId}/content")
    public ResponseEntity<byte[]> content(@AuthenticationPrincipal JwtUserPrincipal principal,
                                          @PathVariable Long artifactId) {
        EvidenceArtifact artifact = evidenceRepository.findById(artifactId)
                .orElseThrow(() -> ApiException.notFound("证据不存在"));
        requireVisible(principal, artifact.getSubmissionId());
        byte[] data = evidenceStorage.read(artifact.getStorageKey());
        MediaType type;
        try {
            type = MediaType.parseMediaType(artifact.getContentType() == null
                    ? "application/octet-stream" : artifact.getContentType());
        } catch (Exception e) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + artifact.getFileName() + "\"")
                .contentType(type)
                .body(data);
    }

    private void requireVisible(JwtUserPrincipal principal, Long submissionId) {
        Submission submission = submissionRepository.findById(submissionId)
                .orElseThrow(() -> ApiException.notFound("提交记录不存在"));
        if (principal.isTeacher()) {
            accessScope.assertTeacherTaskAccess(principal, submission.getTask());
            return;
        }
        Long studentId = principal.getStudentId();
        if (studentId == null || submission.getStudent() == null
                || !studentId.equals(submission.getStudent().getId())) {
            throw ApiException.forbidden("无权查看其他学生的提交证据");
        }
        if (submission.getTask() == null
                || submission.getTask().getStatus() == TaskStatus.DRAFT
                || !accessScope.studentInTargetScope(accessScope.studentOf(principal), submission.getTask())) {
            throw ApiException.forbidden("无权查看该任务下的提交证据");
        }
    }
}