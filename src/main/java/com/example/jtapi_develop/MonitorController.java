package com.example.jtapi_develop;

import com.example.jtapi_develop.repository.MonitorPermissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;

@RestController
@RequestMapping("/api/monitor")
public class MonitorController {
    
    @Autowired
    private MonitorService monitorService;
    
    @Autowired
    private MonitorPermissionRepository monitorPermissionRepository;
    
    @Autowired
    private UnifiedPhoneService unifiedPhoneService;
    
    @Autowired
    private SseService sseService;
    
    /**
     * 獲取用戶可監聽的分機列表
     * POST /api/monitor/permissions?supervisorId=2420
     */
    @PostMapping("/permissions")
    public List<String> getMonitorPermissions(@RequestParam String supervisorId) {
        return monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
    }
    
    /**
     * 查詢可監聽的通話
     * POST /api/monitor/available-calls?supervisorExtension=1001
     */
    @PostMapping("/available-calls")
    public String getAvailableCalls(@RequestParam String supervisorExtension) {
        return monitorService.getAvailableCalls(supervisorExtension);
    }
    
    /**
     * 開始監聽通話 (Silent Monitor)
     * POST /api/monitor/start?supervisorExtension=1001&targetExtension=1420
     */
    @PostMapping("/start")
    public String startMonitoring(@RequestParam String supervisorExtension,
                                 @RequestParam String targetExtension) {
        return monitorService.startMonitoring(supervisorExtension, targetExtension);
    }
    
    /**
     * 停止監聽通話
     * POST /api/monitor/stop?supervisorExtension=1001
     */
    @PostMapping("/stop")
    public String stopMonitoring(@RequestParam String supervisorExtension) {
        return monitorService.stopMonitoring(supervisorExtension);
    }
    
    /**
     * 闖入通話 (Barge-in)
     * POST /api/monitor/barge-in?supervisorExtension=1001&targetExtension=1420
     */
    @PostMapping("/barge-in")
    public String bargeInCall(@RequestParam String supervisorExtension,
                             @RequestParam String targetExtension) {
        return monitorService.bargeInCall(supervisorExtension, targetExtension);
    }
    
    /**
     * 教練模式 (只對 Agent 說話，客戶聽不到)
     * POST /api/monitor/coach?supervisorExtension=1001&targetExtension=1420
     */
    @PostMapping("/coach")
    public String coachAgent(@RequestParam String supervisorExtension,
                            @RequestParam String targetExtension) {
        return monitorService.coachAgent(supervisorExtension, targetExtension);
    }
    
    /**
     * 查看監聽狀態
     * POST /api/monitor/status?supervisorExtension=1001
     */
    @PostMapping("/status")
    public String getMonitorStatus(@RequestParam String supervisorExtension) {
        return monitorService.getMonitorStatus(supervisorExtension);
    }
    
    /**
     * 查看所有監聽中的會話
     * POST /api/monitor/all-sessions
     */
    @PostMapping("/all-sessions")
    public String getAllMonitorSessions() {
        return monitorService.getAllMonitorSessions();
    }
    
    /**
     * 獲取監聽專用的分機狀態 - 專為監聽面板設計
     * POST /api/monitor/extensions-status?supervisorId=2420
     */
    @PostMapping("/extensions-status")
    public Map<String, Object> getMonitorExtensionsStatus(@RequestParam String supervisorId) {
        Map<String, Object> result = new HashMap<>();
        List<Map<String, Object>> extensionsInCall = new ArrayList<>();
        
        try {
            // 1. 獲取監聽權限
            List<String> targetExtensions = monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
            
            if (targetExtensions.isEmpty()) {
                result.put("success", true);
                result.put("message", "無可監聽的分機");
                result.put("extensionsInCall", extensionsInCall);
                return result;
            }
            
            // 2. 檢查每個分機的狀態
            for (String ext : targetExtensions) {
                try {
                    // 使用 UnifiedPhoneService 獲取狀態
                    String statusResult = getExtensionStatusForMonitoring(ext);
                    
                    // 解析狀態 - 只關注真正的通話狀態
                    Map<String, Object> extInfo = parseExtensionStatusForMonitoring(ext, statusResult);
                    if (extInfo != null) {
                        extensionsInCall.add(extInfo);
                    }
                    
                } catch (Exception e) {
                    // 個別分機錯誤不影響整體結果
                    System.err.println("檢查分機 " + ext + " 狀態失敗: " + e.getMessage());
                }
            }
            
            result.put("success", true);
            result.put("message", extensionsInCall.isEmpty() ? "目前沒有進行中的通話可監聽" : "找到 " + extensionsInCall.size() + " 個進行中的通話");
            result.put("extensionsInCall", extensionsInCall);
            result.put("totalExtensions", targetExtensions.size());
            result.put("timestamp", System.currentTimeMillis());
            
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "獲取監聽狀態失敗: " + e.getMessage());
            result.put("extensionsInCall", extensionsInCall);
        }
        
