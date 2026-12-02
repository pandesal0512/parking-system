package com.mabini.parking.schedule;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ClassScheduleEntryRepository extends JpaRepository<ClassScheduleEntry, Long> {

    List<ClassScheduleEntry> findByCardId(Long cardId);

    @Modifying
    @Query("delete from ClassScheduleEntry e where e.card.id = :cardId")
    void deleteByCardId(@Param("cardId") Long cardId);
}
