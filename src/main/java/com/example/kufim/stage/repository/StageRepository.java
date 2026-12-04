package com.example.kufim.stage.repository;

import com.example.kufim.stage.entity.Stage;
import org.springframework.data.jpa.repository.JpaRepository;



public interface StageRepository extends JpaRepository<Stage, Long> {
    java.util.List<Stage> findAllByFestivalIdOrderByDisplayOrderAscIdAsc(Long festivalId);
}
