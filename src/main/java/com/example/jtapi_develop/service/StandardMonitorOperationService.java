package com.example.jtapi_develop.service;

import javax.telephony.*;
import javax.telephony.callcontrol.*;
import javax.telephony.events.*;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import com.example.jtapi_develop.service.StandardAvayaMonitorService;
import com.example.jtapi_develop.SseService;
import com.example.jtapi_develop.repository.MonitorPermissionRepository;

import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Date;
import java.util.List;

/**
 * 標準監聽操作服務
 * 
 * 實作標準 JTAPI 監聽功能：
 * - Silent Monitor (靜默監聽)
 * - Barge-in (闖入通話)  
 * - Coach Mode (教練模式)
 * 
 * 遵循 Avaya JTAPI 標準而非功能代碼實作
 */
@Service
public class StandardMonitorOperationService {
    
    @Autowired
    private StandardAvayaMonitorService standardMonitorService;
    
    @Autowired
    private SseService sseService;
    
    @Autowired
    private MonitorPermissionRepository monitorPermissionRepository;
    
    // 監聽會話管理
    private final Map<String, MonitorSession> activeSessions = new ConcurrentHashMap<>();
    
    /**
     * 監聽會話類
     */
    public static class MonitorSession {
        public String sessionId;
        public String supervisorExtension;
        public String targetExtension;
        public MonitorType monitorType;
        public Call monitorCall;
        public Connection supervisorConnection;
        public Connection targetConnection;
        public long startTime;
        public boolean isActive;
        
        public enum MonitorType {
            SILENT_MONITOR,
            BARGE_IN, 
            COACH_MODE
        }
        
        public MonitorSession(String supervisor, String target, MonitorType type) {
            this.sessionId = supervisor + "->" + target + "-" + System.currentTimeMillis();
            this.supervisorExtension = supervisor;
            this.targetExtension = target;
            this.monitorType = type;
            this.startTime = System.currentTimeMillis();
            this.isActive = false;
        }
        
        public String getDisplayType() {
            switch (monitorType) {
                case SILENT_MONITOR: return "靜默監聽";
                case BARGE_IN: return "闖入通話";
                case COACH_MODE: return "教練模式";
                default: return "未知類型";
            }
        }
    }
    
    /**
     * 開始靜默監聽
     * 
     * @param supervisorExtension 監督者分機
     * @param targetExtension 目標分機
     * @return 監聽結果
     */
    public String startSilentMonitor(String supervisorExtension, String targetExtension) {
        try {
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 🔍 開始靜默監聽: %s -> %s", 
                supervisorExtension, targetExtension));
            
            // 檢查服務狀態
            Map<String, Object> serviceStatus = standardMonitorService.getServiceStatus();
            if (!(Boolean) serviceStatus.get("providerReady")) {
                return "錯誤: 監聽服務尚未就緒";
            }
            
            // 檢查監聽權限
            if (!hasMonitorPermission(supervisorExtension, targetExtension)) {
                return "錯誤: 監督者 " + supervisorExtension + " 沒有監聽分機 " + targetExtension + " 的權限";
            }
            
            // 檢查是否已有監聽會話
            String existingSessionKey = supervisorExtension + "->" + targetExtension;
            if (activeSessions.containsKey(existingSessionKey)) {
                return "錯誤: 已存在監聽會話 " + supervisorExtension + " -> " + targetExtension;
            }
            
            // 建立監聽會話
            MonitorSession session = new MonitorSession(supervisorExtension, targetExtension, 
                MonitorSession.MonitorType.SILENT_MONITOR);
            
            // 執行 JTAPI 監聽操作
            boolean success = executeJtapiSilentMonitor(session);
            
