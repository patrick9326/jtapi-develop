package com.example.jtapi_develop;

import com.example.jtapi_develop.repository.MonitorPermissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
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
     * 監聽面板專用 SSE 事件訂閱端點
     * 前端監聽面板將通過此 API 建立持久連接以接收監聽相關事件
     * GET /api/monitor/events?supervisorId=2420
     */
    @GetMapping(value = "/events", produces = "text/event-stream")
    public SseEmitter subscribeToMonitorEvents(@RequestParam String supervisorId) {
        System.out.println("[MONITOR_SSE] 收到監聽面板SSE連接請求，監聽者ID: " + supervisorId);
        
        // 使用監聽者ID作為分機標識，連接類型為 "monitor"
        return sseService.addEmitter(supervisorId, "monitor");
    }
    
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
     * 監聽專用：獲取分機狀態 - 使用與多線面板相同的 API 避免幽靈通話
     */
    private String getExtensionStatusForMonitoring(String extension) {
        try {
            // 使用與多線面板相同的 server-lines API，已整合 V3 幽靈通話過濾
            return unifiedPhoneService.getServerAvailableLines(extension);
        } catch (Exception e) {
            return "=== 話機 " + extension + " ===\n獲取狀態失敗: " + e.getMessage();
        }
    }
    
    /**
     * 監聽專用：解析分機狀態，整合 V3 幽靈通話過濾 + 對方號碼顯示
     */
    private Map<String, Object> parseExtensionStatusForMonitoring(String extension, String statusResult) {
        try {
            // 使用與多線面板相同的解析邏輯，整合 V3 幽靈通話過濾
            String[] lines = statusResult.split("\n");
            
            for (String line : lines) {
                // 解析連線格式：連線 1 [LineID: 1420_L1]: 🟢 通話中 ↔ 1001 [CONNECTED]
                java.util.regex.Pattern connectionPattern = java.util.regex.Pattern.compile("連線\\s+(\\d+)(?:\\s*\\[LineID:\\s*([^\\]]+)\\])?\\s*:\\s*(.*)");
                java.util.regex.Matcher connectionMatcher = connectionPattern.matcher(line);
                
                if (connectionMatcher.find()) {
                    String connectionInfo = connectionMatcher.group(3);
                    String lineId = connectionMatcher.group(2);
                    
                    // 檢查是否為有效通話（排除幽靈通話）
                    boolean isValidCall = false;
                    String statusText = "未知";
                    String statusClass = "unknown";
                    String remoteParty = "未知";
                    
                    if (connectionInfo.contains("🟢") && connectionInfo.contains("通話中")) {
                        statusClass = "active";
                        statusText = "通話中";
                        isValidCall = true;
                        
                        // 檢查是否有監聽會話的原始對方號碼
                        String originalRemoteParty = monitorService.getOriginalRemoteParty(extension);
                        if (originalRemoteParty != null && !originalRemoteParty.isEmpty()) {
                            remoteParty = originalRemoteParty;
                            statusText = "通話中 ↔ " + remoteParty + " (監聽中)";
                        } else {
                            // 解析對方號碼：🟢 通話中 ↔ 1001 [CONNECTED]
                            java.util.regex.Pattern partyPattern = java.util.regex.Pattern.compile("↔\\s*([^\\s\\[]+)");
                            java.util.regex.Matcher partyMatcher = partyPattern.matcher(connectionInfo);
                            if (partyMatcher.find()) {
                                remoteParty = partyMatcher.group(1);
                                statusText = "通話中 ↔ " + remoteParty;
                            }
                        }
                        
                    } else if (connectionInfo.contains("🟠") && connectionInfo.contains("[HELD]")) {
                        statusClass = "hold";
                        statusText = "通話保留";
                        isValidCall = true;
                        
                        // 檢查是否有監聽會話的原始對方號碼
                        String originalRemoteParty = monitorService.getOriginalRemoteParty(extension);
                        if (originalRemoteParty != null && !originalRemoteParty.isEmpty()) {
                            remoteParty = originalRemoteParty;
                            statusText = "通話保留 ↔ " + remoteParty + " (監聽中)";
                        } else {
                            // 解析保留狀態的對方號碼
                            java.util.regex.Pattern partyPattern = java.util.regex.Pattern.compile("↔\\s*([^\\s\\[]+)");
                            java.util.regex.Matcher partyMatcher = partyPattern.matcher(connectionInfo);
                            if (partyMatcher.find()) {
                                remoteParty = partyMatcher.group(1);
                                statusText = "通話保留 ↔ " + remoteParty;
                            }
                        }
                        
                    } else if (connectionInfo.contains("🔔") && connectionInfo.contains("響鈴中")) {
                        // 響鈴狀態不需要監聽，但可以顯示
                        statusClass = "ringing";
                        statusText = "來電響鈴";
                        isValidCall = false; // 響鈴不提供監聽
                    }
                    
                    // 只返回有效的通話狀態
                    if (isValidCall) {
                        Map<String, Object> extInfo = new HashMap<>();
                        extInfo.put("extension", extension);
                        extInfo.put("status", statusText);
                        extInfo.put("statusClass", statusClass);
                        extInfo.put("remoteParty", remoteParty); // *** 新增對方號碼 ***
                        extInfo.put("lineId", lineId);
                        extInfo.put("rawStatus", statusResult);
                        extInfo.put("timestamp", System.currentTimeMillis());
                        return extInfo;
                    }
                }
            }
            
            return null; // 沒有找到有效的通話狀態
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 解析分機 " + extension + " 狀態時出錯: " + e.getMessage());
            return null;
        }
    }
}