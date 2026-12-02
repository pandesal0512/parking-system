package com.mabini.parking.schedule;

import com.mabini.parking.common.enums.CardStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RegistrationCardRepository extends JpaRepository<RegistrationCard, Long> {

    Optional<RegistrationCard> findByUserId(Long userId);

    boolean existsByUserId(Long userId);

    /** Cards with their owner loaded, newest upload first. */
    @Query("select c from RegistrationCard c join fetch c.user order by c.uploadedAt desc")
    List<RegistrationCard> findAllWithUser();

    @Query("select c from RegistrationCard c join fetch c.user where c.status = :status order by c.uploadedAt desc")
    List<RegistrationCard> findByStatusWithUser(@Param("status") CardStatus status);
}
