package com.example.kufim.booth.repository;

import com.example.kufim.booth.entity.Booth;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BoothRepository extends JpaRepository<Booth, Long> {

    Page<Booth> findAllByDeletedFalse(Pageable pageable);

    Optional<Booth> findByIdAndDeletedFalse(Long id);
    java.util.List<Booth> findAllByDeletedFalseOrderByIdAsc();
    Optional<Booth> findByBoothCodeAndDeletedFalse(String boothCode);
    java.util.List<Booth> findAllByFestivalIdAndDeletedFalseOrderByIdAsc(Long festivalId);
    boolean existsByFestivalIdAndDeletedFalse(Long festivalId);

    /**
     * 부스가 속한 축제의 ID만 읽습니다.
     *
     * <p>엔터티를 꺼내 {@code getFestival()}을 타면 트랜잭션 밖에서 지연 로딩이 터집니다.
     * 축제 자체가 필요할 때는 이 ID로 축제를 따로 조회합니다.
     */
    @Query("select b.festival.id from Booth b where b.id = :id and b.deleted = false")
    Optional<Long> findFestivalId(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booth b where b.id = :id and b.deleted = false")
    Optional<Booth> lockActive(@Param("id") Long id);
}
