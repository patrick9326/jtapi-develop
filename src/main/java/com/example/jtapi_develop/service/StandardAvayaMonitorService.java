package com.example.jtapi_develop.service;

import javax.telephony.*;
import javax.telephony.events.*;
import com.avaya.jtapi.tsapi.adapters.CallListenerAdapter;
import com.avaya.jtapi.tsapi.adapters.ProviderListenerAdapter;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import com.example.jtapi_develop.SseService;
import com.example.jtapi_develop.repository.MonitorPermissionRepository;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.Date;
import javax.annotation.PreDestroy;

/**
 * 標準 Avaya JTAPI 監聽服務
 * 
 * 遵循 Avaya JTAPI 開發指南的標準實作：
 * 1. 使用單一 Provider 管理所有連線
 * 2. 實作標準事件監聽器 (ProviderListener, CallListener)
 * 3. 正確的生命週期管理
 * 4. 事件驅動的監聽機制
 */
@Service
public class StandardAvayaMonitorService {
    
    // ===== 配置參數 =====
    @Value("${avaya.aes.server:192.168.1.100}")
    private String aesServer;
    
    @Value("${avaya.cti.user:ctiuser}")
    private String ctiUser;
    
    @Value("${avaya.cti.password:Avaya123!}")
    private String ctiPassword;
    
    // ===== 依賴注入 =====
    @Autowired
    @Lazy
    private SseService sseService;
    
    @Autowired
    private MonitorPermissionRepository monitorPermissionRepository;
    
    // ===== 核心 JTAPI 物件 =====
    private JtapiPeer peer;
    private Provider provider;
    private boolean isProviderReady = false;
    
    // ===== 監聽管理 =====
    private final Map<String, Address> monitoredAddresses = new ConcurrentHashMap<>();
    private final Map<String, CallListenerImpl> addressCallListeners = new ConcurrentHashMap<>();
    private final Set<String> activeMonitorSessions = new ConcurrentSkipListSet<>();
    
    // ===== 監聽會話資訊 =====
    public static class MonitorSession {
        public String supervisorExtension;
        public String targetExtension;
        public String sessionType; // "SILENT", "BARGE_IN", "COACH"
        public Call monitorCall;
        public long startTime;
        public boolean isActive;
        
        public MonitorSession(String supervisor, String target, String type) {
            this.supervisorExtension = supervisor;
            this.targetExtension = target;
            this.sessionType = type;
            this.startTime = System.currentTimeMillis();
            this.isActive = false;
        }
    }
    
    private final Map<String, MonitorSession> monitorSessions = new ConcurrentHashMap<>();
    
    /**
     * 初始化 JTAPI 監聽服務
     * 
     * @return 初始化結果
     */
    public CompletableFuture<String> initializeMonitorService() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                System.out.println("[STANDARD_MONITOR] 🚀 開始初始化標準 Avaya JTAPI 監聽服務...");
                
                // 步驟 1: 取得 JtapiPeer
                System.out.println("[STANDARD_MONITOR] 步驟 1: 取得 JtapiPeer...");
                peer = JtapiPeerFactory.getJtapiPeer(null);
                System.out.println("[STANDARD_MONITOR] ✅ JtapiPeer 取得成功");
                
                // 步驟 2: 建立 Provider 連線字串
                String providerString = String.format("AVAYA#CSTA#%s;login=%s;passwd=%s", 
                    aesServer, ctiUser, ctiPassword);
                
                System.out.println("[STANDARD_MONITOR] 步驟 2: 建立 Provider 連線...");
                System.out.println("[STANDARD_MONITOR] 連線字串: " + providerString.replaceAll("passwd=[^;]*", "passwd=***"));
                
                // 步驟 3: 取得 Provider (非同步操作)
                provider = peer.getProvider(providerString);
                
                // 步驟 4: 註冊 Provider 狀態監聽器
                System.out.println("[STANDARD_MONITOR] 步驟 3: 註冊 Provider 狀態監聽器...");
                provider.addProviderListener(new ProviderListenerImpl());
                
