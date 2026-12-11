package com.mabini.parking.log;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface DeniedAttemptRepository extends JpaRepository<DeniedAttempt, Long> {

    List<DeniedAttempt> findByPhoto(String photo);

    List<DeniedAttempt> findAllByOrderByAttemptedAtDesc(Pageable pageable);

    long countByAttemptedAtBetween(LocalDateTime from, LocalDateTime to);

    @Query("select d.photo from DeniedAttempt d where d.attemptedAt < :cutoff and d.photo is not null")
    List<String> photosBefore(@Param("cutoff") LocalDateTime cutoff);

    @Query("select count(d) from DeniedAttempt d where d.attemptedAt < :cutoff")
    long countBefore(@Param("cutoff") LocalDateTime cutoff);

    @Modifying
    @Query("delete from DeniedAttempt d where d.attemptedAt < :cutoff")
    int deleteBefore(@Param("cutoff") LocalDateTime cutoff);
}
