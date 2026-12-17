package com.skillproof.repo;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.skillproof.domain.TaskStatus;
import com.skillproof.domain.TrainingTask;

public interface TrainingTaskRepository extends JpaRepository<TrainingTask, Long> {

    Optional<TrainingTask> findByCode(String code);

    List<TrainingTask> findAllByOrderByCreatedAtDesc();

    List<TrainingTask> findByStatusOrderByCreatedAtDesc(TaskStatus status);
}