                System.out.println("[STANDARD_MONITOR] ✅ 標準監聽服務初始化完成，等待 Provider 連線...");
                return "標準 Avaya JTAPI 監聽服務初始化成功，等待連線建立";
                
            } catch (Exception e) {
                System.err.println("[STANDARD_MONITOR] ❌ 初始化失敗: " + e.getMessage());
                e.printStackTrace();
                return "初始化失敗: " + e.getMessage();
            }
        });
    }
    
    /**
     * Provider 狀態監聽器
     * 
     * 繼承自 ProviderListenerAdapter，只需實作需要的事件方法
     */
    private class ProviderListenerImpl extends ProviderListenerAdapter {
        
        @Override
        public void providerInService(ProviderEvent event) {
            System.out.println("[STANDARD_MONITOR] 🟢 Provider 已連線成功 (In Service)");
            isProviderReady = true;
            
            try {
                // 連線成功後，可以開始註冊需要監聽的分機
                System.out.println("[STANDARD_MONITOR] Provider 已就緒，可以開始監聽作業");
                
                // 廣播 Provider 就緒事件
                broadcastProviderStatus("connected", "Provider 連線成功，監聽服務已就緒");
                
            } catch (Exception e) {
                System.err.println("[STANDARD_MONITOR] Provider 就緒後處理失敗: " + e.getMessage());
                e.printStackTrace();
            }
        }
        
        @Override
        public void providerOutOfService(ProviderEvent event) {
            System.err.println("[STANDARD_MONITOR] 🔴 Provider 連線中斷 (Out of Service)");
            isProviderReady = false;
            
            // 清理所有監聽會話
            cleanupAllMonitorSessions();
            
            // 廣播連線中斷事件
            broadcastProviderStatus("disconnected", "Provider 連線中斷，監聽服務暫停");
            
            // 這裡可以實作重連邏輯
            scheduleReconnect();
        }
        
        @Override
        public void providerShutdown(ProviderEvent event) {
            System.out.println("[STANDARD_MONITOR] 📴 Provider 正在關閉");
            isProviderReady = false;
            cleanupAllMonitorSessions();
        }
    }
    
    /**
     * 通話事件監聽器
     * 
     * 繼承自 CallListenerAdapter，只需實作需要的事件方法
     */
    private class CallListenerImpl extends CallListenerAdapter {
        
        private final String extensionNumber;
        
        public CallListenerImpl(String extension) {
            this.extensionNumber = extension;
        }
        
        @Override
        public void callActive(CallEvent event) {
            Call call = event.getCall();
            System.out.println(String.format("[STANDARD_MONITOR] 📞 分機 %s 通話接通 (Call Active) - Call ID: %s", 
                extensionNumber, call));
            
            // 廣播通話狀態變化
            broadcastCallStatusChange(extensionNumber, "active", call);
        }
        
        @Override
        public void callInvalid(CallEvent event) {
            Call call = event.getCall();
            System.out.println(String.format("[STANDARD_MONITOR] 📵 分機 %s 通話結束 (Call Invalid) - Call ID: %s", 
                extensionNumber, call));
            
            // 檢查是否有相關的監聽會話需要清理
            cleanupMonitorSessionsForCall(call);
            
            // 廣播通話狀態變化
            broadcastCallStatusChange(extensionNumber, "ended", call);
        }
        
        @Override
        public void terminalConnectionRinging(TerminalConnectionEvent event) {
            System.out.println(String.format("[STANDARD_MONITOR] 📳 分機 %s 電話響鈴 - Terminal: %s", 
                extensionNumber, event.getTerminalConnection().getTerminal().getName()));
            
            // 廣播響鈴事件
            broadcastCallStatusChange(extensionNumber, "ringing", event.getCall());
        }
        
        @Override
        public void terminalConnectionActive(TerminalConnectionEvent event) {
            System.out.println(String.format("[STANDARD_MONITOR] 🟢 分機 %s 連線啟用 - Terminal: %s", 
                extensionNumber, event.getTerminalConnection().getTerminal().getName()));
            
            // 廣播連線啟用事件
            broadcastCallStatusChange(extensionNumber, "connected", event.getCall());
        }
        
        @Override
        public void terminalConnectionDropped(TerminalConnectionEvent event) {
            System.out.println(String.format("[STANDARD_MONITOR] 🔴 分機 %s 連線中斷 - Terminal: %s", 
                extensionNumber, event.getTerminalConnection().getTerminal().getName()));
            
            // 廣播連線中斷事件
            broadcastCallStatusChange(extensionNumber, "disconnected", event.getCall());
        }
    }
    
    /**
     * 開始監聽指定分機
     * 
     * @param extensionNumber 要監聽的分機號碼
     * @return 監聽結果
     */
    public String startMonitoringExtension(String extensionNumber) {
        try {
            if (!isProviderReady) {
                return "錯誤: Provider 尚未就緒，無法開始監聽";
            }
            
            if (monitoredAddresses.containsKey(extensionNumber)) {
                return "分機 " + extensionNumber + " 已在監聽中";
            }
            
            System.out.println("[STANDARD_MONITOR] 🎯 開始監聽分機: " + extensionNumber);
            
            // 取得要監聽的 Address
            Address address = provider.getAddress(extensionNumber);
            
            // 建立並註冊 CallListener
            CallListenerImpl callListener = new CallListenerImpl(extensionNumber);
            address.addCallListener(callListener);
            
            // 儲存監聽資訊
            monitoredAddresses.put(extensionNumber, address);
            addressCallListeners.put(extensionNumber, callListener);
            
            System.out.println("[STANDARD_MONITOR] ✅ 分機 " + extensionNumber + " 監聽啟動成功");
            
            return String.format("分機 %s 監聽已啟動\n開始時間: %s\n監聽狀態: 正在監聽通話事件", 
                extensionNumber, new Date());
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 監聽分機失敗: " + e.getMessage());
            e.printStackTrace();
            return "監聽分機失敗: " + e.getMessage();
        }
    }
    
    /**
     * 停止監聽指定分機
     * 
     * @param extensionNumber 要停止監聽的分機號碼
     * @return 停止結果
     */
    public String stopMonitoringExtension(String extensionNumber) {
        try {
            Address address = monitoredAddresses.get(extensionNumber);
            CallListenerImpl callListener = addressCallListeners.get(extensionNumber);
            
            if (address == null || callListener == null) {
                return "分機 " + extensionNumber + " 未在監聽中";
            }
            
            System.out.println("[STANDARD_MONITOR] 🛑 停止監聽分機: " + extensionNumber);
            
            // 移除 CallListener
            address.removeCallListener(callListener);
            
            // 清理記錄
            monitoredAddresses.remove(extensionNumber);
            addressCallListeners.remove(extensionNumber);
            
            System.out.println("[STANDARD_MONITOR] ✅ 分機 " + extensionNumber + " 監聽已停止");
            
            return String.format("分機 %s 監聽已停止\n停止時間: %s", extensionNumber, new Date());
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 停止監聽失敗: " + e.getMessage());
            e.printStackTrace();
            return "停止監聽失敗: " + e.getMessage();
        }
    }
    
    /**
     * 根據監督者權限開始監聽
     * 
     * @param supervisorId 監督者ID
     * @return 監聽結果
     */
    public String startMonitoringBySupervisor(String supervisorId) {
        try {
            if (!isProviderReady) {
                return "錯誤: Provider 尚未就緒，無法開始監聽";
            }
            
            System.out.println("[STANDARD_MONITOR] 🎯 根據監督者權限開始監聽: " + supervisorId);
            
            // 從資料庫取得該監督者可監聽的分機列表
            List<String> targetExtensions = monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
            
            if (targetExtensions.isEmpty()) {
                return "監督者 " + supervisorId + " 沒有監聽權限";
            }
            
            System.out.println("[STANDARD_MONITOR] 找到 " + targetExtensions.size() + " 個可監聽的分機: " + targetExtensions);
            
            int successCount = 0;
            StringBuilder result = new StringBuilder();
            result.append("監督者 ").append(supervisorId).append(" 的監聽啟動結果:\n");
            
            for (String extension : targetExtensions) {
                try {
                    // 檢查是否已在監聽
                    if (monitoredAddresses.containsKey(extension)) {
                        result.append("- ").append(extension).append(": 已在監聽中\n");
                        successCount++;
                        continue;
                    }
                    
                    // 開始監聽該分機
                    String extensionResult = startMonitoringExtension(extension);
                    if (!extensionResult.startsWith("錯誤") && !extensionResult.contains("失敗")) {
                        result.append("- ").append(extension).append(": 監聽啟動成功\n");
                        successCount++;
                    } else {
                        result.append("- ").append(extension).append(": 監聽啟動失敗\n");
                    }
                    
                } catch (Exception e) {
                    result.append("- ").append(extension).append(": 監聽失敗 - ").append(e.getMessage()).append("\n");
                }
            }
            
            result.append("\n總結: 成功監聽 ").append(successCount).append("/").append(targetExtensions.size()).append(" 個分機\n");
            result.append("啟動時間: ").append(new Date());
            
            // 廣播監督者監聽啟動事件
            broadcastSupervisorEvent(supervisorId, "supervisor_monitoring_started", 
                "成功監聽 " + successCount + "/" + targetExtensions.size() + " 個分機");
            
            return result.toString();
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 根據監督者權限監聽失敗: " + e.getMessage());
            e.printStackTrace();
            return "根據監督者權限監聽失敗: " + e.getMessage();
        }
    }
    
    /**
     * 停止監督者的所有監聽
     * 
     * @param supervisorId 監督者ID
     * @return 停止結果
     */
    public String stopMonitoringBySupervisor(String supervisorId) {
        try {
            System.out.println("[STANDARD_MONITOR] 🛑 停止監督者的所有監聽: " + supervisorId);
            
            // 從資料庫取得該監督者可監聽的分機列表
            List<String> targetExtensions = monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
            
            if (targetExtensions.isEmpty()) {
                return "監督者 " + supervisorId + " 沒有監聽權限";
            }
            
            int stoppedCount = 0;
            StringBuilder result = new StringBuilder();
            result.append("監督者 ").append(supervisorId).append(" 的監聽停止結果:\n");
            
            for (String extension : targetExtensions) {
                try {
                    if (!monitoredAddresses.containsKey(extension)) {
                        result.append("- ").append(extension).append(": 未在監聽中\n");
                        continue;
                    }
                    
                    String extensionResult = stopMonitoringExtension(extension);
                    if (!extensionResult.contains("失敗")) {
                        result.append("- ").append(extension).append(": 監聽已停止\n");
                        stoppedCount++;
                    } else {
                        result.append("- ").append(extension).append(": 停止失敗\n");
                    }
                    
                } catch (Exception e) {
                    result.append("- ").append(extension).append(": 停止失敗 - ").append(e.getMessage()).append("\n");
                }
            }
            
            result.append("\n總結: 成功停止 ").append(stoppedCount).append("/").append(targetExtensions.size()).append(" 個分機監聽\n");
            result.append("停止時間: ").append(new Date());
            
            // 廣播監督者監聽停止事件
            broadcastSupervisorEvent(supervisorId, "supervisor_monitoring_stopped", 
                "成功停止 " + stoppedCount + "/" + targetExtensions.size() + " 個分機監聽");
            
            return result.toString();
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 停止監督者監聽失敗: " + e.getMessage());
            e.printStackTrace();
            return "停止監督者監聽失敗: " + e.getMessage();
        }
    }
    
    /**
     * 取得監督者的監聽狀態
     * 
     * @param supervisorId 監督者ID
     * @return 監聽狀態資訊
     */
    public Map<String, Object> getSupervisorMonitorStatus(String supervisorId) {
        Map<String, Object> status = new HashMap<>();
        
        try {
            // 取得該監督者的權限分機列表
            List<String> authorizedExtensions = monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
            
            // 檢查哪些分機正在被監聽
            List<String> monitoringExtensions = new java.util.ArrayList<>();
            List<String> notMonitoringExtensions = new java.util.ArrayList<>();
            
            for (String extension : authorizedExtensions) {
                if (monitoredAddresses.containsKey(extension)) {
                    monitoringExtensions.add(extension);
                } else {
                    notMonitoringExtensions.add(extension);
                }
            }
            
            status.put("success", true);
            status.put("supervisorId", supervisorId);
            status.put("providerReady", isProviderReady);
            status.put("authorizedExtensions", authorizedExtensions);
            status.put("authorizedCount", authorizedExtensions.size());
            status.put("monitoringExtensions", monitoringExtensions);
            status.put("monitoringCount", monitoringExtensions.size());
            status.put("notMonitoringExtensions", notMonitoringExtensions);
            status.put("notMonitoringCount", notMonitoringExtensions.size());
            status.put("timestamp", System.currentTimeMillis());
            
        } catch (Exception e) {
            status.put("success", false);
            status.put("error", e.getMessage());
            status.put("timestamp", System.currentTimeMillis());
        }
        
        return status;
    }
    
    /**
     * 取得服務狀態
     * 
     * @return 服務狀態資訊
     */
    public Map<String, Object> getServiceStatus() {
        Map<String, Object> status = new HashMap<>();
        status.put("providerReady", isProviderReady);
        status.put("monitoredExtensions", monitoredAddresses.keySet());
        status.put("activeMonitorSessions", activeMonitorSessions.size());
        status.put("timestamp", System.currentTimeMillis());
        
        if (provider != null) {
            try {
                status.put("providerState", provider.getState());
            } catch (Exception e) {
                status.put("providerState", "UNKNOWN");
            }
        }
        
        return status;
    }
    
    // ===== 輔助方法 =====
    
    /**
     * 廣播 Provider 狀態變化
     */
    private void broadcastProviderStatus(String status, String message) {
        try {
            Map<String, Object> eventData = new HashMap<>();
            eventData.put("type", "provider_status");
            eventData.put("status", status);
            eventData.put("message", message);
            eventData.put("timestamp", System.currentTimeMillis());
            
            // 使用 SSE 廣播事件
            if (sseService != null) {
                // 這裡需要根據您的 SSE 服務實作來調整廣播邏輯
                System.out.println("[STANDARD_MONITOR] 廣播 Provider 狀態: " + status);
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 廣播 Provider 狀態失敗: " + e.getMessage());
        }
    }
    
    /**
     * 廣播通話狀態變化
     */
    private void broadcastCallStatusChange(String extension, String status, Call call) {
        try {
            Map<String, Object> eventData = new HashMap<>();
            eventData.put("type", "call_status");
            eventData.put("extension", extension);
            eventData.put("status", status);
            eventData.put("callId", call != null ? call.toString() : "unknown");
            eventData.put("timestamp", System.currentTimeMillis());
            
            // 使用 SSE 廣播事件給有權限的監聽者
            if (sseService != null) {
                sseService.broadcastCallStatusChange(extension, eventData);
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 廣播通話狀態變化失敗: " + e.getMessage());
        }
    }
    
    /**
     * 廣播監督者事件
     */
    private void broadcastSupervisorEvent(String supervisorId, String eventType, String message) {
        try {
            Map<String, Object> eventData = new HashMap<>();
            eventData.put("type", "supervisor_event");
            eventData.put("supervisorId", supervisorId);
            eventData.put("eventType", eventType);
            eventData.put("message", message);
            eventData.put("timestamp", System.currentTimeMillis());
            
            // 廣播給監督者
            if (sseService != null) {
                sseService.sendEvent(supervisorId, "supervisor_monitoring", eventData);
                System.out.println(String.format("[STANDARD_MONITOR] 已廣播監督者事件: %s - %s", supervisorId, eventType));
            }
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 廣播監督者事件失敗: " + e.getMessage());
        }
    }
    
    /**
     * 清理特定通話的監聽會話
     */
    private void cleanupMonitorSessionsForCall(Call call) {
        try {
            // 實作清理邏輯
            System.out.println("[STANDARD_MONITOR] 清理通話相關的監聽會話: " + call);
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 清理監聽會話失敗: " + e.getMessage());
        }
    }
    
    /**
     * 清理所有監聽會話
     */
    private void cleanupAllMonitorSessions() {
        try {
            System.out.println("[STANDARD_MONITOR] 清理所有監聽會話...");
            monitorSessions.clear();
            activeMonitorSessions.clear();
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 清理所有監聽會話失敗: " + e.getMessage());
        }
    }
    
    /**
     * 排程重連
     */
    private void scheduleReconnect() {
        System.out.println("[STANDARD_MONITOR] 排程重連作業...");
        // 這裡可以實作重連邏輯
    }
    
    /**
     * 服務關閉時的清理作業
     */
    @PreDestroy
    public void cleanup() {
        try {
            System.out.println("[STANDARD_MONITOR] 🧹 執行服務清理作業...");
            
            // 停止所有監聽
            for (String extension : monitoredAddresses.keySet()) {
                stopMonitoringExtension(extension);
            }
            
            // 關閉 Provider
            if (provider != null) {
                provider.shutdown();
            }
            
            System.out.println("[STANDARD_MONITOR] ✅ 服務清理完成");
            
        } catch (Exception e) {
            System.err.println("[STANDARD_MONITOR] 服務清理失敗: " + e.getMessage());
        }
    }
}