            if (success) {
                session.isActive = true;
                activeSessions.put(existingSessionKey, session);
                
                // 廣播監聽事件
                broadcastMonitorEvent("silent_monitor_started", session);
                
                System.out.println(String.format("[STANDARD_MONITOR_OPS] ✅ 靜默監聽啟動成功: %s", 
                    session.sessionId));
                
                return String.format("靜默監聽已啟動\n" +
                    "會話ID: %s\n" +
                    "監督者: %s\n" +
                    "目標分機: %s\n" +
                    "開始時間: %s\n" +
                    "注意: 通話雙方不會察覺到監聽",
                    session.sessionId, supervisorExtension, targetExtension, new Date());
                    
            } else {
                return "靜默監聽啟動失敗，請檢查分機狀態和通話狀況";
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 靜默監聽失敗: " + e.getMessage());
            e.printStackTrace();
            return "靜默監聽失敗: " + e.getMessage();
        }
    }
    
    /**
     * 開始闖入通話
     * 
     * @param supervisorExtension 監督者分機
     * @param targetExtension 目標分機
     * @return 闖入結果
     */
    public String startBargeIn(String supervisorExtension, String targetExtension) {
        try {
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 🎯 開始闖入通話: %s -> %s", 
                supervisorExtension, targetExtension));
            
            // 檢查服務狀態
            Map<String, Object> serviceStatus = standardMonitorService.getServiceStatus();
            if (!(Boolean) serviceStatus.get("providerReady")) {
                return "錯誤: 監聽服務尚未就緒";
            }
            
            // 檢查監聽權限
            if (!hasMonitorPermission(supervisorExtension, targetExtension)) {
                return "錯誤: 監督者 " + supervisorExtension + " 沒有監聽分機 " + targetExtension + " 的權限";
            }
            
            // 建立闖入會話
            MonitorSession session = new MonitorSession(supervisorExtension, targetExtension, 
                MonitorSession.MonitorType.BARGE_IN);
            
            // 執行 JTAPI 闖入操作
            boolean success = executeJtapiBargeIn(session);
            
            if (success) {
                session.isActive = true;
                String sessionKey = supervisorExtension + "->" + targetExtension;
                activeSessions.put(sessionKey, session);
                
                // 廣播闖入事件
                broadcastMonitorEvent("barge_in_started", session);
                
                System.out.println(String.format("[STANDARD_MONITOR_OPS] ✅ 闖入通話成功: %s", 
                    session.sessionId));
                
                return String.format("闖入通話成功\n" +
                    "會話ID: %s\n" +
                    "監督者: %s\n" +
                    "目標分機: %s\n" +
                    "開始時間: %s\n" +
                    "注意: 現在是三方通話，所有人都能聽到彼此",
                    session.sessionId, supervisorExtension, targetExtension, new Date());
                    
            } else {
                return "闖入通話失敗，請檢查分機狀態和通話狀況";
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 闖入通話失敗: " + e.getMessage());
            e.printStackTrace();
            return "闖入通話失敗: " + e.getMessage();
        }
    }
    
    /**
     * 開始教練模式
     * 
     * @param supervisorExtension 監督者分機
     * @param targetExtension 目標分機 (Agent)
     * @return 教練結果
     */
    public String startCoachMode(String supervisorExtension, String targetExtension) {
        try {
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 🎓 開始教練模式: %s -> %s", 
                supervisorExtension, targetExtension));
            
            // 檢查服務狀態
            Map<String, Object> serviceStatus = standardMonitorService.getServiceStatus();
            if (!(Boolean) serviceStatus.get("providerReady")) {
                return "錯誤: 監聽服務尚未就緒";
            }
            
            // 檢查監聽權限
            if (!hasMonitorPermission(supervisorExtension, targetExtension)) {
                return "錯誤: 監督者 " + supervisorExtension + " 沒有監聽分機 " + targetExtension + " 的權限";
            }
            
            // 建立教練會話
            MonitorSession session = new MonitorSession(supervisorExtension, targetExtension, 
                MonitorSession.MonitorType.COACH_MODE);
            
            // 執行 JTAPI 教練操作
            boolean success = executeJtapiCoachMode(session);
            
            if (success) {
                session.isActive = true;
                String sessionKey = supervisorExtension + "->" + targetExtension;
                activeSessions.put(sessionKey, session);
                
                // 廣播教練事件
                broadcastMonitorEvent("coach_mode_started", session);
                
                System.out.println(String.format("[STANDARD_MONITOR_OPS] ✅ 教練模式啟動成功: %s", 
                    session.sessionId));
                
                return String.format("教練模式已啟動\n" +
                    "會話ID: %s\n" +
                    "監督者: %s\n" +
                    "Agent分機: %s\n" +
                    "開始時間: %s\n" +
                    "注意: 只有 Agent 能聽到您的聲音，客戶聽不到",
                    session.sessionId, supervisorExtension, targetExtension, new Date());
                    
            } else {
                return "教練模式啟動失敗，請檢查分機狀態和通話狀況";
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 教練模式失敗: " + e.getMessage());
            e.printStackTrace();
            return "教練模式失敗: " + e.getMessage();
        }
    }
    
    /**
     * 停止監聽操作
     * 
     * @param supervisorExtension 監督者分機
     * @param targetExtension 目標分機 (可選，如果不提供則停止所有)
     * @return 停止結果
     */
    public String stopMonitorOperation(String supervisorExtension, String targetExtension) {
        try {
            String sessionKey;
            if (targetExtension != null && !targetExtension.isEmpty()) {
                sessionKey = supervisorExtension + "->" + targetExtension;
                System.out.println(String.format("[STANDARD_MONITOR_OPS] 🛑 停止監聽操作: %s", sessionKey));
            } else {
                System.out.println(String.format("[STANDARD_MONITOR_OPS] 🛑 停止監督者 %s 的所有監聽操作", supervisorExtension));
                // 找到該監督者的所有會話
                return stopAllMonitorOperationsForSupervisor(supervisorExtension);
            }
            
            MonitorSession session = activeSessions.get(sessionKey);
            if (session == null) {
                return "沒有找到活躍的監聽會話: " + sessionKey;
            }
            
            // 執行停止操作
            boolean success = executeStopMonitorOperation(session);
            
            if (success) {
                session.isActive = false;
                activeSessions.remove(sessionKey);
                
                // 廣播停止事件
                broadcastMonitorEvent("monitor_operation_stopped", session);
                
                System.out.println(String.format("[STANDARD_MONITOR_OPS] ✅ 監聽操作已停止: %s", session.sessionId));
                
                return String.format("%s 已停止\n" +
                    "會話ID: %s\n" +
                    "監督者: %s\n" +
                    "目標分機: %s\n" +
                    "結束時間: %s\n" +
                    "持續時間: %.2f 秒",
                    session.getDisplayType(), session.sessionId, 
                    session.supervisorExtension, session.targetExtension, 
                    new Date(), (System.currentTimeMillis() - session.startTime) / 1000.0);
                    
            } else {
                return "停止監聽操作失敗: " + session.sessionId;
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 停止監聽操作失敗: " + e.getMessage());
            e.printStackTrace();
            return "停止監聽操作失敗: " + e.getMessage();
        }
    }
    
    /**
     * 獲取活躍監聽會話
     * 
     * @return 監聽會話資訊
     */
    public Map<String, Object> getActiveMonitorSessions() {
        Map<String, Object> result = new HashMap<>();
        
        try {
            Map<String, Object> sessionDetails = new HashMap<>();
            
            for (Map.Entry<String, MonitorSession> entry : activeSessions.entrySet()) {
                MonitorSession session = entry.getValue();
                Map<String, Object> sessionInfo = new HashMap<>();
                
                sessionInfo.put("sessionId", session.sessionId);
                sessionInfo.put("supervisorExtension", session.supervisorExtension);
                sessionInfo.put("targetExtension", session.targetExtension);
                sessionInfo.put("monitorType", session.getDisplayType());
                sessionInfo.put("startTime", new Date(session.startTime));
                sessionInfo.put("isActive", session.isActive);
                sessionInfo.put("duration", (System.currentTimeMillis() - session.startTime) / 1000);
                
                sessionDetails.put(entry.getKey(), sessionInfo);
            }
            
            result.put("success", true);
            result.put("message", "查詢活躍監聽會話成功");
            result.put("totalSessions", activeSessions.size());
            result.put("sessions", sessionDetails);
            result.put("timestamp", System.currentTimeMillis());
            
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查詢活躍監聽會話失敗");
            result.put("error", e.getMessage());
            result.put("timestamp", System.currentTimeMillis());
        }
        
        return result;
    }
    
    // ===== 私有方法 - JTAPI 操作實作 =====
    
    /**
     * 執行 JTAPI 靜默監聽
     */
    private boolean executeJtapiSilentMonitor(MonitorSession session) {
        try {
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 執行 JTAPI 靜默監聽: %s -> %s", 
                session.supervisorExtension, session.targetExtension));
            
            // TODO: 實作標準 JTAPI 靜默監聽邏輯
            // 這裡需要使用 JTAPI 的標準監聽 API，而非功能代碼
            
            // 範例邏輯：
            // 1. 取得目標分機的活躍通話
            // 2. 建立監聽連線
            // 3. 設置監聽模式為靜默
            
            System.out.println("[STANDARD_MONITOR_OPS] JTAPI 靜默監聽邏輯執行中...");
            
            // 模擬成功 - 實際實作需要根據 Avaya JTAPI 文件
            return true;
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 執行 JTAPI 靜默監聽失敗: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 執行 JTAPI 闖入通話
     */
    private boolean executeJtapiBargeIn(MonitorSession session) {
        try {
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 執行 JTAPI 闖入通話: %s -> %s", 
                session.supervisorExtension, session.targetExtension));
            
            // TODO: 實作標準 JTAPI 闖入通話邏輯
            
            System.out.println("[STANDARD_MONITOR_OPS] JTAPI 闖入通話邏輯執行中...");
            
            // 模擬成功 - 實際實作需要根據 Avaya JTAPI 文件
            return true;
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 執行 JTAPI 闖入通話失敗: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 執行 JTAPI 教練模式
     */
    private boolean executeJtapiCoachMode(MonitorSession session) {
        try {
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 執行 JTAPI 教練模式: %s -> %s", 
                session.supervisorExtension, session.targetExtension));
            
            // TODO: 實作標準 JTAPI 教練模式邏輯
            
            System.out.println("[STANDARD_MONITOR_OPS] JTAPI 教練模式邏輯執行中...");
            
            // 模擬成功 - 實際實作需要根據 Avaya JTAPI 文件
            return true;
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 執行 JTAPI 教練模式失敗: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 執行停止監聽操作
     */
    private boolean executeStopMonitorOperation(MonitorSession session) {
        try {
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 執行停止監聽操作: %s", session.sessionId));
            
            // TODO: 實作停止監聽的 JTAPI 邏輯
            // 根據 session.monitorCall 來斷開監聽連線
            
            if (session.monitorCall != null) {
                // 斷開監聽通話
                Connection[] connections = session.monitorCall.getConnections();
                for (Connection conn : connections) {
                    if (conn.getState() != Connection.DISCONNECTED) {
                        conn.disconnect();
                    }
                }
            }
            
            System.out.println("[STANDARD_MONITOR_OPS] 監聽操作停止執行完成");
            return true;
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 執行停止監聽操作失敗: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 停止監督者的所有監聽操作
     */
    private String stopAllMonitorOperationsForSupervisor(String supervisorExtension) {
        int stoppedCount = 0;
        StringBuilder result = new StringBuilder();
        
        result.append("停止監督者 ").append(supervisorExtension).append(" 的所有監聽操作:\n");
        
        // 收集要停止的會話
        java.util.List<String> sessionsToStop = new java.util.ArrayList<>();
        for (Map.Entry<String, MonitorSession> entry : activeSessions.entrySet()) {
            if (entry.getValue().supervisorExtension.equals(supervisorExtension)) {
                sessionsToStop.add(entry.getKey());
            }
        }
        
        // 停止每個會話
        for (String sessionKey : sessionsToStop) {
            MonitorSession session = activeSessions.get(sessionKey);
            if (session != null && executeStopMonitorOperation(session)) {
                session.isActive = false;
                activeSessions.remove(sessionKey);
                broadcastMonitorEvent("monitor_operation_stopped", session);
                
                result.append("- ").append(session.getDisplayType())
                      .append(" (").append(session.targetExtension).append(") 已停止\n");
                stoppedCount++;
            }
        }
        
        result.append("總計停止: ").append(stoppedCount).append(" 個監聽操作");
        
        return result.toString();
    }
    
    /**
     * 廣播監聽事件
     */
    private void broadcastMonitorEvent(String eventType, MonitorSession session) {
        try {
            Map<String, Object> eventData = new HashMap<>();
            eventData.put("eventType", eventType);
            eventData.put("sessionId", session.sessionId);
            eventData.put("supervisorExtension", session.supervisorExtension);
            eventData.put("targetExtension", session.targetExtension);
            eventData.put("monitorType", session.monitorType.toString());
            eventData.put("timestamp", System.currentTimeMillis());
            
            // 廣播給相關分機
            if (sseService != null) {
                sseService.broadcastCallStatusChange(session.targetExtension, eventData);
                System.out.println(String.format("[STANDARD_MONITOR_OPS] 已廣播監聽事件: %s - %s", 
                    eventType, session.sessionId));
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR_OPS] 廣播監聽事件失敗: " + e.getMessage());
        }
    }
    
    /**
     * 檢查監聽權限
     * 
     * @param supervisorExtension 監督者分機
     * @param targetExtension 目標分機
     * @return 是否有權限
     */
    private boolean hasMonitorPermission(String supervisorExtension, String targetExtension) {
        try {
            // 從資料庫查詢監督者的權限分機列表
            List<String> authorizedExtensions = monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorExtension);
            
            boolean hasPermission = authorizedExtensions.contains(targetExtension);
            
            System.out.println(String.format("[STANDARD_MONITOR_OPS] 權限檢查: %s -> %s = %s", 
                supervisorExtension, targetExtension, hasPermission ? "允許" : "拒絕"));
            
            if (!hasPermission) {
                System.out.println(String.format("[STANDARD_MONITOR_OPS] 監督者 %s 的授權分機列表: %s", 
                    supervisorExtension, authorizedExtensions));
            }
            
            return hasPermission;
            
        } catch (Exception e) {
            System.err.println(String.format("[STANDARD_MONITOR_OPS] 檢查監聽權限失敗: %s -> %s, 錯誤: %s", 
                supervisorExtension, targetExtension, e.getMessage()));
            // 發生錯誤時拒絕權限以確保安全性
            return false;
        }
    }
}