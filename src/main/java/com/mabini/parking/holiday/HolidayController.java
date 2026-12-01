package com.mabini.parking.holiday;

import com.mabini.parking.common.Roles;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
public class HolidayController {

    public record HolidayResponse(LocalDate date, String name) {
        static HolidayResponse of(Holiday h) {
            return new HolidayResponse(h.getDate(), h.getName());
        }
    }

    public record HolidayRequest(@NotNull LocalDate date, @NotBlank @Size(max = 100) String name,
                                 Boolean cancelReservations) {
    }

    public record AddedResponse(LocalDate date, String name, int cancelledReservations) {
    }

    private final HolidayService service;

    public HolidayController(HolidayService service) {
        this.service = service;
    }

    /** Any logged-in person: the calendar greys these days out. */
    @GetMapping("/holidays")
    public List<HolidayResponse> list() {
        return service.upcoming().stream().map(HolidayResponse::of).toList();
    }

    /**
     * Close a day: a holiday, a flood, a class suspension for this area only. Staff can do this themselves.
     * With "cancelReservations": true, reservations already made for that day are cancelled too.
     */
    @PostMapping("/manager/holidays")
    @PreAuthorize(Roles.STAFF)
    public AddedResponse add(@Valid @RequestBody HolidayRequest request) {
        HolidayService.Added added = service.add(request.date(), request.name(), Boolean.TRUE.equals(request.cancelReservations()));
        return new AddedResponse(added.holiday().getDate(), added.holiday().getName(), added.cancelledReservations());
    }

    @DeleteMapping("/manager/holidays/{date}")
    @PreAuthorize(Roles.STAFF)
    public void remove(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        service.remove(date);
    }
}
