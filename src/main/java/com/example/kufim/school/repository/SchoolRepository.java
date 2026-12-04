package com.example.kufim.school.repository;

import com.example.kufim.school.entity.School;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SchoolRepository extends JpaRepository<School, Long> {
    Optional<School> findBySlug(String slug);
    boolean existsBySlug(String slug);
    List<School> findAllByOrderByNameAsc();
}
