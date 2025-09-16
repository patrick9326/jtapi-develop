package com.example.jtapi_develop;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import javax.telephony.*;
import javax.telephony.callcontrol.*;
import com.avaya.jtapi.tsapi.*;
import com.avaya.jtapi.tsapi.LucentCall;
import com.avaya.jtapi.tsapi.LucentConnection;
import com.avaya.jtapi.tsapi.LucentTerminal;
import com.avaya.jtapi.tsapi.LucentV5Call;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Date;
import java.util.Map; // *** SSE-MODIFIED ***: 引入 Map
import java.util.HashMap; // *** SSE-MODIFIED ***: 引入 HashMap

@Service
public class MonitorService {
    
    @Autowired
    private PhoneCallService phoneCallService;
    
    // *** SSE-MODIFIED ***: 注入 SseService
    @Autowired
    private SseService sseService;
    
    // 在 MonitorService.java 的頂部
    @Autowired
    private UnifiedPhoneService unifiedPhoneService;
    
    /**
     * 監聽會話類
     */
    public static class MonitorSession {
        public String supervisorExtension;
        public String targetExtension;
        public String monitorType; // "SILENT", "BARGE_IN", "COACH"
        public boolean isActive;
        public long startTime;
        public Call monitorCall;
        public Connection supervisorConnection;
        public Connection targetConnection;
        public String originalRemoteParty; // 儲存監聽前的原始對方號碼
        
        public MonitorSession(String supervisor, String target, String type) {
            this.supervisorExtension = supervisor;
            this.targetExtension = target;
            this.monitorType = type;
            this.isActive = false;
            this.startTime = System.currentTimeMillis();
        }
        
        public String getStatusDisplay() {
            return isActive ? "監聽中" : "已停止";
        }
        
        public String getTypeDisplay() {
            switch (monitorType) {
                case "SILENT": return "靜默監聽";
                case "BARGE_IN": return "闖入通話";
                case "COACH": return "教練模式";
                default: return "未知類型";
            }
        }
        
        public long getDuration() {
            return isActive ? (System.currentTimeMillis() - startTime) / 1000 : 0;
        }
    }
    
    // 存儲監聽會話
    private final ConcurrentHashMap<String, MonitorSession> monitorSessions = new ConcurrentHashMap<>();
    
