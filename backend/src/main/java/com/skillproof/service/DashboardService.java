package com.skillproof.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TrainingTaskRepository;
import com.skillproof.security.JwtUserPrincipal;

@Service
public class DashboardService {

    private static final Map<String, String> DIM_COLORS = Map.ofEntries(
            Map.entry("视觉还原", "#6366f1"),
            Map.entry("功能正确", "#8b5cf6"),
            Map.entry("代码质量", "#06b6d4"),
            Map.entry("性能与可访问性", "#10b981"),
            Map.entry("工程规范", "#f59e0b"),
            Map.entry("数据持久化", "#0ea5e9"),
            Map.entry("工程化", "#14b8a6"),
            Map.entry("运行与可观测", "#f97316"),
            Map.entry("库表设计", "#6366f1"),
            Map.entry("查询能力", "#8b5cf6"),
            Map.entry("结果正确", "#06b6d4"),
            Map.entry("安全与事务", "#10b981"),
            Map.entry("过程规范", "#f59e0b"));

    private final SubmissionRepository submissionRepository;
    private final StudentRepository studentRepository;
    private final TrainingTaskRepository taskRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final SubmissionService submissionService;
    private final TaskService taskService;
    private final ZoneId zone = ZoneId.systemDefault();

    public DashboardService(SubmissionRepository submissionRepository,
                            StudentRepository studentRepository,
                            TrainingTaskRepository taskRepository,
                            ScoreItemRepository scoreItemRepository,
                            SubmissionService submissionService,
                            TaskService taskService) {
        this.submissionRepository = submissionRepository;
        this.studentRepository = studentRepository;
        this.taskRepository = taskRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.submissionService = submissionService;
        this.taskService = taskService;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary(JwtUserPrincipal principal) {
        boolean teacher = principal.isTeacher();
        List<Submission> submissions;
        if (teacher) {
            submissions = submissionRepository.findAllByOrderBySubmittedAtDesc();
        } else {
            Long sid = principal.getStudentId();
            submissions = sid == null ? List.of() : submissionRepository.findByStudentIdOrderBySubmittedAtDesc(sid);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("role", principal.getRole().name());
        result.put("metrics", buildMetrics(principal, submissions));
        result.put("trend", buildTrend(submissions));
        result.put("dimensions", buildDimensions(submissions));
        result.put("activeTasks", activeTasks(principal));
        result.put("recentSubmissions", recentSubmissions(submissions));
        return result;
    }

    private Map<String, Object> buildMetrics(JwtUserPrincipal principal, List<Submission> submissions) {
        long total = submissions.size();
        long pendingReview = submissions.stream().filter(s -> s.getStatus() == SubmissionStatus.SCORED).count();
        long running = submissions.stream().filter(s -> s.getStatus() == SubmissionStatus.RUNNING).count();
        long queued = submissions.stream().filter(s -> s.getStatus() == SubmissionStatus.QUEUED).count();
        long reviewed = submissions.stream().filter(s -> s.getStatus() == SubmissionStatus.REVIEWED).count();

        java.util.Set<Long> mockSubmissionIds =
                new java.util.HashSet<>(scoreItemRepository.findSubmissionIdsWithMockItems());
        double sum = 0;
        int graded = 0;
        int passed = 0;
        double best = 0;
        for (Submission s : submissions) {
            Double score = scoreForStats(s, mockSubmissionIds);
            if (score != null) {
                sum += score;
                graded++;
                if (score >= 60) {
                    passed++;
                }
                if (score > best) {
                    best = score;
                }
            }
        }
        double avg = graded > 0 ? Math.round(sum / graded * 10.0) / 10.0 : 0.0;
        double passRate = graded > 0 ? Math.round(passed * 1000.0 / graded) / 10.0 : 0.0;

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("submissionCount", total);
        m.put("pendingReview", pendingReview);
        m.put("running", running);
        m.put("queued", queued);
        m.put("reviewed", reviewed);
        m.put("gradedCount", graded);
        m.put("avgScore", avg);
        m.put("passRate", passRate);
        m.put("bestScore", Math.round(best * 10.0) / 10.0);
        m.put("studentCount", studentRepository.count());
        m.put("taskCount", taskRepository.count());
        m.put("scoreScope", "分数统计（平均分/通过率/最高分/维度均值）已排除 Mock 演示提交，仅统计有自动评分或教师终评的真实提交");
        return m;
    }

    /**
     * 统计口径：存在任意 MOCK 评分项的提交整条排除（即使教师已终评）；
     * 教师终评优先；未复核的提交只有存在真实自动评分项时才计入。
     */
    private Double scoreForStats(Submission s, java.util.Set<Long> mockSubmissionIds) {
        if (mockSubmissionIds != null && mockSubmissionIds.contains(s.getId())) {
            return null;
        }
        if (s.getFinalScore() != null) {
            return s.getFinalScore();
        }
        if (s.getTotalScore() == null) {
            return null;
        }
        if (s.getStatus() != SubmissionStatus.SCORED && s.getStatus() != SubmissionStatus.REVIEWED) {
            return null;
        }
        return scoreItemRepository.countAutoScored(s.getId()) > 0 ? s.getTotalScore() : null;
    }

    private List<Map<String, Object>> buildTrend(List<Submission> submissions) {
        LocalDate today = LocalDate.now(zone);
        DateTimeFormatter labelFmt = DateTimeFormatter.ofPattern("MM-dd");
        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            long count = submissions.stream()
                    .filter(s -> s.getSubmittedAt() != null)
                    .filter(s -> toLocalDate(s.getSubmittedAt()).equals(day))
                    .count();
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", day.format(labelFmt));
            point.put("fullDate", day.toString());
            point.put("count", count);
            trend.add(point);
        }
        return trend;
    }

    private List<Map<String, Object>> buildDimensions(List<Submission> submissions) {
        Map<String, String> nameByCode = new LinkedHashMap<>();
        Map<String, List<Double>> percentsByCode = new LinkedHashMap<>();
        Map<String, Integer> orderByCode = new LinkedHashMap<>();

        int order = 0;
        java.util.Set<Long> mockSubmissionIds =
                new java.util.HashSet<>(scoreItemRepository.findSubmissionIdsWithMockItems());
        for (Submission s : submissions) {
            if (scoreForStats(s, mockSubmissionIds) == null) {
                continue;
            }
            List<ScoreItem> items = scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(s.getId());
            Map<String, double[]> agg = new LinkedHashMap<>();
            Map<String, String> names = new LinkedHashMap<>();
            for (ScoreItem item : items) {
                double[] pair = agg.computeIfAbsent(item.getDimensionCode(), k -> new double[2]);
                pair[0] += item.getScore() == null ? 0 : item.getScore();
                pair[1] += item.getMaxScore() == null ? 0 : item.getMaxScore();
                names.put(item.getDimensionCode(), item.getDimensionName());
            }
            for (Map.Entry<String, double[]> e : agg.entrySet()) {
                double[] pair = e.getValue();
                if (pair[1] <= 0) {
                    continue;
                }
                double percent = pair[0] / pair[1] * 100.0;
                percentsByCode.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(percent);
                nameByCode.putIfAbsent(e.getKey(), names.get(e.getKey()));
                orderByCode.putIfAbsent(e.getKey(), order++);
            }
        }

        List<Map<String, Object>> dims = new ArrayList<>();
        for (Map.Entry<String, List<Double>> e : percentsByCode.entrySet()) {
            List<Double> percents = e.getValue();
            double avgPercent = percents.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("code", e.getKey());
            d.put("name", nameByCode.get(e.getKey()));
            d.put("color", DIM_COLORS.getOrDefault(nameByCode.get(e.getKey()), "#6366f1"));
            d.put("avg", Math.round(avgPercent * 10.0) / 10.0);
            d.put("order", orderByCode.get(e.getKey()));
            dims.add(d);
        }
        dims.sort((a, b) -> Integer.compare((Integer) a.get("order"), (Integer) b.get("order")));
        return dims;
    }

    private List<Map<String, Object>> activeTasks(JwtUserPrincipal principal) {
        List<Map<String, Object>> tasks = taskService.list(principal);
        List<Map<String, Object>> active = new ArrayList<>();
        for (Map<String, Object> t : tasks) {
            if ("PUBLISHED".equals(t.get("status"))) {
                active.add(t);
            }
            if (active.size() >= 4) {
                break;
            }
        }
        return active;
    }

    private List<Map<String, Object>> recentSubmissions(List<Submission> submissions) {
        List<Map<String, Object>> recent = new ArrayList<>();
        int count = 0;
        for (Submission s : submissions) {
            if (count++ >= 6) {
                break;
            }
            recent.add(submissionService.toSummary(s));
        }
        return recent;
    }

    private LocalDate toLocalDate(Instant instant) {
        return instant.atZone(zone).toLocalDate();
    }
}