package com.mabini.parking.settings;

import com.mabini.parking.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The settings the rest of the system reads. Each value comes from Admin settings if the super admin changed it,
 * and from application.properties otherwise. A change shows up at once, with no restart.
 */
@Component
public class RuntimeSettings {

    public static final List<SettingDefinition> DEFINITIONS = List.of(
            SettingDefinition.number("reservation.max-hours", "reservations", 1, 24),
            SettingDefinition.number("reservation.max-days-ahead", "reservations", 1, 30),
            SettingDefinition.number("reservation.max-per-day", "reservations", 1, 5),
            SettingDefinition.toggle("reservation.closed-on-sundays", "reservations"),
            SettingDefinition.toggle("reservation.block-holidays", "reservations"),
            SettingDefinition.toggle("cards.auto-reserve-default", "reservations"),
            SettingDefinition.number("penalty.no-show-ban-threshold", "penalties", 1, 20),
            SettingDefinition.number("penalty.overstay-suspension-days", "penalties", 1, 30),
            SettingDefinition.toggle("gate.require-both", "gate"),
            SettingDefinition.toggle("cards.required", "cards"),
            SettingDefinition.number("cards.max-mb", "cards", 1, 10));

    private final AppProperties base;
    private final AppSettingRepository repository;
    private volatile Map<String, String> overrides;

    public RuntimeSettings(AppProperties base, AppSettingRepository repository) {
        this.base = base;
        this.repository = repository;
    }

    /** Forget what was read, so the next use reads the saved settings again. Called after the super admin saves. */
    public void refresh() {
        overrides = null;
    }

    private Map<String, String> overrides() {
        Map<String, String> current = overrides;
        if (current == null) {
            Map<String, String> loaded = new HashMap<>();
            repository.findAll().forEach(s -> loaded.put(s.getKey(), s.getValue()));
            overrides = current = loaded;
        }
        return current;
    }

    private int number(String key, int fallback) {
        String saved = overrides().get(key);
        if (saved == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(saved);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private boolean toggle(String key, boolean fallback) {
        String saved = overrides().get(key);
        return saved == null ? fallback : Boolean.parseBoolean(saved);
    }

    /* ------------------------- the groups the services read ------------------------- */

    public AppProperties.ReservationRules reservation() {
        AppProperties.ReservationRules b = base.reservation();
        return new AppProperties.ReservationRules(
                number("reservation.max-hours", b.maxHours()),
                number("reservation.max-days-ahead", b.maxDaysAhead()),
                b.graceMinutes(),
                b.cancelCutoffMinutes(),
                number("reservation.max-per-day", b.maxPerDay()),
                b.autoApprove(),
                toggle("reservation.block-holidays", b.blockHolidays()),
                toggle("reservation.closed-on-sundays", b.closedOnSundays()));
    }

    public AppProperties.Penalty penalty() {
        AppProperties.Penalty b = base.penalty();
        return new AppProperties.Penalty(
                number("penalty.no-show-ban-threshold", b.noShowBanThreshold()),
                number("penalty.overstay-suspension-days", b.overstaySuspensionDays()),
                b.jobEnabled(),
                b.checkSeconds());
    }

    public AppProperties.Gate gate() {
        return new AppProperties.Gate(toggle("gate.require-both", base.gate().requireBoth()));
    }

    public AppProperties.Cards cards() {
        AppProperties.Cards b = base.cards();
        return new AppProperties.Cards(
                toggle("cards.required", b.required()),
                b.dir(),
                overrides().containsKey("cards.max-mb") ? number("cards.max-mb", 3) * 1024L * 1024L : b.maxBytes());
    }

    public AppProperties.VehicleRules vehicle() {
        return base.vehicle();
    }

    /** Whether a new student's class days are reserved automatically once the card is approved. Off unless the super admin turns it on. */
    public boolean autoReserveDefault() {
        return toggle("cards.auto-reserve-default", false);
    }

    /** What application.properties says for every setting, as text (the value used when nothing was changed). */
    Map<String, String> defaults() {
        Map<String, String> d = new HashMap<>();
        AppProperties.ReservationRules r = base.reservation();
        d.put("reservation.max-hours", String.valueOf(r.maxHours()));
        d.put("reservation.max-days-ahead", String.valueOf(r.maxDaysAhead()));
        d.put("reservation.max-per-day", String.valueOf(r.maxPerDay()));
        d.put("reservation.closed-on-sundays", String.valueOf(r.closedOnSundays()));
        d.put("reservation.block-holidays", String.valueOf(r.blockHolidays()));
        d.put("cards.auto-reserve-default", "false");
        d.put("penalty.no-show-ban-threshold", String.valueOf(base.penalty().noShowBanThreshold()));
        d.put("penalty.overstay-suspension-days", String.valueOf(base.penalty().overstaySuspensionDays()));
        d.put("gate.require-both", String.valueOf(base.gate().requireBoth()));
        d.put("cards.required", String.valueOf(base.cards().required()));
        d.put("cards.max-mb", String.valueOf(Math.max(1, base.cards().maxBytes() / (1024 * 1024))));
        return d;
    }

    /** The value in use right now for a key, as text. */
    String current(String key) {
        String saved = overrides().get(key);
        return saved != null ? saved : defaults().get(key);
    }
}
