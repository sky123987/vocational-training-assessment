package com.skillproof.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.Submission;
import com.skillproof.domain.TaskStatus;
import com.skillproof.domain.Teacher;
import com.skillproof.domain.TrainingTask;
import com.skillproof.domain.UserRole;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.repo.TeacherRepository;
import com.skillproof.repo.TrainingTaskRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricCatalog;
import com.skillproof.web.ApiException;
import com.skillproof.web.dto.CreateTaskRequest;
import com.skillproof.web.dto.TaskStatusActionRequest;
import com.skillproof.web.dto.UpdateTaskRequest;

@Service
public class TaskService {

    private final TrainingTaskRepository taskRepository;
    private final SubmissionRepository submissionRepository;
    private final StudentRepository studentRepository;
    private final TeacherRepository teacherRepository;
    private final RubricCatalog rubricCatalog;
    private final AccessScopeService accessScope;
    private final SubmissionService submissionService;

    public TaskService(TrainingTaskRepository taskRepository,
                       SubmissionRepository submissionRepository,
                       StudentRepository studentRepository,
                       TeacherRepository teacherRepository,
                       RubricCatalog rubricCatalog,
                       AccessScopeService accessScope,
                       SubmissionService submissionService) {
        this.taskRepository = taskRepository;
        this.submissionRepository = submissionRepository;
        this.studentRepository = studentRepository;
        this.teacherRepository = teacherRepository;
        this.rubricCatalog = rubricCatalog;
        this.accessScope = accessScope;
        this.submissionService = submissionService;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(JwtUserPrincipal principal) {
        long allStudents = Math.max(studentRepository.count(), 1);
        Map<Long, Teacher> teacherById = teacherMap();
        Map<Long, Object[]> stats = new HashMap<>();
        for (Object[] row : submissionRepository.aggregateByTask()) {
            stats.put(((Number) row[0]).longValue(), row);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (TrainingTask task : taskRepository.findAllByOrderByCreatedAtDesc()) {
            if (!accessScope.canAccessTask(principal, task)) {
                continue;
            }
            Object[] st = stats.get(task.getId());
            long count = st == null ? 0 : ((Number) st[1]).longValue();
            double avg = st == null || st[2] == null ? 0.0 : ((Number) st[2]).doubleValue();
            result.add(toSummary(task, count, avg, allStudents, teacherById));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(JwtUserPrincipal principal, Long id) {
        TrainingTask task = taskRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("实训任务不存在"));
        accessScope.assertTaskVisible(principal, task);
        long allStudents = Math.max(studentRepository.count(), 1);
        Map<Long, Teacher> teacherById = teacherMap();
        Object[] st = statsFor(task.getId());
        long count = st == null ? 0 : ((Number) st[1]).longValue();
        double avg = st == null || st[2] == null ? 0.0 : ((Number) st[2]).doubleValue();
        Map<String, Object> m = toSummary(task, count, avg, allStudents, teacherById);
        m.put("description", task.getDescription());
        m.put("rubricJson", task.getRubricJson());
        try {
            m.put("rubric", task.getRubricJson() == null ? null : rubricCatalog.parse(task.getRubricJson()));
        } catch (Exception e) {
            m.put("rubric", null);
        }

        List<Submission> submissions = submissionRepository.findByTaskIdOrderBySubmittedAtDesc(task.getId());
        List<Map<String, Object>> recent = new ArrayList<>();
        int idx = 0;
        for (Submission s : submissions) {
            if (!principal.isTeacher()) {
                if (principal.getStudentId() == null
                        || s.getStudent() == null
                        || !principal.getStudentId().equals(s.getStudent().getId())) {
                    continue;
                }
            }
            if (Boolean.TRUE.equals(s.getSuperseded())) {
                continue;
            }
            if (idx++ >= 8) {
                break;
            }
            recent.add(submissionService.toSummary(s));
        }
        m.put("recentSubmissions", recent);
        return m;
    }

    @Transactional
    public Map<String, Object> create(JwtUserPrincipal principal, CreateTaskRequest req) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以创建实训任务");
        }
        if (taskRepository.findByCode(req.code().trim()).isPresent()) {
            throw ApiException.conflict("任务编号已存在：" + req.code().trim());
        }
        TrainingTask task = new TrainingTask();
        task.setCode(req.code().trim());
        task.setTitle(req.title().trim());
        task.setDescription(req.description());
        task.setTrack(req.track() == null ? "综合实训" : req.track());
        task.setDifficulty(req.difficulty() == null ? "中" : req.difficulty());
        task.setDeadline(req.deadline());
        task.setMaxScore(req.maxScore() == null ? 100.0 : req.maxScore());
        task.setStatus(Boolean.TRUE.equals(req.publishNow()) ? TaskStatus.PUBLISHED : TaskStatus.DRAFT);
        task.setOwnerTeacherId(principal.getTeacherId());
        task.setTargetClasses(normalizeClasses(req.targetClasses()));
        task.setLateSubmissionAllowed(Boolean.TRUE.equals(req.lateSubmissionAllowed()));
        task.setCreatedAt(Instant.now());
        task.setUpdatedAt(Instant.now());
        task.setRubricJson(resolveRubric(req.rubricJson(), req.rubricTemplate()));
        task.setRubricVersion(1);
        task = taskRepository.save(task);
        return toSummary(task, 0L, 0.0, Math.max(studentRepository.count(), 1), teacherMap());
    }

    @Transactional
    public Map<String, Object> update(JwtUserPrincipal principal, Long id, UpdateTaskRequest req) {
        TrainingTask task = taskRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("实训任务不存在"));
        assertOwnerOrAdmin(principal, task);

        if (req.title() != null && !req.title().isBlank()) {
            task.setTitle(req.title().trim());
        }
        if (req.description() != null) {
            task.setDescription(req.description());
        }
        if (req.track() != null && !req.track().isBlank()) {
            task.setTrack(req.track());
        }
        if (req.difficulty() != null && !req.difficulty().isBlank()) {
            task.setDifficulty(req.difficulty());
        }
        if (req.deadline() != null) {
            task.setDeadline(req.deadline());
        }
        if (req.maxScore() != null) {
            task.setMaxScore(req.maxScore());
        }
        if (req.targetClasses() != null) {
            task.setTargetClasses(normalizeClasses(req.targetClasses()));
        }
        if (req.lateSubmissionAllowed() != null) {
            task.setLateSubmissionAllowed(req.lateSubmissionAllowed());
        }

        String newRubric = req.rubricJson();
        if (newRubric == null || newRubric.isBlank()) {
            if (req.rubricTemplate() != null && rubricCatalog.hasTemplate(req.rubricTemplate())) {
                newRubric = rubricCatalog.getTemplateJson(req.rubricTemplate());
            }
        }
        if (newRubric != null && !newRubric.isBlank()) {
            validateRubricJson(newRubric);
            if (!newRubric.equals(task.getRubricJson())) {
                task.setRubricJson(newRubric);
                int current = task.getRubricVersion() == null ? 1 : task.getRubricVersion();
                task.setRubricVersion(current + 1);
            }
        }
        task.setUpdatedAt(Instant.now());
        task = taskRepository.save(task);

        Object[] st = statsFor(task.getId());
        long count = st == null ? 0 : ((Number) st[1]).longValue();
        double avg = st == null || st[2] == null ? 0.0 : ((Number) st[2]).doubleValue();
        return toSummary(task, count, avg, Math.max(studentRepository.count(), 1), teacherMap());
    }

