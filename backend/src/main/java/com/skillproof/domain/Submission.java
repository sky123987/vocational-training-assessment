package com.skillproof.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "submissions")
public class Submission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false)
    private TrainingTask task;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "repo_url", length = 512)
    private String repoUrl;

    @Column(name = "commit_id", length = 128)
    private String commitId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SubmissionStatus status = SubmissionStatus.QUEUED;

    @Column(name = "total_score")
    private Double totalScore;

    @Column(name = "final_score")
    private Double finalScore;

    @Column(name = "submitted_at")
    private Instant submittedAt = Instant.now();

    @Column(name = "evaluated_at")
    private Instant evaluatedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Lob
    @Column(name = "summary_text", columnDefinition = "LONGTEXT")
    private String summaryText;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    private Teacher reviewer;

    @Lob
    @Column(name = "review_comment", columnDefinition = "LONGTEXT")
    private String reviewComment;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "rubric_version")
    private Integer rubricVersion;

    @Lob
    @Column(name = "rubric_snapshot", columnDefinition = "LONGTEXT")
    private String rubricSnapshot;

    @Column(name = "superseded")
    private Boolean superseded = false;

    @Column(name = "submitted_late")
    private Boolean submittedLate = false;

    public Submission() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public TrainingTask getTask() {
        return task;
    }

    public void setTask(TrainingTask task) {
        this.task = task;
    }

    public Student getStudent() {
        return student;
    }

    public void setStudent(Student student) {
        this.student = student;
    }

    public String getRepoUrl() {
        return repoUrl;
    }

    public void setRepoUrl(String repoUrl) {
        this.repoUrl = repoUrl;
    }

    public String getCommitId() {
        return commitId;
    }

    public void setCommitId(String commitId) {
        this.commitId = commitId;
    }

    public SubmissionStatus getStatus() {
        return status;
    }

    public void setStatus(SubmissionStatus status) {
        this.status = status;
    }

    public Double getTotalScore() {
        return totalScore;
    }

    public void setTotalScore(Double totalScore) {
        this.totalScore = totalScore;
    }

    public Double getFinalScore() {
        return finalScore;
    }

    public void setFinalScore(Double finalScore) {
        this.finalScore = finalScore;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public void setEvaluatedAt(Instant evaluatedAt) {
        this.evaluatedAt = evaluatedAt;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public String getSummaryText() {
        return summaryText;
    }

    public void setSummaryText(String summaryText) {
        this.summaryText = summaryText;
    }

    public Teacher getReviewer() {
        return reviewer;
    }

    public void setReviewer(Teacher reviewer) {
        this.reviewer = reviewer;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public void setReviewComment(String reviewComment) {
        this.reviewComment = reviewComment;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public Integer getRubricVersion() {
        return rubricVersion;
    }

    public void setRubricVersion(Integer rubricVersion) {
        this.rubricVersion = rubricVersion;
    }

    public String getRubricSnapshot() {
        return rubricSnapshot;
    }

    public void setRubricSnapshot(String rubricSnapshot) {
        this.rubricSnapshot = rubricSnapshot;
    }

    public Boolean getSuperseded() {
        return superseded;
    }

    public void setSuperseded(Boolean superseded) {
        this.superseded = superseded;
    }

    public Boolean getSubmittedLate() {
        return submittedLate;
    }

    public void setSubmittedLate(Boolean submittedLate) {
        this.submittedLate = submittedLate;
    }
}