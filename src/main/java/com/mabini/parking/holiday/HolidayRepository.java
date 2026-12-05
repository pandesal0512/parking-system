package com.mabini.parking.holiday;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface HolidayRepository extends JpaRepository<Holiday, LocalDate> {

    List<Holiday> findByDateGreaterThanEqualOrderByDate(LocalDate from);

    List<Holiday> findByDateBetweenOrderByDate(LocalDate from, LocalDate to);
}
