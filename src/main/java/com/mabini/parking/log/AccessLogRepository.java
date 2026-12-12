package com.mabini.parking.log;

import com.mabini.parking.common.enums.ParkingArea;
import com.mabini.parking.common.enums.VehicleType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AccessLogRepository extends JpaRepository<AccessLog, Long> {

    List<AccessLog> findByEntryPhoto(String entryPhoto);

    List<AccessLog> findByExitPhoto(String exitPhoto);

    boolean existsByVehicleIdAndExitTimeIsNull(Long vehicleId);

    /** The open (still inside) visit for this plate, for members and visitors who gave a plate. */
    Optional<AccessLog> findFirstByIdentifierReadAndExitTimeIsNullOrderByEntryTimeDesc(String identifierRead);

    long countByAreaAndVehicleTypeAndExitTimeIsNull(ParkingArea area, VehicleType vehicleType);

    /** Vehicles still inside after their reservation ended (flagged by the background check). */
    long countByExitTimeIsNullAndOverstayTrue();

    List<AccessLog> findByExitTimeIsNullOrderByEntryTimeDesc();

    List<AccessLog> findAllByOrderByEntryTimeDesc(Pageable pageable);

    /** Still inside although the reservation ended before "cutoff" (end + grace has passed). */
    @Query("select l from AccessLog l where l.exitTime is null and l.reservation is not null "
            + "and l.overstay = false and l.reservation.endTime < :cutoff")
    List<AccessLog> findOverstaying(@Param("cutoff") LocalDateTime cutoff);

    /** Used by the cleanup job: finished visits older than the cutoff. */
    @Query("select l.entryPhoto from AccessLog l where l.exitTime is not null and l.entryTime < :cutoff and l.entryPhoto is not null")
    java.util.List<String> entryPhotosOfFinishedBefore(@Param("cutoff") LocalDateTime cutoff);

    @Query("select l.exitPhoto from AccessLog l where l.exitTime is not null and l.entryTime < :cutoff and l.exitPhoto is not null")
    java.util.List<String> exitPhotosOfFinishedBefore(@Param("cutoff") LocalDateTime cutoff);

    @Modifying
    @Query("delete from AccessLog l where l.exitTime is not null and l.entryTime < :cutoff")
    int deleteFinishedBefore(@Param("cutoff") LocalDateTime cutoff);

    /** The most recent visit of a vehicle (open or finished). */
    java.util.Optional<AccessLog> findFirstByVehicleIdOrderByEntryTimeDesc(Long vehicleId);

    /** Photo file names of the visits the cleanup is about to delete (so the files can be deleted too). */
    @Query("select l.entryPhoto from AccessLog l where l.exitTime is not null and l.entryTime < :cutoff and l.entryPhoto is not null")
    List<String> entryPhotosBefore(@Param("cutoff") LocalDateTime cutoff);

    @Query("select l.exitPhoto from AccessLog l where l.exitTime is not null and l.entryTime < :cutoff and l.exitPhoto is not null")
    List<String> exitPhotosBefore(@Param("cutoff") LocalDateTime cutoff);

    /** How many finished visits the cleanup would delete for this cutoff. */
    @Query("select count(l) from AccessLog l where l.exitTime is not null and l.entryTime < :cutoff")
    long countFinishedBefore(@Param("cutoff") LocalDateTime cutoff);

    /** Visits that started in [from, to), with everything the export needs loaded in one query. */
    @Query("select l from AccessLog l left join fetch l.vehicle v left join fetch v.owner "
            + "left join fetch l.reservation where l.entryTime >= :from and l.entryTime < :to order by l.entryTime")
    List<AccessLog> findForExport(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    long countByEntryTimeBetween(LocalDateTime from, LocalDateTime to);

    @Query("select l from AccessLog l where l.vehicle.owner.id = :ownerId order by l.entryTime desc")
    List<AccessLog> findByOwner(@Param("ownerId") Long ownerId, Pageable pageable);
}
