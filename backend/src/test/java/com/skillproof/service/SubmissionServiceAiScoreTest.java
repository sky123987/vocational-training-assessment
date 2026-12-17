package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.repo.EvidenceArtifactRepository;
import com.skillproof.repo.ReviewRecordRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.ScoreRevisionLogRepository;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TeacherRepository;
import com.skillproof.repo.TrainingTaskRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.rubric.RubricCatalog;

class SubmissionServiceAiScoreTest {

    @Test
    void manualOnlySubmissionWithFinalScoreHasNoAiTotalScore() {
        SubmissionRepository submissionRepository = mock(SubmissionRepository.class);
        ScoreItemRepository scoreItemRepository = mock(ScoreItemRepository.class);
        TrainingTaskRepository taskRepository = mock(TrainingTaskRepository.class);
        StudentRepository studentRepository = mock(StudentRepository.class);
        TeacherRepository teacherRepository = mock(TeacherRepository.class);
        EvaluationEngine evaluationEngine = mock(EvaluationEngine.class);
        RubricCatalog rubricCatalog = mock(RubricCatalog.class);
        ReviewRecordRepository reviewRecordRepository = mock(ReviewRecordRepository.class);
        ScoreRevisionLogRepository scoreRevisionLogRepository = mock(ScoreRevisionLogRepository.class);
        EvidenceArtifactRepository evidenceArtifactRepository = mock(EvidenceArtifactRepository.class);
        AuditService auditService = mock(AuditService.class);
        AccessScopeService accessScope = mock(AccessScopeService.class);
        AiReviewService aiReviewService = mock(AiReviewService.class);
        RepoUrlPolicy repoUrlPolicy = mock(RepoUrlPolicy.class);

        SubmissionService service = new SubmissionService(
                submissionRepository, scoreItemRepository, taskRepository, studentRepository,
                teacherRepository, evaluationEngine, rubricCatalog, reviewRecordRepository,
                scoreRevisionLogRepository, evidenceArtifactRepository, auditService,
                accessScope, aiReviewService, repoUrlPolicy);

        Submission submission = new Submission();
        submission.setId(1L);
        submission.setStatus(SubmissionStatus.REVIEWED);
        submission.setTotalScore(0.0);
        submission.setFinalScore(88.0);
        submission.setRubricVersion(1);
        submission.setRubricSnapshot("{}");

        ScoreItem manual = new ScoreItem();
        manual.setDimensionCode("d1");
        manual.setDimensionName("维度");
        manual.setItemCode("m1");
        manual.setItemName("人工项");
        manual.setWeight(100);
        manual.setScore(0.0);
        manual.setAiScore(0.0);
        manual.setMaxScore(100.0);
        manual.setSortOrder(0);
        manual.setEvaluationStatus("MANUAL_REQUIRED");

        when(scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(1L)).thenReturn(List.of(manual));
        when(scoreItemRepository.countBySubmissionId(1L)).thenReturn(1L);
        when(scoreItemRepository.countAutoScored(1L)).thenReturn(0L);
        when(scoreItemRepository.countManualRequired(1L)).thenReturn(1L);
        when(scoreItemRepository.countMockItems(1L)).thenReturn(0L);
        when(evidenceArtifactRepository.countBySubmissionId(1L)).thenReturn(0L);
        when(reviewRecordRepository.findBySubmissionIdOrderByCreatedAtDesc(1L)).thenReturn(List.of());
        when(scoreRevisionLogRepository.findBySubmissionIdOrderByCreatedAtDesc(1L)).thenReturn(List.of());
        when(aiReviewService.getForDetail(any(JwtUserPrincipal.class), anyLong())).thenReturn(null);

        JwtUserPrincipal principal = mock(JwtUserPrincipal.class);
        when(principal.isTeacher()).thenReturn(true);

        Map<String, Object> detail = service.toDetail(principal, submission);

        assertEquals(Boolean.FALSE, detail.get("scoreAvailable"));
        assertNull(detail.get("aiTotalScore"));
        assertEquals(88.0, detail.get("finalScore"));
        assertNull(detail.get("totalScore"));
        assertFalse((Boolean) detail.get("scoreAvailable"));
    }
}