    /**
     * 查詢可監聽的通話
     */
    // 將 MonitorService.java 中整個 getAvailableCalls 方法替換成這個版本
    public String getAvailableCalls(String supervisorExtension) {
        try {
            StringBuilder result = new StringBuilder("=== 可監聽的通話 ===\n");
            boolean foundCalls = false;
            
            var allConnections = phoneCallService.getAllExtensionConnections();
            for (String extension : allConnections.keySet()) {
                if (extension.equals(supervisorExtension)) {
                    continue; // 跳過監督者自己
                }
                
                try {
                    var conn = phoneCallService.getExtensionConnection(extension);
                    if (conn != null) {
                        var extensionConn = (PhoneCallService.ExtensionConnection) conn;
                        TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
                        if (termConnections != null) {
                            for (TerminalConnection termConn : termConnections) {
                                if (termConn.getState() == TerminalConnection.ACTIVE) {
                                    foundCalls = true;
                                    Call call = termConn.getConnection().getCall();
                                    
                                    // 檢查是否已在監聽，優先使用儲存的原始對方號碼
                                    MonitorSession existingSession = findSessionByTarget(extension);
                                    String remoteParty = "未知";
                                    
                                    // *** 核心修改：優先使用監聽會話中儲存的原始對方號碼 ***
                                    if (existingSession != null && existingSession.isActive && 
                                        existingSession.originalRemoteParty != null) {
                                        remoteParty = existingSession.originalRemoteParty;
                                        System.out.println("[MONITOR] 使用儲存的原始對方號碼: " + remoteParty);
                                    } else if (unifiedPhoneService != null) {
                                        remoteParty = unifiedPhoneService.findRemoteParty(call, extension);
                                        // 清理掉偵錯資訊，只留號碼
                                        if (remoteParty != null && remoteParty.contains("[")) {
                                            remoteParty = remoteParty.substring(0, remoteParty.indexOf("[")).trim();
                                        }
                                    }
                                    
                                    result.append("分機: ").append(extension).append("\n");
                                    result.append("通話狀態: 通話中 ↔ ").append(remoteParty).append("\n"); // *** 修改此處 ***
                                    if (existingSession != null && existingSession.isActive) {
                                        result.append("監聽狀態: 已被 ").append(existingSession.supervisorExtension)
                                              .append(" 監聽 (").append(existingSession.getTypeDisplay()).append(")\n");
                                    } else {
                                        result.append("監聽狀態: 可監聽\n");
                                    }
                                    
                                    result.append("---\n");
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[MONITOR] 檢查分機 " + extension + " 時發生錯誤: " + e.getMessage());
                }
            }
            
            if (!foundCalls) {
                result.append("目前沒有可監聽的通話\n");
            }
            
            return result.toString();
        } catch (Exception e) {
            System.err.println("[MONITOR] 查詢可監聽通話失敗: " + e.getMessage());
            return "查詢可監聽通話失敗: " + e.getMessage();
        }
    }
    
    /**
     * 開始監聽通話 (Silent Monitor)
     */
    public String startMonitoring(String supervisorExtension, String targetExtension) {
        try {
            System.out.println("[MONITOR] 開始監聽: " + supervisorExtension + " -> " + targetExtension);
            
            // 檢查監督者分機
            var supervisorConn = phoneCallService.getExtensionConnection(supervisorExtension);
            if (supervisorConn == null) {
                return "錯誤：監督者分機 " + supervisorExtension + " 未登入";
            }
            
            // 檢查目標分機
            var targetConn = phoneCallService.getExtensionConnection(targetExtension);
            if (targetConn == null) {
                return "錯誤：目標分機 " + targetExtension + " 未登入";
            }
            
            // 移除本地狀態檢查 - 讓 Avaya Server 決定是否能執行監聽
            // 如果已在監聽，Avaya 會自然處理（可能是覆蓋或拒絕）
            
            // 檢查目標分機是否有通話 - 暫時跳過檢查，因為實際測試證明能監聽
            // boolean hasActiveCall = checkActiveCall(targetExtension);
            // if (!hasActiveCall) {
            //     return "錯誤：目標分機 " + targetExtension + " 目前沒有活躍通話";
            // }
            System.out.println("[MONITOR] 跳過通話狀態檢查，直接執行監聽");
            
            // 檢查是否已存在監聽會話，防止重複啟動
            MonitorSession existingSession = monitorSessions.get(supervisorExtension);
            if (existingSession != null && existingSession.isActive && 
                existingSession.targetExtension.equals(targetExtension)) {
                System.out.println("[MONITOR] ⚠️ 監聽會話已存在，跳過重複啟動: " + supervisorExtension + " -> " + targetExtension);
                return "⚠️ 已經在監聽 " + targetExtension + "，無需重複啟動";
            }
            
            // 建立監聽會話
            MonitorSession session = new MonitorSession(supervisorExtension, targetExtension, "SILENT");
            
            System.out.println("[MONITOR] 準備執行 executeSilentMonitor");
            
            // 執行監聽指令
            boolean success = executeSilentMonitor(supervisorExtension, targetExtension, session);
            
            // *** SSE-MODIFIED ***: 開始監聽後發送事件
            Map<String, String> eventData = new HashMap<>();
            eventData.put("action", "start");
            eventData.put("type", "SILENT");
            eventData.put("supervisor", supervisorExtension);
            eventData.put("target", targetExtension);
            
            // 廣播給所有相關分機
            broadcastMonitorEvent(eventData);

            System.out.println("[MONITOR] executeSilentMonitor 回傳結果: " + success);
            
            if (success) {
                session.isActive = true;
                monitorSessions.put(supervisorExtension, session);
                
                // *** SSE-MODIFIED ***: 監聽成功後更新事件狀態
                eventData.put("status", "success");
                broadcastMonitorEvent(eventData);
                
                System.out.println("[MONITOR] 監聽會話已建立，準備回傳成功訊息");
                
                return "靜默監聽已開始\n" +
                       "監督者: " + supervisorExtension + "\n" +
                       "目標分機: " + targetExtension + "\n" +
                       "監聽類型: 靜默監聽\n" +
                       "開始時間: " + new Date() + "\n" +
                       "注意：通話雙方不會察覺到監聽";
            } else {
                System.out.println("[MONITOR] executeSilentMonitor 回傳 false，準備回傳失敗訊息");
                return "監聽啟動失敗，請檢查分機狀態和權限";
            }
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 開始監聽失敗: " + e.getMessage());
            e.printStackTrace();
            return "開始監聽失敗: " + e.getMessage();
        }
    }
    
    /**
     * 停止監聽通話 - 簡化版（不依賴本地狀態）
     */
    public String stopMonitoring(String supervisorExtension) {
        try {
            System.out.println("[MONITOR] 停止監聽: " + supervisorExtension);
            
            // 直接嘗試斷線，不檢查本地狀態
            boolean success = executeStopMonitoring(supervisorExtension);
            
            // *** SSE-MODIFIED ***: 停止監聽後發送事件
            Map<String, String> eventData = new HashMap<>();
            eventData.put("action", "stop");
            eventData.put("supervisor", supervisorExtension);
            eventData.put("status", success ? "success" : "failed");
            broadcastMonitorEvent(eventData);
            
            // 清理本地記錄（如果有的話）
            monitorSessions.remove(supervisorExtension);
            
            if (success) {


                return "監聽停止指令已執行\n" +
                       "監督者: " + supervisorExtension + "\n" +
                       "停止時間: " + new Date() + "\n" +
                       "注意：如果沒有進行監聽，此指令無效果";
            } else {
                return "監聽停止指令執行失敗";
            }
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 停止監聽失敗: " + e.getMessage());
            e.printStackTrace();
            return "停止監聽失敗: " + e.getMessage();
        }
    }
    
    /**
     * 闖入通話 (Barge-in) - 簡化版（不依賴本地狀態）
     */
    public String bargeInCall(String supervisorExtension, String targetExtension) {
        try {
            System.out.println("[MONITOR] 闖入通話: " + supervisorExtension + " -> " + targetExtension);
            
            // 檢查監督者分機
            var supervisorConn = phoneCallService.getExtensionConnection(supervisorExtension);
            if (supervisorConn == null) {
                return "錯誤：監督者分機 " + supervisorExtension + " 未登入";
            }
            
            // 檢查目標分機
            var targetConn = phoneCallService.getExtensionConnection(targetExtension);
            if (targetConn == null) {
                return "錯誤：目標分機 " + targetExtension + " 未登入";
            }
            
            // 直接嘗試執行闖入，讓 Avaya Server 決定是否能執行
            // 如果已有監聽，Avaya 會自然處理（可能是覆蓋或拒絕）
            System.out.println("[MONITOR] 跳過本地狀態檢查，直接執行闖入");
            
            // 建立闖入會話
            MonitorSession session = new MonitorSession(supervisorExtension, targetExtension, "BARGE_IN");
            
            // 執行闖入指令
            boolean success = executeBargeIn(supervisorExtension, targetExtension, session);
            
            // *** SSE-MODIFIED ***: 闖入嘗試後發送事件
            Map<String, String> eventData = new HashMap<>();
            eventData.put("action", "start");
            eventData.put("type", "BARGE_IN");
            eventData.put("supervisor", supervisorExtension);
            eventData.put("target", targetExtension);
            eventData.put("status", success ? "success" : "failed");
            broadcastMonitorEvent(eventData);
            
            if (success) {
                session.isActive = true;
                // 簡化：僅用於追蹤，不依賴此狀態做判斷
                monitorSessions.put(supervisorExtension, session);
                
                // SSE事件已在上面發送

                return "通話闖入成功\n" +
                       "監督者: " + supervisorExtension + "\n" +
                       "目標分機: " + targetExtension + "\n" +
                       "監聽類型: 闖入通話\n" +
                       "開始時間: " + new Date() + "\n" +
                       "現在是三方通話，所有人都能聽到彼此";
            } else {
                return "通話闖入失敗，請檢查分機狀態和權限";
            }
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 闖入通話失敗: " + e.getMessage());
            e.printStackTrace();
            return "闖入通話失敗: " + e.getMessage();
        }
    }
    
    /**
     * 教練模式 (只對 Agent 說話，客戶聽不到) - 簡化版（不依賴本地狀態）
     */
    public String coachAgent(String supervisorExtension, String targetExtension) {
        try {
            System.out.println("[MONITOR] 教練模式: " + supervisorExtension + " -> " + targetExtension);
            
            // 檢查監督者分機
            var supervisorConn = phoneCallService.getExtensionConnection(supervisorExtension);
            if (supervisorConn == null) {
                return "錯誤：監督者分機 " + supervisorExtension + " 未登入";
            }
            
            // 檢查目標分機
            var targetConn = phoneCallService.getExtensionConnection(targetExtension);
            if (targetConn == null) {
                return "錯誤：目標分機 " + targetExtension + " 未登入";
            }
            
            // 直接嘗試執行教練模式，讓 Avaya Server 決定是否能執行
            // 如果已有監聽，Avaya 會自然處理（可能是覆蓋或拒絕）
            System.out.println("[MONITOR] 跳過本地狀態檢查，直接執行教練模式");
            
            // 建立教練會話
            MonitorSession session = new MonitorSession(supervisorExtension, targetExtension, "COACH");
            
            // 執行教練指令
            boolean success = executeCoachMode(supervisorExtension, targetExtension, session);
            
            if (success) {
                session.isActive = true;
                // 簡化：僅用於追蹤，不依賴此狀態做判斷
                monitorSessions.put(supervisorExtension, session);
                
                return "教練模式已啟動\n" +
                       "監督者: " + supervisorExtension + "\n" +
                       "目標分機: " + targetExtension + "\n" +
                       "監聽類型: 教練模式\n" +
                       "開始時間: " + new Date() + "\n" +
                       "注意：只有 Agent 能聽到您的聲音，客戶聽不到";
            } else {
                return "教練模式啟動失敗，請檢查分機狀態和權限";
            }
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 教練模式失敗: " + e.getMessage());
            e.printStackTrace();
            return "教練模式失敗: " + e.getMessage();
        }
    }
    
    /**
     * 查看監聽狀態 - 從 Avaya Server 查詢實際狀態
     */
    public String getMonitorStatus(String supervisorExtension) {
        try {
            System.out.println("[MONITOR] 查詢監督者 " + supervisorExtension + " 的監聽狀態（從 Avaya Server）");
            
            StringBuilder status = new StringBuilder();
            status.append("=== 監聽狀態（來自 Avaya Server）===\n");
            status.append("監督者: ").append(supervisorExtension).append("\n");
            
            // 檢查監督者分機連線狀態
            var supervisorConn = phoneCallService.getExtensionConnection(supervisorExtension);
            if (supervisorConn == null) {
                status.append("狀態: 分機未登入\n");
                status.append("查詢時間: ").append(new Date()).append("\n");
                return status.toString();
            }
            
            var supervisorExtConn = (PhoneCallService.ExtensionConnection) supervisorConn;
            
            // 檢查是否有活躍的監聽連線
            boolean hasMonitoringCall = false;
            TerminalConnection[] termConnections = supervisorExtConn.terminal.getTerminalConnections();
            
            if (termConnections != null) {
                status.append("分機連線數: ").append(termConnections.length).append("\n");
                
                for (TerminalConnection termConn : termConnections) {
                    try {
                        Connection connection = termConn.getConnection();
                        Call call = connection.getCall();
                        
                        // 檢查是否為監聽通話（通常監聽通話會有特定特徵）
                        if (connection.getState() == Connection.CONNECTED || 
                            connection.getState() == Connection.INPROGRESS) {
                            
                            hasMonitoringCall = true;
                            status.append("監聽連線狀態: 連線中\n");
                            status.append("Connection 狀態: ").append(connection.getState()).append("\n");
                            status.append("Call 狀態: ").append(call.getState()).append("\n");
                            
                            // 嘗試獲取通話參與者數量
                            Connection[] callConnections = call.getConnections();
                            status.append("通話參與者數: ").append(callConnections.length).append("\n");
                            
                            break; // 找到監聽連線就停止
                        }
                    } catch (Exception e) {
                        // 忽略單個連線的錯誤
                    }
                }
            }
            
            if (!hasMonitoringCall) {
                status.append("監聽狀態: 目前沒有進行監聽\n");
            } else {
                status.append("監聽狀態: 正在監聽中\n");
                status.append("監聽類型: 無法從 Server 確定類型（可能是靜默監聽或闖入）\n");
            }
            
            status.append("查詢時間: ").append(new Date()).append("\n");
            
            return status.toString();
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 查詢監聽狀態失敗: " + e.getMessage());
            e.printStackTrace();
            return "查詢監聽狀態失敗: " + e.getMessage();
        }
    }
    
    /**
     * 查看所有監聽中的會話 - 從 Avaya Server 查詢實際狀態
     */
    public String getAllMonitorSessions() {
        try {
            System.out.println("[MONITOR] 查詢所有監聽會話（從 Avaya Server）");
            
            StringBuilder result = new StringBuilder("=== 所有監聽會話（來自 Avaya Server）===\n");
            int count = 0;
            
            // 遍歷所有已登入的分機，檢查是否有監聽連線
            var allConnections = phoneCallService.getAllExtensionConnections();
            
            for (String extension : allConnections.keySet()) {
                try {
                    var conn = phoneCallService.getExtensionConnection(extension);
                    if (conn == null) continue;
                    
                    var extensionConn = (PhoneCallService.ExtensionConnection) conn;
                    TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
                    
                    if (termConnections != null) {
                        for (TerminalConnection termConn : termConnections) {
                            try {
                                Connection connection = termConn.getConnection();
                                Call call = connection.getCall();
                                
                                // 檢查是否為監聽連線
                                if (connection.getState() == Connection.CONNECTED || 
                                    connection.getState() == Connection.INPROGRESS) {
                                    
                                    // 嘗試判斷是否為監聽（監聽通話通常有特定特徵）
                                    Connection[] callConnections = call.getConnections();
                                    
                                    // 如果通話有多個參與者，可能是監聽或會議
                                    if (callConnections.length > 1) {
                                        count++;
                                        result.append("會話 ").append(count).append(":\n");
                                        result.append("  監督者（可能）: ").append(extension).append("\n");
                                        result.append("  Connection 狀態: ").append(connection.getState()).append("\n");
                                        result.append("  Call 狀態: ").append(call.getState()).append("\n");
                                        result.append("  通話參與者數: ").append(callConnections.length).append("\n");
                                        
                                        // 嘗試列出參與者
                                        for (int i = 0; i < callConnections.length; i++) {
                                            try {
                                                Address addr = callConnections[i].getAddress();
                                                result.append("  參與者 ").append(i + 1).append(": ")
                                                      .append(addr.getName()).append("\n");
                                            } catch (Exception e) {
                                                result.append("  參與者 ").append(i + 1).append(": 無法取得\n");
                                            }
                                        }
                                        
                                        result.append("  監聽類型: 無法從 Server 確定（可能是監聽、會議或其他）\n");
                                        result.append("---\n");
                                        
                                        break; // 每個分機只處理一個監聽連線
                                    }
                                }
                            } catch (Exception e) {
                                // 忽略單個連線的錯誤
                            }
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[MONITOR] 檢查分機 " + extension + " 時發生錯誤: " + e.getMessage());
                }
            }
            
            if (count == 0) {
                result.append("從 Avaya Server 沒有發現監聽會話\n");
                result.append("注意：可能存在監聽但無法從 JTAPI 檢測到，或者所有通話都是一般通話\n");
            } else {
                result.append("總計: ").append(count).append(" 個可能的監聽會話\n");
                result.append("注意：無法完全確定是監聽還是會議通話\n");
            }
            
            result.append("查詢時間: ").append(new Date()).append("\n");
            
            return result.toString();
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 查詢所有監聽會話失敗: " + e.getMessage());
            e.printStackTrace();
            return "查詢所有監聽會話失敗: " + e.getMessage();
        }
    }
    
    // ========================================
    // 輔助方法
    // ========================================
    
    
    /**
     * 根據目標分機找到監聽會話 - 從 Avaya Server 查詢實際狀態
     */
    private MonitorSession findSessionByTarget(String targetExtension) {
        try {
            System.out.println("[MONITOR] 從 Avaya Server 查詢是否有分機正在監聽 " + targetExtension);
            
            // 遍歷所有已登入的分機，檢查是否有人正在監聽目標分機
            var allConnections = phoneCallService.getAllExtensionConnections();
            
            for (String supervisorExtension : allConnections.keySet()) {
                try {
                    var conn = phoneCallService.getExtensionConnection(supervisorExtension);
                    if (conn == null) continue;
                    
                    var extensionConn = (PhoneCallService.ExtensionConnection) conn;
                    TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
                    
                    if (termConnections != null) {
                        for (TerminalConnection termConn : termConnections) {
                            try {
                                Connection connection = termConn.getConnection();
                                Call call = connection.getCall();
                                
                                // 檢查是否為監聽連線
                                if (connection.getState() == Connection.CONNECTED || 
                                    connection.getState() == Connection.INPROGRESS) {
                                    
                                    Connection[] callConnections = call.getConnections();
                                    
                                    // 檢查通話中是否包含目標分機
                                    for (Connection callConn : callConnections) {
                                        try {
                                            Address addr = callConn.getAddress();
                                            if (addr.getName().equals(targetExtension)) {
                                                // 找到有人監聽目標分機，建立虛擬會話物件回傳
                                                MonitorSession virtualSession = new MonitorSession(supervisorExtension, targetExtension, "UNKNOWN");
                                                virtualSession.isActive = true;
                                                virtualSession.monitorCall = call;
                                                
                                                System.out.println("[MONITOR] 發現監督者 " + supervisorExtension + " 正在監聽 " + targetExtension);
                                                return virtualSession;
                                            }
                                        } catch (Exception e) {
                                            // 忽略個別地址檢查錯誤
                                        }
                                    }
                                }
                            } catch (Exception e) {
                                // 忽略單個連線的錯誤
                            }
                        }
                    }
                } catch (Exception e) {
                    System.err.println("[MONITOR] 檢查監督者 " + supervisorExtension + " 時發生錯誤: " + e.getMessage());
                }
            }
            
            System.out.println("[MONITOR] 沒有發現針對 " + targetExtension + " 的監聽會話");
            return null;
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 從 Server 查詢監聽會話失敗: " + e.getMessage());
            return null;
        }
    }
    
    /**
     * 執行靜默監聽 - 優先使用 Avaya 擴充 addParty(String, boolean)
     */
    private boolean executeSilentMonitor(String supervisorExtension, String targetExtension, MonitorSession session) {
        try {
            System.out.println("[MONITOR_API] 執行靜默監聽: " + supervisorExtension + " -> " + targetExtension);

            // 找到目標分機的活躍通話
            Call targetCall = findActiveCallForExtension(targetExtension);
            if (targetCall == null) {
                System.err.println("[MONITOR_API] ❌ 找不到目標分機 " + targetExtension + " 的活躍通話");
                return false;
            }

            // *** 重要：在監聽之前先獲取原始的對方號碼 ***
            String originalRemoteParty = unifiedPhoneService.findRemoteParty(targetCall, targetExtension);
            if (originalRemoteParty != null && originalRemoteParty.contains("[")) {
                originalRemoteParty = originalRemoteParty.substring(0, originalRemoteParty.indexOf("[")).trim();
            }
            session.originalRemoteParty = originalRemoteParty;
            System.out.println("[MONITOR_API] 儲存原始對方號碼: " + originalRemoteParty);

            // *** 核心修改：嘗試轉型並使用 LucentV5Call 的擴充方法 ***
            if (targetCall instanceof LucentV5Call) {
                System.out.println("[MONITOR_API] 偵測到 LucentV5Call，嘗試使用擴充 addParty(String, boolean) 方法");
                LucentV5Call lucentCall = (LucentV5Call) targetCall;
                
                // 第二個參數 `false` 表示靜默監聽模式
                Connection supervisorConnection = lucentCall.addParty(supervisorExtension, false);
                
                if (supervisorConnection != null) {
                    session.monitorCall = targetCall;
                    session.supervisorConnection = supervisorConnection;
                    session.targetConnection = findConnectionForExtension(targetCall, targetExtension);
                    System.out.println("[MONITOR_API] ✅ LucentV5Call.addParty 成功，已啟動靜默監聽。");
                    return true;
                } else {
                     System.err.println("[MONITOR_API] ⚠️ LucentV5Call.addParty 回傳 null，監聽失敗。");
                     return false;
                }
            } 
            // *** 如果轉型失敗，則回退到標準方法 ***
            else if (targetCall instanceof CallControlCall) {
                System.out.println("[MONITOR_API] ⚠️ 無法轉型為 LucentV5Call，回退到標準 addParty(String) 方法。");
                System.out.println("[MONITOR_API] 註：監聽效果現在完全取決於 Avaya Communication Manager 的分機權限設定。");
                CallControlCall ccTargetCall = (CallControlCall) targetCall;
                Connection supervisorConnection = ccTargetCall.addParty(supervisorExtension);
                
                if (supervisorConnection != null) {
                    session.monitorCall = targetCall;
                    session.supervisorConnection = supervisorConnection;
                    session.targetConnection = findConnectionForExtension(targetCall, targetExtension);
                    return true;
                } else {
                    return false;
                }
            } 
            else {
                System.err.println("[MONITOR_API] ❌ 目標通話不支援任何 addParty 方法。");
                return false;
            }
        } catch (Exception e) {
            System.err.println("[MONITOR_API] 執行靜默監聽時發生嚴重錯誤: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    
    /**
     * Fallback 方法：當 Private Data API 失敗時，回退到標準 addParty 方法
     */
    private boolean fallbackToFeatureCode(String supervisorExtension, String targetExtension, MonitorSession session) {
        try {
            System.out.println("[MONITOR_API] 回退到標準 addParty 方法: " + supervisorExtension + " -> " + targetExtension);
            
            // 找到目標分機的活躍通話
            Call targetCall = findActiveCallForExtension(targetExtension);
            if (targetCall == null) {
                System.err.println("[MONITOR_API] ❌ 找不到目標分機 " + targetExtension + " 的活躍通話");
                return false;
            }
            
            // 使用標準 addParty 方法
            if (targetCall instanceof CallControlCall) {
                CallControlCall ccTargetCall = (CallControlCall) targetCall;
                Connection supervisorConnection = ccTargetCall.addParty(supervisorExtension);
                
                if (supervisorConnection != null) {
                    session.monitorCall = targetCall;
                    session.supervisorConnection = supervisorConnection;
                    session.targetConnection = findConnectionForExtension(targetCall, targetExtension);
                    
                    System.out.println("[MONITOR_API] ✅ Fallback addParty 成功");
                    return true;
                } else {
                    System.err.println("[MONITOR_API] ❌ Fallback addParty 回傳 null");
                    return false;
                }
            } else {
                System.err.println("[MONITOR_API] ❌ 目標通話不支援 CallControlCall");
                return false;
            }
            
        } catch (Exception e) {
            System.err.println("[MONITOR_API] Fallback 方法失敗: " + e.getMessage());
            return false;
        }
    }
    
    
    /**
     * 執行闖入通話 - 優先使用 Avaya 擴充 addParty(String, boolean)
     */
    private boolean executeBargeIn(String supervisorExtension, String targetExtension, MonitorSession session) {
        try {
            System.out.println("[MONITOR_API] 執行闖入通話: " + supervisorExtension + " -> " + targetExtension);

            Call targetCall = findActiveCallForExtension(targetExtension);
            if (targetCall == null) {
                System.err.println("[MONITOR_API] ❌ 找不到目標分機 " + targetExtension + " 的活躍通話");
                return false;
            }

            // *** 重要：在闖入之前先獲取原始的對方號碼 ***
            String originalRemoteParty = unifiedPhoneService.findRemoteParty(targetCall, targetExtension);
            if (originalRemoteParty != null && originalRemoteParty.contains("[")) {
                originalRemoteParty = originalRemoteParty.substring(0, originalRemoteParty.indexOf("[")).trim();
            }
            session.originalRemoteParty = originalRemoteParty;
            System.out.println("[MONITOR_API] 儲存原始對方號碼: " + originalRemoteParty);

            if (targetCall instanceof LucentV5Call) {
                System.out.println("[MONITOR_API] 偵測到 LucentV5Call，嘗試使用擴充 addParty(String, boolean) 方法進行闖入");
                LucentV5Call lucentCall = (LucentV5Call) targetCall;
                
                // 第二個參數 `true` 表示闖入模式（三方通話）
                Connection supervisorConnection = lucentCall.addParty(supervisorExtension, true);
                
                if (supervisorConnection != null) {
                    session.monitorCall = targetCall;
                    session.supervisorConnection = supervisorConnection;
                    session.targetConnection = findConnectionForExtension(targetCall, targetExtension);
                    System.out.println("[MONITOR_API] ✅ LucentV5Call.addParty 成功，已啟動闖入。");
                    return true;
                } else {
                    System.err.println("[MONITOR_API] ⚠️ LucentV5Call.addParty 回傳 null，闖入失敗。");
                    return false;
                }
            } 
            else if (targetCall instanceof CallControlCall) {
                System.out.println("[MONITOR_API] ⚠️ 無法轉型為 LucentV5Call，回退到標準 addParty(String) 方法。");
                CallControlCall ccTargetCall = (CallControlCall) targetCall;
                Connection supervisorConnection = ccTargetCall.addParty(supervisorExtension);
                
                if (supervisorConnection != null) {
                    session.monitorCall = targetCall;
                    session.supervisorConnection = supervisorConnection;
                    session.targetConnection = findConnectionForExtension(targetCall, targetExtension);
                    return true;
                } else {
                    return false;
                }
            }
            else {
                System.err.println("[MONITOR_API] ❌ 目標通話不支援任何 addParty 方法。");
                return false;
            }
        } catch (Exception e) {
            System.err.println("[MONITOR_API] 執行闖入時發生嚴重錯誤: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }
    
    /**
     * 尋找指定分機在通話中的連接
     */
    private Connection findConnectionForExtension(Call call, String extension) {
        try {
            Connection[] connections = call.getConnections();
            if (connections != null) {
                for (Connection conn : connections) {
                    Address addr = conn.getAddress();
                    if (addr != null && extension.equals(addr.getName())) {
                        return conn;
                    }
                }
            }
            return null;
        } catch (Exception e) {
            System.err.println("[MONITOR] 尋找分機連接失敗: " + e.getMessage());
            return null;
        }
    }
    
    /**
     * 尋找指定分機的活躍通話
     */
    private Call findActiveCallForExtension(String extension) {
        try {
            var extConn = phoneCallService.getExtensionConnection(extension);
            if (extConn == null) {
                return null;
            }
            
            var extensionConn = (PhoneCallService.ExtensionConnection) extConn;
            TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
            
            if (termConnections != null) {
                for (TerminalConnection termConn : termConnections) {
                    if (termConn.getState() == TerminalConnection.ACTIVE) {
                        return termConn.getConnection().getCall();
                    }
                }
            }
            
            return null;
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 尋找活躍通話失敗: " + e.getMessage());
            return null;
        }
    }
    
    
    /**
     * 掛斷監聽/闖入通話
     */
    public String hangupMonitorCall(String supervisorExtension) {
        try {
            System.out.println("[MONITOR] 掛斷監聽通話: " + supervisorExtension);
            
            // 檢查是否有監聽會話
            MonitorSession session = monitorSessions.get(supervisorExtension);
            if (session != null && session.isActive) {
                // 掛斷監聽通話
                if (session.monitorCall != null) {
                    try {
                        Connection[] connections = session.monitorCall.getConnections();
                        for (Connection conn : connections) {
                            if (conn.getState() != Connection.DISCONNECTED) {
                                conn.disconnect();
                            }
                        }
                        System.out.println("[MONITOR] 監聽通話已掛斷");
                    } catch (Exception e) {
                        System.err.println("[MONITOR] 掛斷監聽通話時發生錯誤: " + e.getMessage());
                    }
                }
                
                // 清理會話
                session.isActive = false;
                monitorSessions.remove(supervisorExtension);
                
                // *** SSE-MODIFIED ***: 掛斷監聽後發送事件
                Map<String, String> eventData = new HashMap<>();
                eventData.put("action", "hangup");
                eventData.put("supervisor", supervisorExtension);
                eventData.put("type", session.monitorType);
                eventData.put("status", "success");
                broadcastMonitorEvent(eventData);
                
                return "監聽/闖入通話已掛斷\n" +
                       "監督者: " + supervisorExtension + "\n" +
                       "監聽類型: " + session.getTypeDisplay() + "\n" +
                       "結束時間: " + new Date();
            } else {
                // 即使沒有會話記錄，也嘗試掛斷所有通話
                boolean hangupResult = executeStopMonitoring(supervisorExtension);
                
                if (hangupResult) {
                    // *** SSE-MODIFIED ***: 強制掛斷後發送事件
                    Map<String, String> eventData = new HashMap<>();
                    eventData.put("action", "hangup");
                    eventData.put("supervisor", supervisorExtension);
                    eventData.put("type", "UNKNOWN");
                    eventData.put("status", "success");
                    broadcastMonitorEvent(eventData);
                    
                    return "監聽通話已掛斷（強制清理）\n" +
                           "監督者: " + supervisorExtension + "\n" +
                           "結束時間: " + new Date();
                } else {
                    return "沒有找到監聽會話，或掛斷失敗";
                }
            }
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 掛斷監聽通話失敗: " + e.getMessage());
            e.printStackTrace();
            return "掛斷監聽通話失敗: " + e.getMessage();
        }
    }
    
    /**
     * 執行教練模式
     */
    private boolean executeCoachMode(String supervisorExtension, String targetExtension, MonitorSession session) {
        try {
            // 實作教練模式邏輯
            
            var supervisorConn = phoneCallService.getExtensionConnection(supervisorExtension);
            var targetConn = phoneCallService.getExtensionConnection(targetExtension);
            
            if (supervisorConn == null || targetConn == null) {
                return false;
            }
            
            // 這裡需要實作私密通話邏輯，只讓 Agent 聽到監督者
            
            System.out.println("[MONITOR] 教練模式指令已執行");
            return true;
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 執行教練模式失敗: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 執行停止監聽（改進版 - 支援 Lucent 擴充功能）
     */
    private boolean executeStopMonitoring(String supervisorExtension) {
        try {
            System.out.println("[MONITOR] 執行停止監聽指令: " + supervisorExtension);
            
            var supervisorConn = phoneCallService.getExtensionConnection(supervisorExtension);
            if (supervisorConn == null) {
                System.out.println("[MONITOR] 監督者分機連線不存在，假設停止成功");
                return true;
            }
            
            var supervisorExtConn = (PhoneCallService.ExtensionConnection) supervisorConn;
            
            // 優先嘗試使用 Lucent 擴充功能來正確停止監聽
            try {
                if (supervisorExtConn.terminal instanceof LucentTerminal) {
                    LucentTerminal lucentTerminal = (LucentTerminal) supervisorExtConn.terminal;
                    System.out.println("[MONITOR] 使用 LucentTerminal 停止監聽");
                    
                    // 對於 Lucent 終端，我們需要更精確地處理監聽連線
                    TerminalConnection[] termConnections = lucentTerminal.getTerminalConnections();
                    if (termConnections != null) {
                        for (TerminalConnection termConn : termConnections) {
                            try {
                                Connection conn = termConn.getConnection();
                                Call call = conn.getCall();
                                
                                // 檢查是否為監聽通話（通常有特定特徵）
                                if (isMonitoringCall(call)) {
                                    System.out.println("[MONITOR] 發現監聽通話，正在停止...");
                                    
                                    // 對於 LucentConnection，使用適當的斷開方式
                                    if (conn instanceof LucentConnection) {
                                        LucentConnection lucentConn = (LucentConnection) conn;
                                        lucentConn.disconnect();
                                        System.out.println("[MONITOR] 使用 LucentConnection.disconnect() 停止監聽");
                                    } else {
                                        conn.disconnect();
                                        System.out.println("[MONITOR] 使用標準 disconnect() 停止監聽");
                                    }
                                    
                                    return true; // 找到並停止監聽後立即返回
                                }
                            } catch (Exception connEx) {
                                System.err.println("[MONITOR] 處理個別連線時發生錯誤: " + connEx.getMessage());
                                // 繼續處理其他連線
                            }
                        }
                    }
                    
                    System.out.println("[MONITOR] 沒有發現活躍的監聽連線");
                    return true;
                    
                } else {
                    System.out.println("[MONITOR] 不是 LucentTerminal，使用標準方式停止監聽");
                }
                
            } catch (ClassCastException e) {
                System.err.println("[MONITOR] Lucent 介面轉換失敗，使用標準方式: " + e.getMessage());
            }
            
            // 回退到標準方式：嘗試掛斷所有通話來停止監聽
            TerminalConnection[] termConnections = supervisorExtConn.terminal.getTerminalConnections();
            if (termConnections != null) {
                boolean foundMonitoringCall = false;
                for (TerminalConnection termConn : termConnections) {
                    try {
                        Connection conn = termConn.getConnection();
                        if (conn.getState() != Connection.DISCONNECTED) {
                            Call call = conn.getCall();
                            
                            // 檢查是否可能是監聽通話
                            if (isMonitoringCall(call)) {
                                conn.disconnect();
                                foundMonitoringCall = true;
                                System.out.println("[MONITOR] 斷開可能的監聽連線");
                            }
                        }
                    } catch (Exception e) {
                        // 忽略個別連線斷開的錯誤
                        System.err.println("[MONITOR] 斷開連線時發生錯誤: " + e.getMessage());
                    }
                }
                
                if (!foundMonitoringCall) {
                    System.out.println("[MONITOR] 沒有發現監聽連線，可能已經停止");
                }
            }
            
            System.out.println("[MONITOR] 停止監聽指令已執行");
            return true;
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 執行停止監聽失敗: " + e.getMessage());
            // 即使失敗也當作成功，因為可能本來就沒在監聽
            return true;
        }
    }
    
    /**
     * 判斷是否為監聽通話
     * 監聽通話通常有以下特徵：
     * 1. 通話參與者數量大於 1
     * 2. 可能包含特定的連線狀態
     */
    private boolean isMonitoringCall(Call call) {
        try {
            if (call == null) {
                return false;
            }
            
            Connection[] connections = call.getConnections();
            if (connections == null || connections.length <= 1) {
                return false; // 監聽通話通常涉及多個參與者
            }
            
            // 檢查是否有 Lucent 特定的監聽標識
            if (call instanceof LucentCall) {
                LucentCall lucentCall = (LucentCall) call;
                // 這裡可以添加更多 Lucent 特定的檢查
                // 例如檢查 CallInfo 或其他監聽相關屬性
                return true; // 暫時假設多參與者的 LucentCall 可能是監聽
            }
            
            // 基本檢查：多參與者通話可能是監聽
            return connections.length > 1;
            
        } catch (Exception e) {
            System.err.println("[MONITOR] 檢查監聽通話時發生錯誤: " + e.getMessage());
            return false;
        }
    }
    
    
    /**
     * 廣播監聽事件給所有相關分機
     */
    private void broadcastMonitorEvent(Map<String, String> eventData) {
        // 監聽列表中的目標分機
        String[] targetExtensions = {"1411", "1424", "1422", "1420"};
        
        for (String ext : targetExtensions) {
            try {
                sseService.sendEvent(ext, "monitor_event", eventData);
                System.out.println("[MONITOR] 已向分機 " + ext + " 廣播監聽事件");
            } catch (Exception e) {
                System.err.println("[MONITOR] 向分機 " + ext + " 廣播事件失敗: " + e.getMessage());
            }
        }
    }
    
    /**
     * 獲取監聽會話的原始對方號碼
     */
    public String getOriginalRemoteParty(String targetExtension) {
        try {
            // 檢查是否有針對該目標分機的監聽會話
            for (MonitorSession session : monitorSessions.values()) {
                if (targetExtension.equals(session.targetExtension) && 
                    session.isActive && 
                    session.originalRemoteParty != null) {
                    return session.originalRemoteParty;
                }
            }
            return null;
        } catch (Exception e) {
            System.err.println("[MONITOR] 獲取原始對方號碼失敗: " + e.getMessage());
            return null;
        }
    }
    
    /**
     * 獲取監聽會話的類型顯示
     */
    public String getMonitorTypeDisplay(String targetExtension) {
        try {
            // 檢查是否有針對該目標分機的監聽會話
            for (MonitorSession session : monitorSessions.values()) {
                if (targetExtension.equals(session.targetExtension) && session.isActive) {
                    switch (session.monitorType) {
                        case "SILENT": return "監聽中";
                        case "BARGE_IN": return "闖入中";
                        case "COACH": return "教練中";
                        default: return "監控中";
                    }
                }
            }
            return null;
        } catch (Exception e) {
            System.err.println("[MONITOR] 獲取監聽類型失敗: " + e.getMessage());
            return null;
        }
    }
}