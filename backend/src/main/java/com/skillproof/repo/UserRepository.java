package com.skillproof.repo;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.skillproof.domain.User;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    Optional<User> findByStudentId(Long studentId);

    Optional<User> findByTeacherId(Long teacherId);
}