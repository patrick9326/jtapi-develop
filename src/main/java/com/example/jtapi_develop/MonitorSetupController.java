package com.example.jtapi_develop;

import com.example.jtapi_develop.entity.MonitorPermission;
import com.example.jtapi_develop.repository.MonitorPermissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.Map;

@RestController
@RequestMapping("/api/monitor-setup")
public class MonitorSetupController {
    
    @Autowired
    private PhoneCallService phoneCallService;
    
    @Autowired
    private MonitorPermissionRepository monitorPermissionRepository;
    
    @Autowired
    private DataSource dataSource;
    
    /**
     * 為所有可被監聽的分機設置 JTAPI 監聽器
     */
    @PostMapping("/setup-all-listeners")
    public String setupAllMonitorListeners() {
        try {
            // 從數據庫獲取所有被監聽的分機
            List<String> allTargetExtensions = getAllTargetExtensions();
            
            if (allTargetExtensions.isEmpty()) {
                return "❌ 沒有找到任何可被監聽的分機";
            }
            
            int successCount = 0;
            StringBuilder result = new StringBuilder();
            result.append("🔧 開始為所有可被監聽的分機設置 JTAPI 監聽器:\n\n");
            
            for (String extension : allTargetExtensions) {
                try {
                    phoneCallService.setupListenerForExtension(extension);
                    result.append("✅ 分機 ").append(extension).append(" - 監聽器設置成功\n");
                    successCount++;
                } catch (Exception e) {
                    result.append("❌ 分機 ").append(extension).append(" - 設置失敗: ").append(e.getMessage()).append("\n");
                }
            }
            
            result.append("\n📊 設置完成: ").append(successCount).append("/").append(allTargetExtensions.size()).append(" 成功");
            result.append("\n\n🎯 現在這些分機的通話狀態變化會自動推送 SSE 事件到監聽列表");
            
            return result.toString();
            
        } catch (Exception e) {
            return "❌ 設置監聽器失敗: " + e.getMessage();
        }
    }
    
    /**
     * 獲取所有可被監聽的分機號碼（公開方法）
     */
    public List<String> getAllTargetExtensions() {
        return monitorPermissionRepository.findAllTargetExtensions();
    }
    
    /**
     * 添加監聽權限
     * POST /api/monitor-setup/add-permission
     * Body: {"supervisorId": "2420", "targetExtension": "1420"}
     */
    @PostMapping("/add-permission")
    public String addMonitorPermission(@RequestBody Map<String, String> request) {
        try {
            String supervisorId = request.get("supervisorId");
            String targetExtension = request.get("targetExtension");
            
            if (supervisorId == null || targetExtension == null) {
                return "❌ 缺少必要參數 supervisorId 或 targetExtension";
            }
            
            MonitorPermission permission = new MonitorPermission(supervisorId, targetExtension);
            monitorPermissionRepository.save(permission);
            
            return String.format("✅ 成功添加監聽權限: 監督者 %s 可監聽分機 %s", supervisorId, targetExtension);
            
        } catch (Exception e) {
            return "❌ 添加監聽權限失敗: " + e.getMessage();
        }
    }
    
    /**
     * 批量添加監聽權限
     * POST /api/monitor-setup/add-permissions-batch
     * Body: {"supervisorId": "2420", "targetExtensions": ["1420", "1014", "1024"]}
     */
    @PostMapping("/add-permissions-batch")
    public String addMonitorPermissionsBatch(@RequestBody Map<String, Object> request) {
        try {
            String supervisorId = (String) request.get("supervisorId");
            @SuppressWarnings("unchecked")
            List<String> targetExtensions = (List<String>) request.get("targetExtensions");
            
            if (supervisorId == null || targetExtensions == null || targetExtensions.isEmpty()) {
                return "❌ 缺少必要參數 supervisorId 或 targetExtensions";
            }
            
            int successCount = 0;
            StringBuilder result = new StringBuilder();
            result.append(String.format("🔧 開始為監督者 %s 批量添加監聽權限:\n\n", supervisorId));
            
            for (String targetExtension : targetExtensions) {
                try {
                    MonitorPermission permission = new MonitorPermission(supervisorId, targetExtension);
                    monitorPermissionRepository.save(permission);
                    result.append(String.format("✅ 分機 %s - 權限添加成功\n", targetExtension));
                    successCount++;
                } catch (Exception e) {
                    result.append(String.format("❌ 分機 %s - 添加失敗: %s\n", targetExtension, e.getMessage()));
                }
            }
            
            result.append(String.format("\n📊 添加完成: %d/%d 成功", successCount, targetExtensions.size()));
            
            return result.toString();
            
        } catch (Exception e) {
            return "❌ 批量添加監聽權限失敗: " + e.getMessage();
        }
    }
    
    /**
     * 查看監督者的監聽權限
     * GET /api/monitor-setup/permissions?supervisorId=2420
     */
    @GetMapping("/permissions")
    public List<String> getMonitorPermissions(@RequestParam String supervisorId) {
        return monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
    }
    
