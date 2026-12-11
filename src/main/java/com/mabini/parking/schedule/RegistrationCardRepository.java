package com.mabini.parking.schedule;

import com.mabini.parking.common.enums.CardStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface RegistrationCardRepository extends JpaRepository<RegistrationCard, Long> {

    Optional<RegistrationCard> findByUserId(Long userId);

    boolean existsByUserId(Long userId);

    /** Cards with their owner loaded, newest upload first. */
    @Query("select c from RegistrationCard c join fetch c.user order by c.uploadedAt desc")
    List<RegistrationCard> findAllWithUser();

    /** The students whose class days should be booked automatically. */
    @Query("select c.user.id from RegistrationCard c where c.status = :status and c.autoReserve = true")
    List<Long> findAutoReserveUserIds(@Param("status") CardStatus status);

    /** Rejected cards that were reviewed before the cutoff (for the cleanup). */
    @Query("select c from RegistrationCard c where c.status = :status and c.reviewedAt < :cutoff")
    List<RegistrationCard> findReviewedBefore(@Param("status") CardStatus status, @Param("cutoff") LocalDateTime cutoff);

    @Query("select count(c) from RegistrationCard c where c.status = :status and c.reviewedAt < :cutoff")
    long countReviewedBefore(@Param("status") CardStatus status, @Param("cutoff") LocalDateTime cutoff);

    @Query("select c from RegistrationCard c join fetch c.user where c.status = :status order by c.uploadedAt desc")
    List<RegistrationCard> findByStatusWithUser(@Param("status") CardStatus status);
}
