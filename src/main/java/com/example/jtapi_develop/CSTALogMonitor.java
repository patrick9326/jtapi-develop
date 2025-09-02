package com.example.jtapi_develop;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

@Component
public class CSTALogMonitor {
    
    private static CSTALogMonitor instance;
    private RestTemplate restTemplate = new RestTemplate();
    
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
                        originalOut.println("🎯🎯🎯 [自動API調用] 檢測到CSTAHeldEvent，自動調用API!");
                        instance.autoCallHoldAPI();
                    } else if (line.contains("CSTAEvent[CSTARetrievedEvent]")) {
                        originalOut.println("🎯🎯🎯 [自動API調用] 檢測到CSTARetrievedEvent，自動調用API!");
                        instance.autoCallUnholdAPI();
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
    
    private void autoCallHoldAPI() {
        try {
            String url = "http://localhost:8080/api/unified-phone/auto-csta-hold";
            String response = restTemplate.getForObject(url, String.class);
            System.out.println("🎯🎯🎯 [自動API調用] Hold API調用成功: " + response);
        } catch (Exception e) {
            System.err.println("[自動API調用錯誤] Hold API調用失敗: " + e.getMessage());
        }
    }
    
    private void autoCallUnholdAPI() {
        try {
            String url = "http://localhost:8080/api/unified-phone/auto-csta-unhold";
            String response = restTemplate.getForObject(url, String.class);
            System.out.println("🎯🎯🎯 [自動API調用] Unhold API調用成功: " + response);
        } catch (Exception e) {
            System.err.println("[自動API調用錯誤] Unhold API調用失敗: " + e.getMessage());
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