        return result;
    }
    
    /**
     * 掛斷監聽/闖入通話
     * POST /api/monitor/hangup?supervisorExtension=1001
     */
    @PostMapping("/hangup")
    public String hangupMonitorCall(@RequestParam String supervisorExtension) {
        return monitorService.hangupMonitorCall(supervisorExtension);
    }
    
    /**
     * 監聽專用：獲取分機狀態
     */
    private String getExtensionStatusForMonitoring(String extension) {
        try {
            String fullDisplay = unifiedPhoneService.getPhoneDisplay(extension);
            // 簡化顯示，只顯示重要信息
            String[] lines = fullDisplay.split("\n");
            StringBuilder result = new StringBuilder();
            for (String line : lines) {
                if (line.contains(">>>") || line.contains("===") || line.contains("空閒")) {
                    result.append(line).append("\n");
                }
            }
            return result.toString();
        } catch (Exception e) {
            return "=== 話機 " + extension + " ===\n獲取狀態失敗: " + e.getMessage();
        }
    }
    
    /**
     * 監聽專用：解析分機狀態，只返回需要監聽的通話
     */
    private Map<String, Object> parseExtensionStatusForMonitoring(String extension, String statusResult) {
        Map<String, Object> extInfo = new HashMap<>();
        
        // 首先檢查是否有明確的幽靈電話標記（只清理有標記的）
        if (statusResult.contains("⚠️GHOST_CALL_DETECTED!") || statusResult.contains("GHOST_CALL_DETECTED") ||
            statusResult.contains("⚠️幽靈通話") || statusResult.contains("幽靈通話")) {
            
            System.out.println("🔥 監聽API檢測到分機 " + extension + " 有幽靈電話標記，立即清理");
            
            try {
                // 立即清理幽靈電話
                String cleanupResult = unifiedPhoneService.cleanupAndRefresh(extension);
                System.out.println("✅ 分機 " + extension + " 幽靈電話清理結果: " + cleanupResult);
                
                // 清理後返回null，不顯示在監聽列表中
                return null;
                
            } catch (Exception e) {
                System.err.println("❌ 清理分機 " + extension + " 幽靈電話失敗: " + e.getMessage());
                // 清理失敗也返回null，避免顯示幽靈電話
                return null;
            }
        }
        
        // 監聽邏輯：只關注真正的通話狀態，排除響鈴
        boolean isMonitorable = false;
        String statusText = "未知";
        String statusClass = "unknown";
        
        if (statusResult.contains("HELD") || statusResult.contains("保留中") || statusResult.contains("暫停")) {
            statusClass = "hold";
            statusText = "通話保留";
            isMonitorable = true;
        } else if (statusResult.contains("通話中") || statusResult.contains("ACTIVE") || 
                  statusResult.contains("建立") || statusResult.contains("連接") ||
                  statusResult.contains("TALKING") || statusResult.contains("IN_USE")) {
            statusClass = "active";
            statusText = "通話中";
            isMonitorable = true;
        } else if (statusResult.contains("撥號中") || statusResult.contains("DIALING") ||
                  statusResult.contains("播號") || statusResult.contains("撥打")) {
            statusClass = "dialing";
            statusText = "撥號中";
            isMonitorable = true;
        } else if (statusResult.contains("響鈴中") || statusResult.contains("RINGING") || 
                  statusResult.contains("振鈴") || statusResult.contains("來電")) {
            statusClass = "ringing";
            statusText = "來電響鈴";
            isMonitorable = false; // 響鈴不需要監聽
        } else if (statusResult.contains("所有線路空閒") || statusResult.contains("空閒")) {
            statusClass = "idle";
            statusText = "空閒";
            isMonitorable = false;
        }
        
        // 只返回需要監聽的分機
        if (isMonitorable) {
            extInfo.put("extension", extension);
            extInfo.put("status", statusText);
            extInfo.put("statusClass", statusClass);
            extInfo.put("rawStatus", statusResult);
            extInfo.put("timestamp", System.currentTimeMillis());
            return extInfo;
        }
        
        return null; // 不需要監聽的狀態返回 null
    }
    
    /**
     * 自動清理監聽對象的幽靈電話
     * POST /api/monitor/cleanup-ghost-calls?supervisorId=2420
     */
    @PostMapping("/cleanup-ghost-calls")
    public Map<String, Object> cleanupGhostCalls(@RequestParam String supervisorId) {
        Map<String, Object> result = new HashMap<>();
        List<Map<String, Object>> cleanupResults = new ArrayList<>();
        int totalCleaned = 0;
        int totalChecked = 0;
        
        try {
            // 1. 獲取監聽權限
            List<String> targetExtensions = monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
            
            if (targetExtensions.isEmpty()) {
                result.put("success", true);
                result.put("message", "無可監聽的分機");
                result.put("totalChecked", 0);
                result.put("totalCleaned", 0);
                result.put("cleanupResults", cleanupResults);
                return result;
            }
            
            // 2. 檢查每個分機並清理幽靈電話
            for (String ext : targetExtensions) {
                totalChecked++;
                try {
                    // 使用 UnifiedPhoneService 的清理功能
                    String cleanupResult = unifiedPhoneService.cleanupAndRefresh(ext);
                    
                    Map<String, Object> extResult = new HashMap<>();
                    extResult.put("extension", ext);
                    extResult.put("cleaned", true);
                    extResult.put("details", cleanupResult);
                    extResult.put("timestamp", System.currentTimeMillis());
                    
                    cleanupResults.add(extResult);
                    totalCleaned++;
                    
                    // 延遲一點避免過於頻繁的操作
                    Thread.sleep(100);
                    
                } catch (Exception e) {
                    Map<String, Object> extResult = new HashMap<>();
                    extResult.put("extension", ext);
                    extResult.put("cleaned", false);
                    extResult.put("error", e.getMessage());
                    extResult.put("timestamp", System.currentTimeMillis());
                    
                    cleanupResults.add(extResult);
                    System.err.println("清理分機 " + ext + " 幽靈電話失敗: " + e.getMessage());
                }
            }
            
            result.put("success", true);
            result.put("message", String.format("幽靈電話清理完成：檢查了 %d 個分機，成功清理 %d 個", totalChecked, totalCleaned));
            result.put("totalChecked", totalChecked);
            result.put("totalCleaned", totalCleaned);
            result.put("cleanupResults", cleanupResults);
            result.put("timestamp", System.currentTimeMillis());
            
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "清理幽靈電話失敗: " + e.getMessage());
            result.put("totalChecked", totalChecked);
            result.put("totalCleaned", totalCleaned);
            result.put("cleanupResults", cleanupResults);
        }
        
        return result;
    }
    
    /**
     * 檢測並立即清理監聽對象的幽靈電話（只在監聽面板開啟時執行）
     * POST /api/monitor/detect-and-cleanup-ghost-calls?supervisorId=2420
     */
    @PostMapping("/detect-and-cleanup-ghost-calls")
    public Map<String, Object> detectAndCleanupGhostCalls(@RequestParam String supervisorId) {
        Map<String, Object> result = new HashMap<>();
        List<Map<String, Object>> cleanupResults = new ArrayList<>();
        int totalGhostCalls = 0;
        int totalCleaned = 0;
        int totalChecked = 0;
        
        try {
            // 檢查監聽面板是否開啟
            if (!sseService.hasActiveMonitorPanel(supervisorId)) {
                result.put("success", true);
                result.put("message", "監聽面板未開啟，不執行幽靈電話清理");
                result.put("totalChecked", 0);
                result.put("totalGhostCalls", 0);
                result.put("totalCleaned", 0);
                result.put("cleanupResults", cleanupResults);
                result.put("panelStatus", "closed");
                return result;
            }
            // 1. 獲取監聽權限
            List<String> targetExtensions = monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
            
            if (targetExtensions.isEmpty()) {
                result.put("success", true);
                result.put("message", "無可監聽的分機");
                result.put("totalChecked", 0);
                result.put("totalGhostCalls", 0);
                result.put("totalCleaned", 0);
                result.put("cleanupResults", cleanupResults);
                return result;
            }
            
            // 2. 檢查每個分機，有幽靈電話就立即清理
            for (String ext : targetExtensions) {
                totalChecked++;
                try {
                    // 獲取分機詳細狀態
                    String statusResult = unifiedPhoneService.getPhoneDisplay(ext);
                    
                    // 分析是否有幽靈電話
                    Map<String, Object> ghostAnalysis = analyzeForGhostCalls(ext, statusResult);
                    
                    if ((Boolean) ghostAnalysis.get("hasGhostCalls")) {
                        totalGhostCalls++;
                        
                        // 發現幽靈電話，立即清理！
                        String cleanupResult = unifiedPhoneService.cleanupAndRefresh(ext);
                        
                        @SuppressWarnings("unchecked")
                        List<String> ghostDetails = (List<String>) ghostAnalysis.get("ghostCallDetails");
                        
                        Map<String, Object> cleanupInfo = new HashMap<>();
                        cleanupInfo.put("extension", ext);
                        cleanupInfo.put("hadGhostCalls", true);
                        cleanupInfo.put("ghostDetails", ghostDetails);
                        cleanupInfo.put("cleanupResult", cleanupResult);
                        cleanupInfo.put("cleaned", true);
                        cleanupInfo.put("timestamp", System.currentTimeMillis());
                        
                        cleanupResults.add(cleanupInfo);
                        totalCleaned++;
                        
                        System.out.println("🔥 發現並清理幽靈電話 - 分機 " + ext + ": " + String.join(", ", ghostDetails));
                        
                    } else {
                        // 沒有幽靈電話，記錄正常狀態
                        Map<String, Object> normalInfo = new HashMap<>();
                        normalInfo.put("extension", ext);
                        normalInfo.put("hadGhostCalls", false);
                        normalInfo.put("status", "正常");
                        normalInfo.put("timestamp", System.currentTimeMillis());
                        
                        cleanupResults.add(normalInfo);
                    }
                    
                    Thread.sleep(100);
                    
                } catch (Exception e) {
                    Map<String, Object> errorResult = new HashMap<>();
                    errorResult.put("extension", ext);
                    errorResult.put("hadGhostCalls", false);
                    errorResult.put("error", "檢測/清理失敗: " + e.getMessage());
                    errorResult.put("timestamp", System.currentTimeMillis());
                    
                    cleanupResults.add(errorResult);
                    System.err.println("檢測/清理分機 " + ext + " 失敗: " + e.getMessage());
                }
            }
            
            String message;
            if (totalGhostCalls == 0) {
                message = String.format("檢查了 %d 個分機，全部正常，無幽靈電話", totalChecked);
            } else {
                message = String.format("檢查了 %d 個分機，發現並清理了 %d 個幽靈電話", totalChecked, totalCleaned);
            }
            
            result.put("success", true);
            result.put("message", message);
            result.put("totalChecked", totalChecked);
            result.put("totalGhostCalls", totalGhostCalls);
            result.put("totalCleaned", totalCleaned);
            result.put("cleanupResults", cleanupResults);
            result.put("panelStatus", "open");
            result.put("timestamp", System.currentTimeMillis());
            
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "檢測清理幽靈電話失敗: " + e.getMessage());
            result.put("totalChecked", totalChecked);
            result.put("totalGhostCalls", totalGhostCalls);
            result.put("totalCleaned", totalCleaned);
            result.put("cleanupResults", cleanupResults);
            result.put("panelStatus", "open");
        }
        
        return result;
    }
    
    /**
     * 檢測並清理所有監聽對象的幽靈電話（有幽靈電話就清理，只在監聽面板開啟時執行）
     * POST /api/monitor/cleanup-all-ghost-calls
     */
    @PostMapping("/cleanup-all-ghost-calls")
    public Map<String, Object> cleanupAllGhostCalls() {
        Map<String, Object> result = new HashMap<>();
        List<Map<String, Object>> cleanupResults = new ArrayList<>();
        int totalGhostCalls = 0;
        int totalCleaned = 0;
        int totalChecked = 0;
        
        try {
            // 檢查監聽面板是否開啟
            if (!sseService.hasActiveMonitorPanel()) {
                result.put("success", true);
                result.put("message", "監聽面板未開啟，不執行幽靈電話清理");
                result.put("totalChecked", 0);
                result.put("totalGhostCalls", 0);
                result.put("totalCleaned", 0);
                result.put("cleanupResults", cleanupResults);
                result.put("panelStatus", "closed");
                return result;
            }
            
            // 獲取所有可被監聽的分機
            List<String> allTargetExtensions = monitorPermissionRepository.findAllTargetExtensions();
            
            if (allTargetExtensions.isEmpty()) {
                result.put("success", true);
                result.put("message", "沒有可監聽的分機");
                result.put("totalChecked", 0);
                result.put("totalGhostCalls", 0);
                result.put("totalCleaned", 0);
                result.put("cleanupResults", cleanupResults);
                return result;
            }
            
            // 檢查每個分機，有幽靈電話就清理
            for (String ext : allTargetExtensions) {
                totalChecked++;
                try {
                    // 獲取分機狀態
                    String statusResult = unifiedPhoneService.getPhoneDisplay(ext);
                    
                    // 檢測是否有幽靈電話
                    Map<String, Object> ghostAnalysis = analyzeForGhostCalls(ext, statusResult);
                    
                    if ((Boolean) ghostAnalysis.get("hasGhostCalls")) {
                        totalGhostCalls++;
                        
                        // 有幽靈電話，立即清理！
                        String cleanupResult = unifiedPhoneService.cleanupAndRefresh(ext);
                        
                        @SuppressWarnings("unchecked")
                        List<String> ghostDetails = (List<String>) ghostAnalysis.get("ghostCallDetails");
                        
                        Map<String, Object> extResult = new HashMap<>();
                        extResult.put("extension", ext);
                        extResult.put("hadGhostCalls", true);
                        extResult.put("ghostDetails", ghostDetails);
                        extResult.put("cleaned", true);
                        extResult.put("cleanupResult", cleanupResult);
                        extResult.put("timestamp", System.currentTimeMillis());
                        
                        cleanupResults.add(extResult);
                        totalCleaned++;
                        
                        System.out.println("🔥 全域清理 - 分機 " + ext + " 幽靈電話: " + String.join(", ", ghostDetails));
                        
                    } else {
                        // 沒有幽靈電話，記錄正常狀態
                        Map<String, Object> extResult = new HashMap<>();
                        extResult.put("extension", ext);
                        extResult.put("hadGhostCalls", false);
                        extResult.put("status", "正常");
                        extResult.put("timestamp", System.currentTimeMillis());
                        
                        cleanupResults.add(extResult);
                    }
                    
                    Thread.sleep(100);
                    
                } catch (Exception e) {
                    Map<String, Object> extResult = new HashMap<>();
                    extResult.put("extension", ext);
                    extResult.put("hadGhostCalls", false);
                    extResult.put("cleaned", false);
                    extResult.put("error", e.getMessage());
                    extResult.put("timestamp", System.currentTimeMillis());
                    
                    cleanupResults.add(extResult);
                    System.err.println("檢測/清理分機 " + ext + " 幽靈電話失敗: " + e.getMessage());
                }
            }
            
            String message;
            if (totalGhostCalls == 0) {
                message = String.format("檢查了 %d 個分機，全部正常，無幽靈電話", totalChecked);
            } else {
                message = String.format("檢查了 %d 個分機，發現並清理了 %d 個幽靈電話", totalChecked, totalCleaned);
            }
            
            result.put("success", true);
            result.put("message", message);
            result.put("totalChecked", totalChecked);
            result.put("totalGhostCalls", totalGhostCalls);
            result.put("totalCleaned", totalCleaned);
            result.put("cleanupResults", cleanupResults);
            result.put("panelStatus", "open");
            result.put("timestamp", System.currentTimeMillis());
            
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "全域清理幽靈電話失敗: " + e.getMessage());
            result.put("totalChecked", totalChecked);
            result.put("totalGhostCalls", totalGhostCalls);
            result.put("totalCleaned", totalCleaned);
            result.put("cleanupResults", cleanupResults);
            result.put("panelStatus", "open");
        }
        
        return result;
    }
    
    /**
     * 獲取監聽面板狀態
     * GET /api/monitor/panel-status
     */
    @GetMapping("/panel-status")
    public Map<String, Object> getMonitorPanelStatus() {
        return sseService.getMonitorPanelStatus();
    }
    
    /**
     * 分析分機狀態，檢測是否有幽靈電話
     */
    private Map<String, Object> analyzeForGhostCalls(String extension, String statusResult) {
        Map<String, Object> analysis = new HashMap<>();
        analysis.put("extension", extension);
        analysis.put("hasGhostCalls", false);
        analysis.put("ghostCallDetails", new ArrayList<String>());
        analysis.put("timestamp", System.currentTimeMillis());
        
        List<String> ghostCallDetails = new ArrayList<>();
        boolean hasGhostCalls = false;
        
        // 檢測邏輯：
        // 1. 線路狀態不一致
        // 2. 長時間保持在不穩定狀態
        // 3. 連接但無實際通話
        // 4. 重複的線路ID
        
        String[] lines = statusResult.split("\n");
        Map<String, Integer> lineIdCount = new HashMap<>();
        
        for (String line : lines) {
            // 檢查重複線路ID
            if (line.contains("線路 ") && line.contains("_L")) {
                String lineId = line.substring(line.indexOf("線路 ") + 3);
                if (lineId.contains(" ")) {
                    lineId = lineId.substring(0, lineId.indexOf(" "));
                }
                lineIdCount.put(lineId, lineIdCount.getOrDefault(lineId, 0) + 1);
            }
            
            // 檢查可疑狀態
            if (line.contains("UNKNOWN") || line.contains("INVALID") || 
                line.contains("未知") || line.contains("異常")) {
                ghostCallDetails.add("發現異常狀態: " + line.trim());
                hasGhostCalls = true;
            }
            
            // 檢查幽靈電話檢測標識符
            if (line.contains("⚠️GHOST_CALL_DETECTED!") || line.contains("GHOST_CALL_DETECTED") ||
                line.contains("⚠️幽靈通話") || line.contains("幽靈通話")) {
                ghostCallDetails.add("發現幽靈電話標識: " + line.trim());
                hasGhostCalls = true;
            }
            
            // 檢查長時間處於不穩定狀態
            if (line.contains("DISCONNECTED") && line.contains("但仍顯示")) {
                ghostCallDetails.add("發現幽靈連接: " + line.trim());
                hasGhostCalls = true;
            }
        }
        
        // 檢查重複線路ID
        for (Map.Entry<String, Integer> entry : lineIdCount.entrySet()) {
            if (entry.getValue() > 1) {
                ghostCallDetails.add("發現重複線路ID: " + entry.getKey() + " (出現 " + entry.getValue() + " 次)");
                hasGhostCalls = true;
            }
        }
        
        // 檢查整體狀態是否合理
        if (statusResult.contains("線路數量") && statusResult.contains("但實際")) {
            ghostCallDetails.add("線路數量不一致");
            hasGhostCalls = true;
        }
        
        analysis.put("hasGhostCalls", hasGhostCalls);
        analysis.put("ghostCallDetails", ghostCallDetails);
        analysis.put("rawStatus", statusResult);
        
        return analysis;
    }
}