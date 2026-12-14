package com.mabini.parking.pilot;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface PilotScanRepository extends JpaRepository<PilotScan, Long> {

    @Query("select p from PilotScan p where p.scannedAt >= :from and p.scannedAt < :to order by p.scannedAt desc")
    List<PilotScan> between(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select p from PilotScan p where p.identifier = :identifier order by p.scannedAt desc, p.id desc")
    List<PilotScan> latestForIdentifier(@Param("identifier") String identifier, Pageable pageable);

    boolean existsByClientId(String clientId);

    @Query("select p.photo from PilotScan p where p.photo is not null")
    List<String> allPhotos();

    @Modifying
    @Query("delete from PilotScan")
    int deleteEverything();
}
