package com.skillproof.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.ReviewRecord;
import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.Student;
import com.skillproof.domain.Submission;
import com.skillproof.domain.Teacher;
import com.skillproof.repo.ReviewRecordRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.web.ApiException;

@Service
public class AnalyticsService {

    private static final String[] BUCKETS = {"0-59", "60-69", "70-79", "80-89", "90-100"};

    private final SubmissionRepository submissionRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final ReviewRecordRepository reviewRecordRepository;
    private final StudentRepository studentRepository;
    private final AccessScopeService accessScope;

    public AnalyticsService(SubmissionRepository submissionRepository,
                            ScoreItemRepository scoreItemRepository,
                            ReviewRecordRepository reviewRecordRepository,
                            StudentRepository studentRepository,
                            AccessScopeService accessScope) {
        this.submissionRepository = submissionRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.reviewRecordRepository = reviewRecordRepository;
        this.studentRepository = studentRepository;
        this.accessScope = accessScope;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> overview(JwtUserPrincipal principal) {
        List<Long> taskIds = accessScope.visibleTaskIds(principal);
        Set<Long> allowed = taskIds == null ? null : new HashSet<>(taskIds);

        List<Submission> effective = new ArrayList<>();
        for (Submission s : submissionRepository.findAllEffective()) {
            if (allowed == null || (s.getTask() != null && allowed.contains(s.getTask().getId()))) {
                effective.add(s);
            }
        }

        long total = 0;
        long passed = 0;
        long excellent = 0;
        double sum = 0;
        Map<String, Long> dist = new LinkedHashMap<>();
        for (String b : BUCKETS) {
            dist.put(b, 0L);
        }
        for (Submission s : effective) {
            Double score = s.getFinalScore() != null ? s.getFinalScore() : s.getTotalScore();
            if (score == null) {
                continue;
            }
            total++;
            sum += score;
            if (score >= 60) {
                passed++;
            }
            if (score >= 85) {
                excellent++;
            }
            dist.put(bucketOf(score), dist.get(bucketOf(score)) + 1);
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("gradedCount", total);
        m.put("avgScore", total > 0 ? round1(sum / total) : 0.0);
        m.put("passRate", total > 0 ? round1(passed * 100.0 / total) : 0.0);
        m.put("excellentRate", total > 0 ? round1(excellent * 100.0 / total) : 0.0);

        List<Map<String, Object>> distribution = new ArrayList<>();
        for (String b : BUCKETS) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("bucket", b);
            d.put("count", dist.get(b));
            distribution.add(d);
        }
        m.put("scoreDistribution", distribution);

        // 维度薄弱点（基于范围内的有效提交）
        Map<String, double[]> ratioAgg = new LinkedHashMap<>();
        Map<String, Integer> sampleCount = new HashMap<>();
        for (Submission s : effective) {
            if (s.getFinalScore() == null && s.getTotalScore() == null) {
                continue;
            }
            for (ScoreItem item : scoreItemRepository.findBySubmissionIdOrderBySortOrderAsc(s.getId())) {
                if (item.getMaxScore() == null || item.getMaxScore() <= 0 || item.getScore() == null) {
                    continue;
                }
                double[] pair = ratioAgg.computeIfAbsent(item.getDimensionName(), k -> new double[2]);
                pair[0] += item.getScore() / item.getMaxScore();
                pair[1] += 1;
                sampleCount.merge(item.getDimensionName(), 1, Integer::sum);
            }
        }
        List<Map<String, Object>> weak = new ArrayList<>();
        for (Map.Entry<String, double[]> e : ratioAgg.entrySet()) {
            double[] pair = e.getValue();
            if (pair[1] <= 0) {
                continue;
            }
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("name", e.getKey());
            d.put("avg", round1(pair[0] / pair[1] * 100.0));
            d.put("sampleCount", sampleCount.getOrDefault(e.getKey(), 0));
            weak.add(d);
        }
        weak.sort((a, b) -> Double.compare((Double) a.get("avg"), (Double) b.get("avg")));
        if (weak.size() > 6) {
            weak = new ArrayList<>(weak.subList(0, 6));
        }
        m.put("weakDimensions", weak);

        // 复核工作量（范围内）
        Map<String, long[]> workloadAgg = new LinkedHashMap<>();
        Map<String, Double> workloadScore = new HashMap<>();
        for (ReviewRecord r : reviewRecordRepository.findAll()) {
            if (allowed != null && (r.getTaskId() == null || !allowed.contains(r.getTaskId()))) {
                continue;
            }
            String name = r.getReviewerName() == null ? "未知" : r.getReviewerName();
            long[] pair = workloadAgg.computeIfAbsent(name, k -> new long[1]);
            pair[0]++;
            if (r.getFinalScore() != null) {
                workloadScore.merge(name, r.getFinalScore(), Double::sum);
            }
        }
        List<Map<String, Object>> workload = new ArrayList<>();
        for (Map.Entry<String, long[]> e : workloadAgg.entrySet()) {
            long count = e.getValue()[0];
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("reviewerName", e.getKey());
            w.put("reviewCount", count);
            double scoreSum = workloadScore.getOrDefault(e.getKey(), 0.0);
            w.put("avgFinalScore", count > 0 ? round1(scoreSum / count) : 0.0);
            workload.add(w);
        }
        m.put("teacherWorkload", workload);

        m.put("classStats", classStats(effective));
        Set<String> classes = new HashSet<>();
        for (Submission s : effective) {
            if (s.getStudent() != null && s.getStudent().getClassName() != null) {
                classes.add(s.getStudent().getClassName());
            }
        }
        m.put("classes", new ArrayList<>(classes));
        return m;
    }

    private List<Map<String, Object>> classStats(List<Submission> effective) {
        Map<String, List<Double>> scoresByClass = new LinkedHashMap<>();
        for (Submission s : effective) {
            Double score = s.getFinalScore() != null ? s.getFinalScore() : s.getTotalScore();
            if (score == null || s.getStudent() == null || s.getStudent().getClassName() == null) {
                continue;
            }
            scoresByClass.computeIfAbsent(s.getStudent().getClassName(), k -> new ArrayList<>()).add(score);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<String, List<Double>> e : scoresByClass.entrySet()) {
            List<Double> scores = e.getValue();
            double avg = scores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            long pass = scores.stream().filter(v -> v >= 60).count();
            long excellent = scores.stream().filter(v -> v >= 85).count();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("className", e.getKey());
            row.put("count", scores.size());
            row.put("avgScore", round1(avg));
            row.put("passRate", round1(pass * 100.0 / scores.size()));
            row.put("excellentRate", round1(excellent * 100.0 / scores.size()));
            result.add(row);
        }
        result.sort((a, b) -> Double.compare((Double) b.get("avgScore"), (Double) a.get("avgScore")));
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> growth(Long studentId) {
        List<Map<String, Object>> points = new ArrayList<>();
        for (Submission s : submissionRepository.findEffectiveByStudent(studentId)) {
            Double score = s.getFinalScore() != null ? s.getFinalScore() : s.getTotalScore();
            if (score == null) {
                continue;
            }
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("submissionId", s.getId());
            p.put("taskCode", s.getTask() != null ? s.getTask().getCode() : null);
            p.put("taskTitle", s.getTask() != null ? s.getTask().getTitle() : null);
            p.put("submittedAt", s.getSubmittedAt());
            p.put("score", score);
            points.add(p);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("studentId", studentId);
        m.put("points", points);
        return m;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> growthForTeacher(JwtUserPrincipal principal, Long studentId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> ApiException.notFound("学生不存在"));
        if (!accessScope.isAdmin(principal)) {
            Teacher teacher = accessScope.teacherOf(principal);
            List<String> managed = TaskService.parseClasses(teacher == null ? null : teacher.getManagedClasses());
            if (student.getClassName() == null || !managed.contains(student.getClassName())) {
                throw ApiException.forbidden("无权查看该学生成长：不在你的任课班级范围内");
            }
        }
        return growth(studentId);
    }

    private String bucketOf(double score) {
        if (score < 60) {
            return "0-59";
        }
        if (score < 70) {
            return "60-69";
        }
        if (score < 80) {
            return "70-79";
        }
        if (score < 90) {
            return "80-89";
        }
        return "90-100";
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}