    /**
     * 刪除監聽權限
     * DELETE /api/monitor-setup/remove-permission
     * Body: {"supervisorId": "2420", "targetExtension": "1420"}
     */
    @DeleteMapping("/remove-permission")
    public String removeMonitorPermission(@RequestBody Map<String, String> request) {
        try {
            String supervisorId = request.get("supervisorId");
            String targetExtension = request.get("targetExtension");
            
            if (supervisorId == null || targetExtension == null) {
                return "❌ 缺少必要參數 supervisorId 或 targetExtension";
            }
            
            MonitorPermission.MonitorPermissionId id = new MonitorPermission.MonitorPermissionId(supervisorId, targetExtension);
            monitorPermissionRepository.deleteById(id);
            
            return String.format("✅ 成功刪除監聽權限: 監督者 %s 對分機 %s 的監聽權限", supervisorId, targetExtension);
            
        } catch (Exception e) {
            return "❌ 刪除監聽權限失敗: " + e.getMessage();
        }
    }
    
    /**
     * 檢查並創建監聽權限資料表
     * POST /api/monitor-setup/init-database
     */
    @PostMapping("/init-database")
    public String initMonitorDatabase() {
        StringBuilder result = new StringBuilder();
        result.append("=== 初始化監聽權限資料庫 ===\n\n");
        
        try (Connection conn = dataSource.getConnection()) {
            // 檢查資料表是否存在
            boolean tableExists = checkTableExists(conn, "MonitorPermissions");
            result.append("資料表狀態: ").append(tableExists ? "✅ 已存在" : "❌ 不存在").append("\n");
            
            if (!tableExists) {
                // 創建資料表
                String createTableSQL = """
                    CREATE TABLE MonitorPermissions (
                        supervisor_id NVARCHAR(50) NOT NULL,
                        target_extension NVARCHAR(50) NOT NULL,
                        PRIMARY KEY (supervisor_id, target_extension)
                    )
                    """;
                
                try (PreparedStatement ps = conn.prepareStatement(createTableSQL)) {
                    ps.executeUpdate();
                    result.append("創建資料表: ✅ MonitorPermissions 表創建成功\n");
                }
            }
            
            // 添加測試權限
            String[] extensions = {"1420", "1014", "1024"};
            int addedCount = 0;
            
            result.append("\n添加監聽權限:\n");
            for (String ext : extensions) {
                try {
                    // 檢查權限是否已存在
                    String checkSQL = "SELECT COUNT(*) FROM MonitorPermissions WHERE supervisor_id = ? AND target_extension = ?";
                    try (PreparedStatement checkPs = conn.prepareStatement(checkSQL)) {
                        checkPs.setString(1, "2420");
                        checkPs.setString(2, ext);
                        ResultSet rs = checkPs.executeQuery();
                        
                        if (rs.next() && rs.getInt(1) == 0) {
                            // 權限不存在，添加新權限
                            String insertSQL = "INSERT INTO MonitorPermissions (supervisor_id, target_extension) VALUES (?, ?)";
                            try (PreparedStatement insertPs = conn.prepareStatement(insertSQL)) {
                                insertPs.setString(1, "2420");
                                insertPs.setString(2, ext);
                                insertPs.executeUpdate();
                                result.append("✅ 2420 -> ").append(ext).append(" 權限添加成功\n");
                                addedCount++;
                            }
                        } else {
                            result.append("ℹ️ 2420 -> ").append(ext).append(" 權限已存在\n");
                        }
                    }
                } catch (Exception e) {
                    result.append("❌ 2420 -> ").append(ext).append(" 添加失敗: ").append(e.getMessage()).append("\n");
                }
            }
            
            // 驗證結果
            result.append("\n=== 驗證結果 ===\n");
            String querySQL = "SELECT supervisor_id, target_extension FROM MonitorPermissions ORDER BY supervisor_id, target_extension";
            try (PreparedStatement queryPs = conn.prepareStatement(querySQL)) {
                ResultSet rs = queryPs.executeQuery();
                int count = 0;
                while (rs.next()) {
                    result.append("📋 監督者: ").append(rs.getString("supervisor_id"))
                          .append(" -> 分機: ").append(rs.getString("target_extension")).append("\n");
                    count++;
                }
                result.append("\n📊 總共 ").append(count).append(" 個監聽權限配置");
            }
            
            result.append("\n\n🎉 監聽權限資料庫初始化完成！");
            return result.toString();
            
        } catch (Exception e) {
            result.append("❌ 初始化失敗: ").append(e.getMessage());
            return result.toString();
        }
    }
    
    // 私有方法：檢查資料表是否存在
    private boolean checkTableExists(Connection conn, String tableName) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = ?")) {
            ps.setString(1, tableName);
            ResultSet rs = ps.executeQuery();
            return rs.next() && rs.getInt(1) > 0;
        }
    }
}