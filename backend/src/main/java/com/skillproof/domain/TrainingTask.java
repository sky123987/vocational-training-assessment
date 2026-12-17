package com.skillproof.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

@Entity
@Table(name = "training_tasks")
public class TrainingTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String code;

    @Column(nullable = false, length = 128)
    private String title;

    @Lob
    @Column(columnDefinition = "LONGTEXT")
    private String description;

    @Column(length = 64)
    private String track;

    @Column(length = 16)
    private String difficulty;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TaskStatus status = TaskStatus.DRAFT;

    @Column(nullable = true)
    private Instant deadline;

    @Column(name = "max_score", nullable = false)
    private Double maxScore = 100.0;

    @Lob
    @Column(name = "rubric_json", columnDefinition = "LONGTEXT")
    private String rubricJson;

    @Column(name = "rubric_version")
    private Integer rubricVersion = 1;

    @Column(name = "owner_teacher_id")
    private Long ownerTeacherId;

    @Column(name = "target_classes", length = 512)
    private String targetClasses;

    @Column(name = "late_submission_allowed")
    private Boolean lateSubmissionAllowed = false;

    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt = Instant.now();

    public TrainingTask() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getTrack() {
        return track;
    }

    public void setTrack(String track) {
        this.track = track;
    }

    public String getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(String difficulty) {
        this.difficulty = difficulty;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        this.status = status;
    }

    public Instant getDeadline() {
        return deadline;
    }

    public void setDeadline(Instant deadline) {
        this.deadline = deadline;
    }

    public Double getMaxScore() {
        return maxScore;
    }

    public void setMaxScore(Double maxScore) {
        this.maxScore = maxScore;
    }

    public String getRubricJson() {
        return rubricJson;
    }

    public void setRubricJson(String rubricJson) {
        this.rubricJson = rubricJson;
    }

    public Integer getRubricVersion() {
        return rubricVersion;
    }

    public void setRubricVersion(Integer rubricVersion) {
        this.rubricVersion = rubricVersion;
    }

    public Long getOwnerTeacherId() {
        return ownerTeacherId;
    }

    public void setOwnerTeacherId(Long ownerTeacherId) {
        this.ownerTeacherId = ownerTeacherId;
    }

    public String getTargetClasses() {
        return targetClasses;
    }

    public void setTargetClasses(String targetClasses) {
        this.targetClasses = targetClasses;
    }

    public Boolean getLateSubmissionAllowed() {
        return lateSubmissionAllowed;
    }

    public void setLateSubmissionAllowed(Boolean lateSubmissionAllowed) {
        this.lateSubmissionAllowed = lateSubmissionAllowed;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}