package com.example.jtapi_develop;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Map;
import java.util.HashMap;

@Component
public class CSTALogMonitor {
    
    private static CSTALogMonitor instance;
    private RestTemplate restTemplate = new RestTemplate();
    
    @Autowired
    private SseService sseService;
    
    static {
        // 攔截System.out來檢測CSTA事件日誌
        PrintStream originalOut = System.out;
        System.setOut(new PrintStream(originalOut) {
            @Override
            public void println(String line) {
                originalOut.println(line); // 正常輸出日誌
                
                // 檢測CSTA事件並自動調用API
                if (line != null && instance != null) {
                    if (line.contains("CSTAEvent[CSTAHeldEvent]")) {
                        originalOut.println("🔥🔥🔥 [直接SSE推送] 檢測到CSTAHeldEvent，推送給所有活躍分機!");
                        instance.directPushHoldEventToAll();
                    } else if (line.contains("CSTAEvent[CSTARetrievedEvent]")) {
                        originalOut.println("🔥🔥🔥 [直接SSE推送] 檢測到CSTARetrievedEvent，推送給所有活躍分機!");
                        instance.directPushUnholdEventToAll();
                    }
                }
            }
        });
    }
    
    @jakarta.annotation.PostConstruct
    public void init() {
        instance = this;
        System.out.println("🎯 [CSTALogMonitor] 日誌監聽器已啟動，準備自動檢測CSTA事件");
    }
    
    private String extractExtensionFromLog() {
        // 簡單方法：假設是1420（您測試的分機）
        // 更完整的實現需要解析CSTA事件內容
        return "1420";
    }
    
    // 推送 Hold 事件到所有活躍分機
    private void directPushHoldEventToAll() {
        try {
            if (sseService != null) {
                // 獲取所有活躍的 SSE 連接
                String[] activeExtensions = sseService.getActiveExtensions();
                
                for (String extension : activeExtensions) {
                    Map<String, String> eventData = new HashMap<>();
                    eventData.put("extension", extension);
                    eventData.put("eventType", "HELD");
                    eventData.put("message", "CSTA直接Hold檢測");
                    eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));
                    
                    sseService.sendEvent(extension, "phone_event", eventData);
                    System.out.println("🔥🔥🔥 [直接SSE推送] HELD事件已推送到分機 " + extension);
                }
                
                if (activeExtensions.length == 0) {
                    System.out.println("🔥🔥🔥 [直接SSE推送] 沒有活躍的SSE連接");
                }
            } else {
                System.err.println("🔥🔥🔥 [直接SSE推送] SseService 為 null");
            }
        } catch (Exception e) {
            System.err.println("🔥🔥🔥 [直接SSE推送] Hold事件推送失敗: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    // 推送 Unhold 事件到所有活躍分機
    private void directPushUnholdEventToAll() {
        try {
            if (sseService != null) {
                // 獲取所有活躍的 SSE 連接
                String[] activeExtensions = sseService.getActiveExtensions();
                
                for (String extension : activeExtensions) {
                    Map<String, String> eventData = new HashMap<>();
                    eventData.put("extension", extension);
                    eventData.put("eventType", "ACTIVE");
                    eventData.put("message", "CSTA直接Unhold檢測");
                    eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));
                    
                    sseService.sendEvent(extension, "phone_event", eventData);
                    System.out.println("🔥🔥🔥 [直接SSE推送] ACTIVE事件已推送到分機 " + extension);
                }
                
                if (activeExtensions.length == 0) {
                    System.out.println("🔥🔥🔥 [直接SSE推送] 沒有活躍的SSE連接");
                }
            } else {
                System.err.println("🔥🔥🔥 [直接SSE推送] SseService 為 null");
            }
        } catch (Exception e) {
            System.err.println("🔥🔥🔥 [直接SSE推送] Unhold事件推送失敗: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    // 提供手動觸發方法
    public void triggerHoldDetection() {
        System.out.println("[CSTA_LOG_MONITOR] 手動觸發Hold檢測");
        PhoneCallService.autoDetectCSTAHoldEvent();
    }
    
    public void triggerUnholdDetection() {
        System.out.println("[CSTA_LOG_MONITOR] 手動觸發Unhold檢測");
        PhoneCallService.autoDetectCSTAUnholdEvent();
    }
}