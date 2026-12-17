package com.skillproof.repo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.skillproof.domain.Student;

public interface StudentRepository extends JpaRepository<Student, Long> {

    Optional<Student> findByStudentNo(String studentNo);

    boolean existsByStudentNo(String studentNo);

    List<Student> findAllByOrderByStudentNoAsc();

    @Query("select distinct s.className from Student s where s.className is not null and s.className <> '' order by s.className")
    List<String> findDistinctClassNames();

    long countByClassNameIn(Collection<String> classNames);
}