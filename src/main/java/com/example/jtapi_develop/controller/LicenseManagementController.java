package com.example.jtapi_develop.controller;

import com.example.jtapi_develop.service.LicenseService;
import com.example.jtapi_develop.entity.LicenseConfiguration;
import com.example.jtapi_develop.repository.LicenseConfigurationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.HashMap;

@RestController
@RequestMapping("/api/license-management")
public class LicenseManagementController {

    @Autowired
    private LicenseService licenseService;
    
    @Autowired
    private LicenseConfigurationRepository licenseConfigRepository;
    
    @Autowired
    private DataSource dataSource;

    /**
     * 獲取授權系統狀態
     * GET /api/license-management/status
     */
    @GetMapping("/status")
    public ResponseEntity<String> getLicenseStatus() {
        try {
            String status = licenseService.getLicenseStatus();
            return ResponseEntity.ok(status);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("獲取授權狀態失敗：" + e.getMessage());
        }
    }

    /**
     * 更新最大併發用戶數
     * POST /api/license-management/update-max-users
     * Body: {"maxUsers": 30}
     */
    @PostMapping("/update-max-users")
    public ResponseEntity<String> updateMaxUsers(@RequestBody Map<String, Object> request) {
        try {
            Integer maxUsers = (Integer) request.get("maxUsers");
            if (maxUsers == null || maxUsers <= 0) {
                return ResponseEntity.badRequest().body("無效的最大用戶數：" + maxUsers);
            }

            boolean success = licenseService.updateMaxConcurrentUsers(maxUsers);
            if (success) {
                return ResponseEntity.ok("最大併發用戶數已更新為：" + maxUsers);
            } else {
                return ResponseEntity.internalServerError().body("更新失敗");
            }
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("更新最大用戶數失敗：" + e.getMessage());
        }
    }

