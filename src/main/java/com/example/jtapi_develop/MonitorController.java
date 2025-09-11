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
}