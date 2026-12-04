package com.example.kufim.festival.repository;

import com.example.kufim.festival.entity.Festival;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FestivalRepository extends JpaRepository<Festival, Long> {
    Optional<Festival> findBySchoolIdAndSlug(Long schoolId, String slug);
    boolean existsBySchoolIdAndSlug(Long schoolId, String slug);
    List<Festival> findByIsPublicTrueOrderByStartAtDesc();
    List<Festival> findBySchoolIdAndIsPublicTrueOrderByStartAtDesc(Long schoolId);
    List<Festival> findBySchoolIdOrderByStartAtDesc(Long schoolId);
    List<Festival> findAllByOrderByStartAtDesc();
    long countBySchoolId(Long schoolId);
    boolean existsBySchoolIdAndEverPublishedTrue(Long schoolId);
}
