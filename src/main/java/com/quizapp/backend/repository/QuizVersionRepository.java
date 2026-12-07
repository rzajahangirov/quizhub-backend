package com.quizapp.backend.repository;

import com.quizapp.backend.entity.QuizVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface QuizVersionRepository extends JpaRepository<QuizVersion, UUID> {
}
