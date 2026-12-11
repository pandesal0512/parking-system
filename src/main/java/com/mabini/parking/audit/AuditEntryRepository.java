package com.mabini.parking.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, Long> {

    List<AuditEntry> findTop200ByOrderByCreatedAtDesc();

    /**
     * Entries the cleanup deletes: older than the cutoff, except the record of a retention setting being changed.
     * Those are kept, so changing how long records are kept always leaves a trace.
     */
    @Modifying
    @Query("delete from AuditEntry a where a.createdAt < :cutoff "
            + "and not (a.action = 'SETTING_CHANGED' and a.details like 'retention.%')")
    int deleteOld(@Param("cutoff") LocalDateTime cutoff);

    @Query("select count(a) from AuditEntry a where a.createdAt < :cutoff "
            + "and not (a.action = 'SETTING_CHANGED' and a.details like 'retention.%')")
    long countOld(@Param("cutoff") LocalDateTime cutoff);
}
