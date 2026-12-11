package com.mabini.parking.penalty;

import com.mabini.parking.common.enums.PenaltyType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface PenaltyRepository extends JpaRepository<Penalty, Long> {

    boolean existsByReservationIdAndType(Long reservationId, PenaltyType type);

    List<Penalty> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<Penalty> findAllByOrderByCreatedAtDesc(Pageable pageable);

    /** Used by the cleanup: penalty records issued before the cutoff. (A running suspension lives on the account, not here.) */
    @Modifying
    @Query("delete from Penalty p where p.createdAt < :cutoff")
    int deleteBefore(@Param("cutoff") LocalDateTime cutoff);

    @Query("select count(p) from Penalty p where p.createdAt < :cutoff")
    long countBefore(@Param("cutoff") LocalDateTime cutoff);
}
