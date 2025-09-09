package com.example.jtapi_develop.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Column;
import java.time.LocalDateTime;

@Entity
@Table(name = "license_configuration")
public class LicenseConfiguration {
    
    @Id
    @Column(name = "config_key")
    private String configKey;
    
    @Column(name = "config_value")
    private String configValue;
    
    @Column(name = "description")
    private String description;
    
    @Column(name = "last_updated")
    private LocalDateTime lastUpdated;
    
    public LicenseConfiguration() {}
    
    public LicenseConfiguration(String configKey, String configValue, String description) {
        this.configKey = configKey;
        this.configValue = configValue;
        this.description = description;
        this.lastUpdated = LocalDateTime.now();
    }
    
    // Getters and Setters
    public String getConfigKey() {
        return configKey;
    }
    
    public void setConfigKey(String configKey) {
        this.configKey = configKey;
    }
    
    public String getConfigValue() {
        return configValue;
    }
    
    public void setConfigValue(String configValue) {
        this.configValue = configValue;
        this.lastUpdated = LocalDateTime.now();
    }
    
    public String getDescription() {
        return description;
    }
    
    public void setDescription(String description) {
        this.description = description;
    }
    
    public LocalDateTime getLastUpdated() {
        return lastUpdated;
    }
    
    public void setLastUpdated(LocalDateTime lastUpdated) {
        this.lastUpdated = lastUpdated;
    }
    
    // 便利方法
    public int getIntValue() {
        try {
            return Integer.parseInt(configValue);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
    
    public LocalDateTime getDateTimeValue() {
        try {
            return LocalDateTime.parse(configValue);
        } catch (Exception e) {
            return null;
        }
    }
    
    public boolean getBooleanValue() {
        return Boolean.parseBoolean(configValue);
    }
}