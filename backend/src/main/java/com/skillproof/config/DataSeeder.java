package com.skillproof.config;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.ReviewRecord;
import com.skillproof.domain.ScoreItem;
import com.skillproof.domain.ScoreRevisionLog;
import com.skillproof.domain.Student;
import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.domain.TaskStatus;
import com.skillproof.domain.Teacher;
import com.skillproof.domain.TrainingTask;
import com.skillproof.domain.User;
import com.skillproof.domain.UserRole;
import com.skillproof.domain.UserStatus;
import com.skillproof.repo.ReviewRecordRepository;
import com.skillproof.repo.ScoreItemRepository;
import com.skillproof.repo.ScoreRevisionLogRepository;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TeacherRepository;
import com.skillproof.repo.TrainingTaskRepository;
import com.skillproof.repo.UserRepository;
import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricCatalog;
import com.skillproof.service.rubric.RubricDimension;
import com.skillproof.service.rubric.RubricItem;

/**
 * 演示数据初始化。幂等实现：已存在的教师/学生/任务会复用并补齐新字段，
 * 缺失的登录账号会补齐，已有提交则跳过。
 */
@Component
@Order(1)
public class DataSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final StudentRepository studentRepository;
    private final TeacherRepository teacherRepository;
    private final TrainingTaskRepository taskRepository;
    private final SubmissionRepository submissionRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final ReviewRecordRepository reviewRecordRepository;
    private final ScoreRevisionLogRepository scoreRevisionLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final RubricCatalog rubricCatalog;

    public DataSeeder(UserRepository userRepository,
                      StudentRepository studentRepository,
                      TeacherRepository teacherRepository,
                      TrainingTaskRepository taskRepository,
                      SubmissionRepository submissionRepository,
                      ScoreItemRepository scoreItemRepository,
                      ReviewRecordRepository reviewRecordRepository,
                      ScoreRevisionLogRepository scoreRevisionLogRepository,
                      PasswordEncoder passwordEncoder,
                      RubricCatalog rubricCatalog) {
        this.userRepository = userRepository;
        this.studentRepository = studentRepository;
        this.teacherRepository = teacherRepository;
        this.taskRepository = taskRepository;
        this.submissionRepository = submissionRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.reviewRecordRepository = reviewRecordRepository;
        this.scoreRevisionLogRepository = scoreRevisionLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.rubricCatalog = rubricCatalog;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Teacher zhou = ensureTeacher("周敏", "高级讲师", "软件技术教研室", "#6366f1", "软件2301,软件2302");
        Teacher chen = ensureTeacher("陈昊", "实训中心主任", "数字技术学院", "#8b5cf6", "大数据2301,软件2302");
        ensureTeacherUser("zhoumin", "Teacher@123", zhou);
        ensureTeacherUser("chenhao", "Teacher@123", chen);

        String[] names = {"林晓雨", "陈子昂", "周嘉禾", "苏念", "何一诺", "赵明远"};
        String[] nos = {"20230101", "20230102", "20230103", "20230104", "20230105", "20230106"};
        String[] classes = {"软件2301", "软件2301", "软件2302", "软件2302", "大数据2301", "大数据2301"};
        String[] colors = {"#6366f1", "#8b5cf6", "#06b6d4", "#10b981", "#f59e0b", "#ec4899"};
        Student[] students = new Student[names.length];
        for (int i = 0; i < names.length; i++) {
            students[i] = ensureStudent(nos[i], names[i], classes[i], colors[i]);
            ensureStudentUser(nos[i], "Student@123", students[i]);
        }

        TrainingTask web = ensureTask("WEB-101", "响应式商品列表页",
                "基于设计稿实现响应式商品列表页，要求兼容桌面端、平板与移动端；支持商品搜索、加入购物车、空态与路由跳转；关注视觉还原度、可访问性与工程规范。",
                "Web 前端", "中", RubricCatalog.WEB_101, 9, zhou.getId(), "软件2301,软件2302");
        TrainingTask java = ensureTask("JAVA-201", "图书借阅 REST 服务",
                "实现图书借阅后端服务，提供借书、还书、查询等 REST 接口；要求分层清晰、使用 JPA 持久化、具备健康检查与日志，关注功能正确性与工程化水平。",
                "Java 后端", "难", RubricCatalog.JAVA_201, 12, zhou.getId(), "软件2301,软件2302");
        TrainingTask db = ensureTask("DB-301", "校园选课数据库设计与查询",
                "完成校园选课数据库的表结构设计、索引与约束规划，编写多表连接与聚合统计查询，并保证事务与注入安全。",
                "数据库", "中", RubricCatalog.DB_301, 14, chen.getId(), "大数据2301");

        if (submissionRepository.count() == 0) {
            seedScored(students[0], web, true, zhou, 3, 5, 11L);
            seedScored(students[1], web, false, null, 2, 8, 22L);
            seedScored(students[2], web, true, chen, 1, 3, 33L);
            seedScored(students[3], java, false, null, 3, 6, 44L);
            seedScored(students[1], java, true, zhou, 2, 4, 55L);
            seedScored(students[4], java, false, null, 1, 7, 66L);
            seedScored(students[2], db, true, chen, 3, 2, 77L);
            seedScored(students[5], db, false, null, 2, 9, 88L);
            seedScored(students[0], db, false, null, 0, 2, 99L);
            seedQueued(students[3], web, 0, 1);
        }
    }

    private Teacher ensureTeacher(String name, String title, String department, String color, String managedClasses) {
        Teacher t = teacherRepository.findFirstByName(name)
                .orElseGet(() -> teacherRepository.save(new Teacher(name, title, department, color)));
        if (t.getManagedClasses() == null || t.getManagedClasses().isBlank()) {
            t.setManagedClasses(managedClasses);
            t = teacherRepository.save(t);
        }
        return t;
    }

    private Student ensureStudent(String studentNo, String name, String className, String color) {
        Student s = studentRepository.findByStudentNo(studentNo)
                .orElseGet(() -> studentRepository.save(new Student(studentNo, name, className, color)));
        boolean changed = false;
        if (className != null && !className.equals(s.getClassName())) {
            s.setClassName(className);
            changed = true;
        }
        if (s.getName() == null || s.getName().isBlank()) {
            s.setName(name);
            changed = true;
        }
        if (s.getAvatarColor() == null) {
            s.setAvatarColor(color);
            changed = true;
        }
        return changed ? studentRepository.save(s) : s;
    }

    private TrainingTask ensureTask(String code, String title, String desc, String track,
                                    String difficulty, String rubricCode, int deadlineDays,
                                    Long ownerTeacherId, String targetClasses) {
        TrainingTask t = taskRepository.findByCode(code).orElseGet(() -> {
            TrainingTask task = new TrainingTask();
            task.setCode(code);
            task.setTitle(title);
            task.setDescription(desc);
            task.setTrack(track);
            task.setDifficulty(difficulty);
            task.setStatus(TaskStatus.PUBLISHED);
            task.setDeadline(Instant.now().plus(deadlineDays, ChronoUnit.DAYS));
            task.setMaxScore(100.0);
            task.setRubricJson(rubricCatalog.getTemplateJson(rubricCode));
            task.setCreatedAt(Instant.now().minus(15, ChronoUnit.DAYS));
            task.setUpdatedAt(Instant.now().minus(15, ChronoUnit.DAYS));
            return task;
        });
        boolean changed = false;
        if (t.getOwnerTeacherId() == null) {
            t.setOwnerTeacherId(ownerTeacherId);
            changed = true;
        }
        if ((t.getTargetClasses() == null || t.getTargetClasses().isBlank()) && targetClasses != null) {
            t.setTargetClasses(targetClasses);
            changed = true;
        }
        if (t.getRubricVersion() == null) {
            t.setRubricVersion(1);
            changed = true;
        }
        if (t.getLateSubmissionAllowed() == null) {
            t.setLateSubmissionAllowed(false);
            changed = true;
        }
        if (t.getUpdatedAt() == null) {
            t.setUpdatedAt(Instant.now());
            changed = true;
        }
        return changed ? taskRepository.save(t) : t;
    }

    private void ensureTeacherUser(String username, String rawPassword, Teacher teacher) {
        if (userRepository.findByTeacherId(teacher.getId()).isPresent()) {
            return;
        }
        if (userRepository.existsByUsername(username)) {
            return;
        }
        User u = new User();
        u.setUsername(username);
        u.setPasswordHash(passwordEncoder.encode(rawPassword));
        u.setRole(UserRole.TEACHER);
        u.setTeacher(teacher);
        u.setStatus(UserStatus.ACTIVE);
        u.setCreatedAt(Instant.now().minus(30, ChronoUnit.DAYS));
        userRepository.save(u);
    }

    private void ensureStudentUser(String username, String rawPassword, Student student) {
        if (userRepository.findByStudentId(student.getId()).isPresent()) {
            return;
        }
        if (userRepository.existsByUsername(username)) {
            return;
        }
        User u = new User();
        u.setUsername(username);
        u.setPasswordHash(passwordEncoder.encode(rawPassword));
        u.setRole(UserRole.STUDENT);
        u.setStudent(student);
        u.setStatus(UserStatus.ACTIVE);
        u.setCreatedAt(Instant.now().minus(20, ChronoUnit.DAYS));
        userRepository.save(u);
    }

    private void seedScored(Student student, TrainingTask task, boolean reviewed, Teacher reviewer,
                            int daysAgo, int hoursAgo, long seed) {
        Instant submittedAt = Instant.now().minus(daysAgo, ChronoUnit.DAYS).minus(hoursAgo, ChronoUnit.HOURS);
        Submission sub = new Submission();
        sub.setTask(task);
        sub.setStudent(student);
        sub.setRepoUrl("https://codearts.example.com/" + student.getStudentNo() + "/" + task.getCode().toLowerCase());
        sub.setCommitId(Long.toHexString(seed * 7919).substring(0, 7));
        sub.setSubmittedAt(submittedAt);
        sub.setRubricVersion(task.getRubricVersion() == null ? 1 : task.getRubricVersion());
        sub.setRubricSnapshot(task.getRubricJson());
        sub.setSuperseded(false);
        sub.setSubmittedLate(false);

        List<ScoreItem> items = buildScoreItems(task.getRubricJson(), seed);
        double aiTotal = 0;
        for (ScoreItem it : items) {
            aiTotal += it.getAiScore() == null ? 0 : it.getAiScore();
        }
        aiTotal = round1(aiTotal);

        ScoreItem bumpedItem = null;
        Double oldScore = null;
        Double newScore = null;
        if (reviewed && !items.isEmpty()) {
            bumpedItem = items.get(0);
            oldScore = bumpedItem.getScore();
            double max = bumpedItem.getMaxScore() == null ? oldScore : bumpedItem.getMaxScore();
            newScore = Math.min(max, round1(oldScore + 1.0));
            bumpedItem.setScore(newScore);
        }

        double finalTotal = 0;
        for (ScoreItem it : items) {
            finalTotal += it.getScore() == null ? 0 : it.getScore();
        }
        finalTotal = round1(finalTotal);

        sub.setTotalScore(aiTotal);
        sub.setEvaluatedAt(submittedAt.plusSeconds(2));
        sub.setDurationMs(1600L + (seed % 800));
        String level = aiTotal >= 85 ? "优秀" : aiTotal >= 75 ? "良好" : aiTotal >= 60 ? "合格" : "待加强";
        sub.setSummaryText(String.format("AI 初评基于《%s》生成，总分 %.1f / 100，整体评价为「%s」。该结果仅为 AI 初评，最终成绩以教师复核为准。",
                task.getTitle(), aiTotal, level));

        if (reviewed) {
            sub.setStatus(SubmissionStatus.REVIEWED);
            sub.setFinalScore(finalTotal);
            sub.setReviewer(reviewer);
            sub.setReviewComment("复核完成，部分评分项做了小幅修正，证据充分。");
            sub.setReviewedAt(submittedAt.plus(1, ChronoUnit.HOURS));
        } else {
            sub.setStatus(SubmissionStatus.SCORED);
        }
        Submission saved = submissionRepository.save(sub);

        for (ScoreItem it : items) {
            it.setSubmission(saved);
            scoreItemRepository.save(it);
        }

        if (reviewed && bumpedItem != null && oldScore != null && newScore != null
                && Math.abs(oldScore - newScore) > 0.0001) {
            ScoreRevisionLog revision = new ScoreRevisionLog();
            revision.setSubmissionId(saved.getId());
            revision.setScoreItemId(bumpedItem.getId());
            revision.setItemCode(bumpedItem.getItemCode());
            revision.setItemName(bumpedItem.getItemName());
            revision.setDimensionName(bumpedItem.getDimensionName());
            revision.setReviewerId(reviewer.getId());
            revision.setReviewerName(reviewer.getName());
            revision.setOldScore(oldScore);
            revision.setNewScore(newScore);
            revision.setReason("抽样复核：证据显示还原度略高，上调 1 分");
            revision.setCreatedAt(submittedAt.plus(1, ChronoUnit.HOURS));
            scoreRevisionLogRepository.save(revision);
        }
        if (reviewed) {
            ReviewRecord record = new ReviewRecord();
            record.setSubmissionId(saved.getId());
            record.setTaskId(task.getId());
            record.setReviewerId(reviewer.getId());
            record.setReviewerName(reviewer.getName());
            record.setFinalScore(finalTotal);
            record.setComment("复核完成，部分评分项做了小幅修正，证据充分。");
            record.setCreatedAt(submittedAt.plus(1, ChronoUnit.HOURS));
            reviewRecordRepository.save(record);
        }
    }

    private void seedQueued(Student student, TrainingTask task, int daysAgo, int hoursAgo) {
        Submission sub = new Submission();
        sub.setTask(task);
        sub.setStudent(student);
        sub.setRepoUrl("https://codearts.example.com/" + student.getStudentNo() + "/" + task.getCode().toLowerCase());
        sub.setCommitId("a1b2c3d");
        sub.setStatus(SubmissionStatus.QUEUED);
        sub.setSubmittedAt(Instant.now().minus(daysAgo, ChronoUnit.DAYS).minus(hoursAgo, ChronoUnit.HOURS));
        sub.setRubricVersion(task.getRubricVersion() == null ? 1 : task.getRubricVersion());
        sub.setRubricSnapshot(task.getRubricJson());
        sub.setSuperseded(false);
        sub.setSubmittedLate(false);
        submissionRepository.save(sub);
    }

    private List<ScoreItem> buildScoreItems(String rubricJson, long seed) {
        Rubric rubric = rubricCatalog.parse(rubricJson);
        List<ScoreItem> items = new ArrayList<>();
        int order = 0;
        for (RubricDimension dim : rubric.dimensions()) {
            for (RubricItem item : dim.items()) {
                Random r = new Random(seed * 1_000_003L + item.code().hashCode());
                double ratio = 0.74 + r.nextDouble() * 0.19;
                double score = Math.round(item.max() * ratio * 10.0) / 10.0;
                double conf = Math.round((0.87 + new Random(seed * 31L + item.code().hashCode() * 17L).nextDouble() * 0.08) * 100.0) / 100.0;
                String comment = ratio >= 0.85 ? "表现优秀，超出基础要求。"
                        : ratio >= 0.78 ? "基本达标，存在少量优化空间。"
                        : "尚未完全达到观测点要求，建议重点补强。";
                ScoreItem si = new ScoreItem();
                si.setDimensionCode(dim.code());
                si.setDimensionName(dim.name());
                si.setItemCode(item.code());
                si.setItemName(item.name());
                si.setWeight(dim.weight());
                si.setScore(score);
                si.setAiScore(score);
                si.setMaxScore((double) item.max());
                si.setEvidence(String.format("采集到「%s/%s」的评测证据（指标 %s），达成率约 %.0f%%。",
                        dim.name(), item.name(), item.metric(), ratio * 100));
                si.setComment(comment);
                si.setAiComment(comment);
                si.setSource("AI");
                si.setConfidence(conf);
                si.setSortOrder(order++);
                items.add(si);
            }
        }
        return items;
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}