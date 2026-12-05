-- Settings the super admin changes in Admin settings. A row only exists for a setting that differs from application.properties.
CREATE TABLE app_settings (
    setting_key   VARCHAR(60)  NOT NULL PRIMARY KEY,
    setting_value VARCHAR(40)  NOT NULL,
    updated_at    TIMESTAMP    NOT NULL,
    updated_by    BIGINT       NULL
);
