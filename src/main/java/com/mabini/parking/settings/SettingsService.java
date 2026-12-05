package com.mabini.parking.settings;

import com.mabini.parking.audit.AuditService;
import com.mabini.parking.common.exception.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class SettingsService {

    private final AppSettingRepository repository;
    private final RuntimeSettings runtime;
    private final AuditService audit;
    private final Clock clock;

    public SettingsService(AppSettingRepository repository, RuntimeSettings runtime, AuditService audit, Clock clock) {
        this.repository = repository;
        this.runtime = runtime;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<SettingView> list() {
        Map<String, String> defaults = runtime.defaults();
        Map<String, String> saved = new java.util.HashMap<>();
        repository.findAll().forEach(s -> saved.put(s.getKey(), s.getValue()));
        List<SettingView> out = new ArrayList<>();
        for (SettingDefinition d : RuntimeSettings.DEFINITIONS) {
            String standard = defaults.get(d.key());
            String value = saved.getOrDefault(d.key(), standard);
            out.add(new SettingView(d.key(), d.group(), d.kind().name(), d.min(), d.max(), value, standard, saved.containsKey(d.key())));
        }
        return out;
    }

    /**
     * Saves the changes, all or none. A value equal to application.properties removes the saved row.
     * The caller must call RuntimeSettings.refresh() after this returns, so the new values are used.
     */
    @Transactional
    public void update(Map<String, String> changes, Long actorId) {
        Map<String, String> defaults = runtime.defaults();
        // Check everything first, so a bad value saves nothing.
        Map<String, String> cleaned = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, String> entry : changes.entrySet()) {
            SettingDefinition def = RuntimeSettings.DEFINITIONS.stream()
                    .filter(d -> d.key().equals(entry.getKey())).findFirst()
                    .orElseThrow(() -> ApiException.badRequest("UNKNOWN_SETTING", "That setting does not exist."));
            String value = def.clean(entry.getValue());
            if (value == null) {
                throw ApiException.badRequest("INVALID_SETTING", def.kind() == SettingDefinition.Kind.SWITCH
                        ? "Choose on or off."
                        : "Enter a whole number from " + def.min() + " to " + def.max() + ".");
            }
            cleaned.put(def.key(), value);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        for (Map.Entry<String, String> entry : cleaned.entrySet()) {
            String key = entry.getKey();
            String before = repository.findById(key).map(AppSetting::getValue).orElse(defaults.get(key));
            if (entry.getValue().equals(before)) {
                continue;
            }
            if (entry.getValue().equals(defaults.get(key))) {
                repository.deleteById(key);
            } else {
                AppSetting row = repository.findById(key).orElseGet(AppSetting::new);
                row.setKey(key);
                row.setValue(entry.getValue());
                row.setUpdatedAt(now);
                row.setUpdatedBy(actorId);
                repository.save(row);
            }
            audit.record("SETTING_CHANGED", "SETTING", null, key + ": " + before + " to " + entry.getValue());
        }
    }
}
