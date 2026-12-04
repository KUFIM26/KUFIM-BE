package com.example.kufim.admin.repository;

import com.example.kufim.admin.entity.AdminSchool;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminSchoolRepository extends JpaRepository<AdminSchool, Long> {
    boolean existsByAdminAccountIdAndSchoolId(Long adminAccountId, Long schoolId);
    List<AdminSchool> findByAdminAccountId(Long adminAccountId);
    List<AdminSchool> findBySchoolId(Long schoolId);
    void deleteByAdminAccountId(Long adminAccountId);
}
