package com.example.kufim.admin.repository;

import com.example.kufim.admin.entity.AdminFestival;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminFestivalRepository extends JpaRepository<AdminFestival, Long> {
    boolean existsByAdminAccountIdAndFestivalId(Long adminAccountId, Long festivalId);
    List<AdminFestival> findByAdminAccountId(Long adminAccountId);
    List<AdminFestival> findByFestivalId(Long festivalId);
    void deleteByAdminAccountId(Long adminAccountId);
    void deleteByFestivalId(Long festivalId);
}