    /**
     * 更新授權到期時間
     * POST /api/license-management/update-expiry-date
     * Body: {"expiryDate": "2026-09-05T13:00:00"}
     */
    @PostMapping("/update-expiry-date")
    public ResponseEntity<String> updateExpiryDate(@RequestBody Map<String, String> request) {
        try {
            String expiryDateStr = request.get("expiryDate");
            if (expiryDateStr == null || expiryDateStr.isEmpty()) {
                return ResponseEntity.badRequest().body("請提供到期時間");
            }

            LocalDateTime expiryDate = LocalDateTime.parse(expiryDateStr);
            boolean success = licenseService.updateLicenseExpiryDate(expiryDate);
            
            if (success) {
                return ResponseEntity.ok("授權到期時間已更新為：" + expiryDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            } else {
                return ResponseEntity.internalServerError().body("更新失敗");
            }
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("更新到期時間失敗：" + e.getMessage() + "。請使用格式：yyyy-MM-ddTHH:mm:ss");
        }
    }

    /**
     * 設置授權系統啟用狀態
     * POST /api/license-management/set-enabled
     * Body: {"enabled": true}
     */
    @PostMapping("/set-enabled")
    public ResponseEntity<String> setLicenseEnabled(@RequestBody Map<String, Boolean> request) {
        try {
            Boolean enabled = request.get("enabled");
            if (enabled == null) {
                return ResponseEntity.badRequest().body("請提供啟用狀態（true/false）");
            }

            boolean success = licenseService.setLicenseEnabled(enabled);
            if (success) {
                return ResponseEntity.ok("授權系統已" + (enabled ? "啟用" : "停用"));
            } else {
                return ResponseEntity.internalServerError().body("設置失敗");
            }
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("設置授權狀態失敗：" + e.getMessage());
        }
    }

    /**
     * 快速設置授權配置（組合 API）
     * POST /api/license-management/quick-config
     * Body: {
     *   "maxUsers": 25,
     *   "expiryDate": "2026-09-05T13:00:00",
     *   "enabled": true
     * }
     */
    @PostMapping("/quick-config")
    public ResponseEntity<String> quickConfig(@RequestBody Map<String, Object> request) {
        try {
            StringBuilder result = new StringBuilder();
            result.append("=== 快速配置結果 ===\n");

            // 更新最大用戶數
            if (request.containsKey("maxUsers")) {
                Integer maxUsers = (Integer) request.get("maxUsers");
                if (maxUsers != null && maxUsers > 0) {
                    boolean success = licenseService.updateMaxConcurrentUsers(maxUsers);
                    result.append("最大用戶數: ").append(success ? "✅ 已更新為 " + maxUsers : "❌ 更新失敗").append("\n");
                }
            }

            // 更新到期時間
            if (request.containsKey("expiryDate")) {
                String expiryDateStr = (String) request.get("expiryDate");
                if (expiryDateStr != null && !expiryDateStr.isEmpty()) {
                    try {
                        LocalDateTime expiryDate = LocalDateTime.parse(expiryDateStr);
                        boolean success = licenseService.updateLicenseExpiryDate(expiryDate);
                        result.append("到期時間: ").append(success ? "✅ 已更新為 " + expiryDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : "❌ 更新失敗").append("\n");
                    } catch (Exception e) {
                        result.append("到期時間: ❌ 格式錯誤\n");
                    }
                }
            }

            // 更新啟用狀態
            if (request.containsKey("enabled")) {
                Boolean enabled = (Boolean) request.get("enabled");
                if (enabled != null) {
                    boolean success = licenseService.setLicenseEnabled(enabled);
                    result.append("系統狀態: ").append(success ? "✅ 已設為" + (enabled ? "啟用" : "停用") : "❌ 設置失敗").append("\n");
                }
            }

            result.append("\n當前系統狀態:\n");
            result.append(licenseService.getLicenseStatus());

            return ResponseEntity.ok(result.toString());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body("快速配置失敗：" + e.getMessage());
        }
    }

    /**
     * 檢查用戶授權狀態（用於自動登出）
     * GET /api/license-management/check-license?userId=xxx
     */
    @GetMapping("/check-license")
    public ResponseEntity<Map<String, Object>> checkUserLicense(@RequestParam String userId) {
        Map<String, Object> result = new HashMap<>();
        
        try {
            // 1. 獲取用戶的會話ID
            String sessionId = licenseService.getSessionIdByUserId(userId);
            if (sessionId == null) {
                result.put("valid", false);
                result.put("reason", "用戶未登入或會話不存在");
                return ResponseEntity.ok(result);
            }
            
            // 2. 檢查會話是否有效
            boolean isValid = licenseService.isSessionValid(sessionId);
            result.put("valid", isValid);
            result.put("sessionId", sessionId);
            
            if (!isValid) {
                result.put("reason", "授權已失效，請重新登入");
            } else {
                result.put("reason", "授權有效");
            }
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            result.put("valid", false);
            result.put("reason", "檢查授權狀態失敗：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 檢查會話授權狀態
     * GET /api/license-management/check-session?sessionId=xxx
     */
    @GetMapping("/check-session")
    public ResponseEntity<Map<String, Object>> checkSessionLicense(@RequestParam String sessionId) {
        Map<String, Object> result = new HashMap<>();
        
        try {
            boolean isValid = licenseService.isSessionValid(sessionId);
            result.put("valid", isValid);
            result.put("sessionId", sessionId);
            
            if (!isValid) {
                result.put("reason", "會話已失效，請重新登入");
            } else {
                result.put("reason", "會話有效");
            }
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            result.put("valid", false);
            result.put("reason", "檢查會話狀態失敗：" + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 強制初始化數據庫表和數據
     * POST /api/license-management/force-init
     */
    @PostMapping("/force-init")
    public ResponseEntity<String> forceInitDatabase() {
        StringBuilder result = new StringBuilder();
        result.append("=== 強制數據庫初始化 ===\n");
        
        try (Connection conn = dataSource.getConnection()) {
            // 1. 檢查表是否存在
            boolean tableExists = checkTableExists(conn, "LicenseConfiguration");
            result.append("表存在狀態: ").append(tableExists ? "✅ 已存在" : "❌ 不存在").append("\n");
            
            // 2. 如果表不存在，創建表
            if (!tableExists) {
                createLicenseConfigurationTable(conn);
                result.append("創建表: ✅ 成功創建 LicenseConfiguration 表\n");
            }
            
            // 3. 插入或更新配置數據
            insertOrUpdateConfigurations(conn);
            result.append("配置數據: ✅ 已初始化/更新\n");
            
            // 4. 驗證數據
            result.append("\n=== 驗證結果 ===\n");
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT configKey, configValue, description FROM LicenseConfiguration ORDER BY configKey")) {
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    result.append("- ").append(rs.getString("configKey"))
                          .append(": ").append(rs.getString("configValue"))
                          .append(" (").append(rs.getString("description")).append(")\n");
                }
            }
            
            result.append("\n🎉 數據庫強制初始化完成！");
            return ResponseEntity.ok(result.toString());
            
        } catch (Exception e) {
            result.append("❌ 初始化失敗: ").append(e.getMessage());
            return ResponseEntity.internalServerError().body(result.toString());
        }
    }
    
    /**
     * 數據庫診斷
     * GET /api/license-management/db-diagnosis
     */
    @GetMapping("/db-diagnosis")
    public ResponseEntity<String> databaseDiagnosis() {
        StringBuilder diagnosis = new StringBuilder();
        diagnosis.append("=== 數據庫診斷報告 ===\n");
        
        try (Connection conn = dataSource.getConnection()) {
            // 連接信息
            diagnosis.append("數據庫連接: ✅ 正常\n");
            diagnosis.append("數據庫URL: ").append(conn.getMetaData().getURL()).append("\n");
            diagnosis.append("數據庫產品: ").append(conn.getMetaData().getDatabaseProductName()).append("\n");
            diagnosis.append("數據庫版本: ").append(conn.getMetaData().getDatabaseProductVersion()).append("\n");
            
            // 檢查表
            boolean tableExists = checkTableExists(conn, "LicenseConfiguration");
            diagnosis.append("\nLicenseConfiguration表: ").append(tableExists ? "✅ 存在" : "❌ 不存在").append("\n");
            
            if (tableExists) {
                // 檢查數據
                try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM LicenseConfiguration")) {
                    ResultSet rs = ps.executeQuery();
                    if (rs.next()) {
                        int count = rs.getInt(1);
                        diagnosis.append("配置記錄數量: ").append(count).append("\n");
                    }
                }
                
                // 列出所有配置
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT configKey, configValue, lastUpdated FROM LicenseConfiguration ORDER BY configKey")) {
                    ResultSet rs = ps.executeQuery();
                    diagnosis.append("\n當前配置:\n");
                    while (rs.next()) {
                        diagnosis.append("- ").append(rs.getString("configKey"))
                                 .append(" = ").append(rs.getString("configValue"))
                                 .append(" (更新時間: ").append(rs.getString("lastUpdated")).append(")\n");
                    }
                }
            }
            
            // JPA Repository 測試
            try {
                long jpaCount = licenseConfigRepository.count();
                diagnosis.append("\nJPA Repository測試: ✅ 正常，記錄數: ").append(jpaCount).append("\n");
            } catch (Exception e) {
                diagnosis.append("\nJPA Repository測試: ❌ 失敗 - ").append(e.getMessage()).append("\n");
            }
            
            return ResponseEntity.ok(diagnosis.toString());
            
        } catch (Exception e) {
            diagnosis.append("❌ 診斷失敗: ").append(e.getMessage());
            return ResponseEntity.internalServerError().body(diagnosis.toString());
        }
    }
    
    // 私有方法
    private boolean checkTableExists(Connection conn, String tableName) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = ?")) {
            ps.setString(1, tableName);
            ResultSet rs = ps.executeQuery();
            return rs.next() && rs.getInt(1) > 0;
        }
    }
    
    private void createLicenseConfigurationTable(Connection conn) throws Exception {
        String createTableSQL = """
            CREATE TABLE LicenseConfiguration (
                configKey NVARCHAR(255) PRIMARY KEY,
                configValue NVARCHAR(MAX),
                description NVARCHAR(500),
                lastUpdated DATETIME2 DEFAULT GETDATE()
            )
            """;
        
        try (PreparedStatement ps = conn.prepareStatement(createTableSQL)) {
            ps.executeUpdate();
        }
    }
    
    private void insertOrUpdateConfigurations(Connection conn) throws Exception {
        String mergeSQL = """
            MERGE LicenseConfiguration AS target
            USING (VALUES (?, ?, ?)) AS source (configKey, configValue, description)
            ON target.configKey = source.configKey
            WHEN MATCHED THEN 
                UPDATE SET configValue = source.configValue, 
                          description = source.description, 
                          lastUpdated = GETDATE()
            WHEN NOT MATCHED THEN
                INSERT (configKey, configValue, description, lastUpdated)
                VALUES (source.configKey, source.configValue, source.description, GETDATE())
            """;
        
        // 配置數據
        String[][] configs = {
            {"MAX_CONCURRENT_USERS", "30", "最大併發用戶數量限制"},
            {"LICENSE_EXPIRY_DATE", "2026-09-05T13:00:00", "授權系統到期時間"},
            {"LICENSE_ENABLED", "true", "是否啟用授權檢查"}
        };
        
        for (String[] config : configs) {
            try (PreparedStatement ps = conn.prepareStatement(mergeSQL)) {
                ps.setString(1, config[0]);
                ps.setString(2, config[1]);
                ps.setString(3, config[2]);
                ps.executeUpdate();
            }
        }
    }
}