    @Transactional
    public Map<String, Object> changeStatus(JwtUserPrincipal principal, Long id, TaskStatusActionRequest req) {
        TrainingTask task = taskRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("实训任务不存在"));
        assertOwnerOrAdmin(principal, task);
        String action = req.action() == null ? "" : req.action().trim().toUpperCase();
        TaskStatus from = task.getStatus();
        TaskStatus to;
        switch (action) {
            case "PUBLISH", "REOPEN" -> {
                if (from == TaskStatus.ARCHIVED) {
                    throw ApiException.badRequest("已归档任务需先恢复草稿再发布");
                }
                to = TaskStatus.PUBLISHED;
            }
            case "CLOSE" -> {
                if (from != TaskStatus.PUBLISHED) {
                    throw ApiException.badRequest("只有进行中的任务可以截止");
                }
                to = TaskStatus.CLOSED;
            }
            case "ARCHIVE" -> to = TaskStatus.ARCHIVED;
            case "DRAFT" -> {
                if (from == TaskStatus.ARCHIVED) {
                    throw ApiException.badRequest("请使用恢复操作");
                }
                to = TaskStatus.DRAFT;
            }
            default -> throw ApiException.badRequest("无效的状态操作：" + req.action());
        }
        task.setStatus(to);
        task.setUpdatedAt(Instant.now());
        task = taskRepository.save(task);
        Object[] st = statsFor(task.getId());
        long count = st == null ? 0 : ((Number) st[1]).longValue();
        double avg = st == null || st[2] == null ? 0.0 : ((Number) st[2]).doubleValue();
        return toSummary(task, count, avg, Math.max(studentRepository.count(), 1), teacherMap());
    }

    @Transactional
    public Map<String, Object> extendDeadline(JwtUserPrincipal principal, Long id, Instant deadline) {
        if (deadline == null) {
            throw ApiException.badRequest("请提供新的截止时间");
        }
        TrainingTask task = taskRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("实训任务不存在"));
        assertOwnerOrAdmin(principal, task);
        task.setDeadline(deadline);
        if (task.getStatus() == TaskStatus.CLOSED && deadline.isAfter(Instant.now())) {
            task.setStatus(TaskStatus.PUBLISHED);
        }
        task.setUpdatedAt(Instant.now());
        task = taskRepository.save(task);
        Object[] st = statsFor(task.getId());
        long count = st == null ? 0 : ((Number) st[1]).longValue();
        double avg = st == null || st[2] == null ? 0.0 : ((Number) st[2]).doubleValue();
        return toSummary(task, count, avg, Math.max(studentRepository.count(), 1), teacherMap());
    }

    @Transactional
    public Map<String, Object> setLateSubmission(JwtUserPrincipal principal, Long id, boolean allowed) {
        TrainingTask task = taskRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("实训任务不存在"));
        assertOwnerOrAdmin(principal, task);
        task.setLateSubmissionAllowed(allowed);
        task.setUpdatedAt(Instant.now());
        task = taskRepository.save(task);
        Object[] st = statsFor(task.getId());
        long count = st == null ? 0 : ((Number) st[1]).longValue();
        double avg = st == null || st[2] == null ? 0.0 : ((Number) st[2]).doubleValue();
        return toSummary(task, count, avg, Math.max(studentRepository.count(), 1), teacherMap());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listStudents() {
        List<Map<String, Object>> result = new ArrayList<>();
        studentRepository.findAllByOrderByStudentNoAsc().forEach(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("studentNo", s.getStudentNo());
            m.put("name", s.getName());
            m.put("className", s.getClassName());
            m.put("avatarColor", s.getAvatarColor());
            result.add(m);
        });
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listTeachers() {
        List<Map<String, Object>> result = new ArrayList<>();
        teacherRepository.findAllByOrderByIdAsc().forEach(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("name", t.getName());
            m.put("title", t.getTitle());
            m.put("department", t.getDepartment());
            m.put("avatarColor", t.getAvatarColor());
            m.put("managedClasses", parseClasses(t.getManagedClasses()));
            result.add(m);
        });
        return result;
    }

    private Map<String, Object> toSummary(TrainingTask task, long count, double avg,
                                          long allStudents, Map<Long, Teacher> teacherById) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", task.getId());
        m.put("code", task.getCode());
        m.put("title", task.getTitle());
        m.put("track", task.getTrack());
        m.put("difficulty", task.getDifficulty());
        m.put("status", task.getStatus().name());
        m.put("statusLabel", taskStatusLabel(task.getStatus()));
        m.put("maxScore", task.getMaxScore());
        m.put("deadline", task.getDeadline());
        m.put("createdAt", task.getCreatedAt());
        m.put("updatedAt", task.getUpdatedAt());
        m.put("rubricVersion", task.getRubricVersion() == null ? 1 : task.getRubricVersion());
        m.put("targetClasses", parseClasses(task.getTargetClasses()));
        m.put("lateSubmissionAllowed", Boolean.TRUE.equals(task.getLateSubmissionAllowed()));
        m.put("ownerTeacherId", task.getOwnerTeacherId());
        Teacher owner = task.getOwnerTeacherId() == null ? null : teacherById.get(task.getOwnerTeacherId());
        m.put("ownerName", owner != null ? owner.getName() : null);

        long targetCount = allStudents;
        List<String> classes = parseClasses(task.getTargetClasses());
        if (!classes.isEmpty()) {
            targetCount = Math.max(studentRepository.countByClassNameIn(classes), 1);
        }
        m.put("submissionCount", count);
        m.put("avgScore", Math.round(avg * 10.0) / 10.0);
        m.put("progress", targetCount > 0 ? Math.min(100, Math.round(count * 100.0 / targetCount)) : 0);
        m.put("rubricTitle", rubricTitle(task.getRubricJson()));
        boolean submitAllowed = task.getStatus() == TaskStatus.PUBLISHED
                && (task.getDeadline() == null
                    || Instant.now().isBefore(task.getDeadline())
                    || Boolean.TRUE.equals(task.getLateSubmissionAllowed()));
        m.put("submitAllowed", submitAllowed);
        return m;
    }

    private Map<Long, Teacher> teacherMap() {
        Map<Long, Teacher> map = new HashMap<>();
        for (Teacher t : teacherRepository.findAllByOrderByIdAsc()) {
            map.put(t.getId(), t);
        }
        return map;
    }

    private Object[] statsFor(Long taskId) {
        for (Object[] row : submissionRepository.aggregateByTask()) {
            if (((Number) row[0]).longValue() == taskId) {
                return row;
            }
        }
        return null;
    }

    private void assertOwnerOrAdmin(JwtUserPrincipal principal, TrainingTask task) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以管理实训任务");
        }
        if (principal.getRole() == UserRole.ADMIN) {
            return;
        }
        if (task.getOwnerTeacherId() == null) {
            return;
        }
        if (principal.getTeacherId() != null && principal.getTeacherId().equals(task.getOwnerTeacherId())) {
            return;
        }
        throw ApiException.forbidden("只能管理自己负责的实训任务");
    }

    private String resolveRubric(String rubricJson, String templateCode) {
        String json = rubricJson;
        if (json == null || json.isBlank()) {
            String template = (templateCode == null || templateCode.isBlank() || !rubricCatalog.hasTemplate(templateCode))
                    ? RubricCatalog.WEB_101 : templateCode;
            json = rubricCatalog.getTemplateJson(template);
        }
        validateRubricJson(json);
        return json;
    }

    private void validateRubricJson(String rubricJson) {
        try {
            Rubric rubric = rubricCatalog.parse(rubricJson);
            RubricValidator.validate(rubric);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Rubric 非法：" + e.getMessage());
        }
    }

    public static List<String> parseClasses(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split("[,，、;；]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private String normalizeClasses(String raw) {
        List<String> classes = parseClasses(raw);
        return classes.isEmpty() ? null : String.join(",", classes);
    }

    private String rubricTitle(String rubricJson) {
        if (rubricJson == null) {
            return null;
        }
        try {
            return rubricCatalog.parse(rubricJson).title();
        } catch (Exception e) {
            return null;
        }
    }

    private String taskStatusLabel(TaskStatus status) {
        return switch (status) {
            case DRAFT -> "草稿";
            case PUBLISHED -> "进行中";
            case CLOSED -> "已截止";
            case ARCHIVED -> "已归档";
        };
    }
}