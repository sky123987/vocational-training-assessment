package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.domain.Teacher;
import com.skillproof.domain.UserRole;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TrainingTaskRepository;
import com.skillproof.security.JwtUserPrincipal;

class DashboardServiceMockStatsTest {

    private DashboardService service(SubmissionRepository sr, ScoreItemRepository sir,
                                     StudentRepository str, TrainingTaskRepository tr,
                                     SubmissionService ss, TaskService ts) {
        return new DashboardService(sr, str, tr, sir, ss, ts);
    }

    private JwtUserPrincipal teacherPrincipal() {
        JwtUserPrincipal principal = mock(JwtUserPrincipal.class);
        when(principal.isTeacher()).thenReturn(true);
        when(principal.getRole()).thenReturn(UserRole.TEACHER);
        return principal;
    }

    private Submission submission(long id, SubmissionStatus status, Double total, Double finalScore) {
        Submission s = new Submission();
        s.setId(id);
        s.setStatus(status);
        s.setTotalScore(total);
        s.setFinalScore(finalScore);
        return s;
    }

    @SuppressWarnings("unchecked")
    @Test
    void mockSubmissionsExcludedEvenWithTeacherFinalScore() {
        SubmissionRepository submissionRepository = mock(SubmissionRepository.class);
        ScoreItemRepository scoreItemRepository = mock(ScoreItemRepository.class);
        StudentRepository studentRepository = mock(StudentRepository.class);
        TrainingTaskRepository taskRepository = mock(TrainingTaskRepository.class);
        SubmissionService submissionService = mock(SubmissionService.class);
        TaskService taskService = mock(TaskService.class);

        Submission mockReviewed = submission(1L, SubmissionStatus.REVIEWED, 0.0, 90.0);
        Submission mockScored = submission(2L, SubmissionStatus.SCORED, 0.0, null);
        Submission realScored = submission(3L, SubmissionStatus.SCORED, 80.0, null);

        when(submissionRepository.findAllByOrderBySubmittedAtDesc())
                .thenReturn(List.of(mockReviewed, mockScored, realScored));
        when(scoreItemRepository.findSubmissionIdsWithMockItems()).thenReturn(List.of(1L, 2L));
        when(scoreItemRepository.countAutoScored(3L)).thenReturn(1L);
        when(scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(3L))
                .thenReturn(List.of(scoreItem("d1", "维度", 80.0, 100.0)));
        when(studentRepository.count()).thenReturn(10L);
        when(taskRepository.count()).thenReturn(5L);
        when(taskService.list(any())).thenReturn(List.of());
        when(submissionService.toSummary(any(Submission.class))).thenReturn(new LinkedHashMap<>());

        DashboardService service = service(submissionRepository, scoreItemRepository, studentRepository,
                taskRepository, submissionService, taskService);
        Map<String, Object> result = service.summary(teacherPrincipal());

        Map<String, Object> metrics = (Map<String, Object>) result.get("metrics");
        assertEquals(3L, metrics.get("submissionCount"));
        assertEquals(1, metrics.get("gradedCount"));
        assertEquals(80.0, metrics.get("avgScore"));
        assertEquals(100.0, metrics.get("passRate"));
        assertEquals(80.0, metrics.get("bestScore"));
        assertTrue(((String) metrics.get("scoreScope")).contains("排除 Mock"));

        List<Map<String, Object>> dimensions = (List<Map<String, Object>>) result.get("dimensions");
        assertEquals(1, dimensions.size());
        assertEquals(80.0, dimensions.get(0).get("avg"));
    }

    @SuppressWarnings("unchecked")
    @Test
    void onlyMockSubmissionsProduceNoScoreStats() {
        SubmissionRepository submissionRepository = mock(SubmissionRepository.class);
        ScoreItemRepository scoreItemRepository = mock(ScoreItemRepository.class);
        StudentRepository studentRepository = mock(StudentRepository.class);
        TrainingTaskRepository taskRepository = mock(TrainingTaskRepository.class);
        SubmissionService submissionService = mock(SubmissionService.class);
        TaskService taskService = mock(TaskService.class);

        when(submissionRepository.findAllByOrderBySubmittedAtDesc())
                .thenReturn(List.of(
                        submission(1L, SubmissionStatus.REVIEWED, 0.0, 95.0),
                        submission(2L, SubmissionStatus.SCORED, 0.0, null)));
        when(scoreItemRepository.findSubmissionIdsWithMockItems()).thenReturn(List.of(1L, 2L));
        when(studentRepository.count()).thenReturn(0L);
        when(taskRepository.count()).thenReturn(0L);
        when(taskService.list(any())).thenReturn(List.of());
        when(submissionService.toSummary(any(Submission.class))).thenReturn(new LinkedHashMap<>());

        DashboardService service = service(submissionRepository, scoreItemRepository, studentRepository,
                taskRepository, submissionService, taskService);
        Map<String, Object> result = service.summary(teacherPrincipal());

        Map<String, Object> metrics = (Map<String, Object>) result.get("metrics");
        assertEquals(0, metrics.get("gradedCount"));
        assertEquals(0.0, metrics.get("avgScore"));
        assertEquals(0.0, metrics.get("passRate"));
        assertEquals(0.0, metrics.get("bestScore"));
        assertTrue(((List<?>) result.get("dimensions")).isEmpty());
    }

    private ScoreItem scoreItem(String dimCode, String dimName, double score, double max) {
        ScoreItem item = new ScoreItem();
        item.setDimensionCode(dimCode);
        item.setDimensionName(dimName);
        item.setItemCode("x");
        item.setItemName("观测点");
        item.setScore(score);
        item.setMaxScore(max);
        return item;
    }
}