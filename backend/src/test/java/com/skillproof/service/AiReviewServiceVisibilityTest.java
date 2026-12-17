package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.skillproof.domain.AiReview;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.repo.AiReviewRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TeacherRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.ai.AiReviewFingerprint;
import com.skillproof.service.ai.OpenAiCompatibleAiReviewClient;
import com.skillproof.service.ai.TemplateAiReviewClient;

class AiReviewServiceVisibilityTest {

    private static final long SUBMISSION_ID = 1L;

    private record Fixture(AiReviewService service, JwtUserPrincipal student, JwtUserPrincipal teacher,
                           AiReviewRepository aiReviewRepository, String currentFingerprint) {
    }

    private Fixture buildFixture() {
        SubmissionRepository submissionRepository = mock(SubmissionRepository.class);
        ScoreItemRepository scoreItemRepository = mock(ScoreItemRepository.class);
        AiReviewRepository aiReviewRepository = mock(AiReviewRepository.class);
        TeacherRepository teacherRepository = mock(TeacherRepository.class);
        AccessScopeService accessScope = mock(AccessScopeService.class);
        AuditService auditService = mock(AuditService.class);
        AiReviewDataLoader dataLoader = mock(AiReviewDataLoader.class);
        TemplateAiReviewClient templateClient = mock(TemplateAiReviewClient.class);
        OpenAiCompatibleAiReviewClient modelClient = mock(OpenAiCompatibleAiReviewClient.class);

        Submission submission = new Submission();
        submission.setId(SUBMISSION_ID);
        submission.setStatus(SubmissionStatus.REVIEWED);
        submission.setRubricVersion(1);
        submission.setTotalScore(0.0);

        when(submissionRepository.findById(SUBMISSION_ID)).thenReturn(Optional.of(submission));
        when(scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(SUBMISSION_ID)).thenReturn(List.of());

        AiReviewService service = new AiReviewService(submissionRepository, scoreItemRepository, aiReviewRepository,
                teacherRepository, accessScope, auditService, dataLoader, templateClient, modelClient);

        JwtUserPrincipal student = mock(JwtUserPrincipal.class);
        when(student.isTeacher()).thenReturn(false);
        JwtUserPrincipal teacher = mock(JwtUserPrincipal.class);
        when(teacher.isTeacher()).thenReturn(true);

        return new Fixture(service, student, teacher, aiReviewRepository,
                AiReviewFingerprint.compute(1, 0.0, List.of()));
    }

    private AiReview approved(String fingerprint) {
        AiReview review = new AiReview();
        review.setId(9L);
        review.setSubmissionId(SUBMISSION_ID);
        review.setStatus("APPROVED");
        review.setScoreFingerprint(fingerprint);
        review.setContentJson("{}");
        review.setCreatedAt(Instant.now());
        return review;
    }

    @Test
    void studentCannotReadApprovedWithNullFingerprint() {
        Fixture f = buildFixture();
        when(f.aiReviewRepository.findFirstBySubmissionIdAndStatusOrderByCreatedAtDesc(SUBMISSION_ID, "APPROVED"))
                .thenReturn(Optional.of(approved(null)));

        assertNull(f.service.getForDetail(f.student, SUBMISSION_ID));
    }

    @Test
    void studentCannotReadApprovedWithMismatchedFingerprint() {
        Fixture f = buildFixture();
        when(f.aiReviewRepository.findFirstBySubmissionIdAndStatusOrderByCreatedAtDesc(SUBMISSION_ID, "APPROVED"))
                .thenReturn(Optional.of(approved("stale-fingerprint")));

        assertNull(f.service.getForDetail(f.student, SUBMISSION_ID));
    }

    @Test
    void studentCanReadApprovedWithMatchingFingerprint() {
        Fixture f = buildFixture();
        when(f.aiReviewRepository.findFirstBySubmissionIdAndStatusOrderByCreatedAtDesc(SUBMISSION_ID, "APPROVED"))
                .thenReturn(Optional.of(approved(f.currentFingerprint)));

        Map<String, Object> view = f.service.getForDetail(f.student, SUBMISSION_ID);
        assertNotNull(view);
        assertEquals("APPROVED", view.get("status"));
        assertFalse((Boolean) view.get("expired"));
    }

    @Test
    void teacherCanStillReadExpiredReview() {
        Fixture f = buildFixture();
        when(f.aiReviewRepository.findFirstBySubmissionIdOrderByCreatedAtDesc(SUBMISSION_ID))
                .thenReturn(Optional.of(approved(null)));

        Map<String, Object> view = f.service.getForDetail(f.teacher, SUBMISSION_ID);
        assertNotNull(view);
        assertEquals(Boolean.TRUE, view.get("expired"));
    }
}