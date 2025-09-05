package com.example.jtapi_develop.repository;

import com.example.jtapi_develop.entity.LicenseConfiguration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface LicenseConfigurationRepository extends JpaRepository<LicenseConfiguration, String> {
    
    /**
     * 根據配置鍵查找配置
     */
    Optional<LicenseConfiguration> findByConfigKey(String configKey);
    
    /**
     * 檢查配置是否存在
     */
    boolean existsByConfigKey(String configKey);
    
    /**
     * 獲取整數類型配置值，如果不存在則返回默認值
     */
    @Query("SELECT CASE WHEN c.configValue IS NOT NULL THEN CAST(c.configValue AS int) ELSE :defaultValue END FROM LicenseConfiguration c WHERE c.configKey = :configKey")
    Integer findIntValueByConfigKey(String configKey, int defaultValue);
}