package com.example.jtapi_develop.controller;

import com.example.jtapi_develop.service.StandardAvayaMonitorService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.CompletableFuture;

/**
 * 標準 Avaya JTAPI 監聽服務 Controller
 * 
 * 提供標準的 REST API 來管理監聽服務：
 * - 初始化服務
 * - 開始/停止分機監聽
 * - 查詢服務狀態
 * - 管理監聽會話
 */
@RestController
@RequestMapping("/api/standard-monitor")
public class StandardMonitorController {
    
    @Autowired
    private StandardAvayaMonitorService standardMonitorService;
    
    /**
     * 初始化標準監聽服務
     * POST /api/standard-monitor/initialize
     */
    @PostMapping("/initialize")
    public ResponseEntity<Map<String, Object>> initializeService() {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到服務初始化請求");
            
            CompletableFuture<String> initResult = standardMonitorService.initializeMonitorService();
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "監聽服務初始化中...");
            response.put("details", "服務將在背景初始化，請稍後查詢狀態");
            response.put("timestamp", System.currentTimeMillis());
            
            // 非同步處理初始化結果
            initResult.thenAccept(result -> {
                System.out.println("[STANDARD_CONTROLLER] 初始化結果: " + result);
            }).exceptionally(throwable -> {
                System.err.println("[STANDARD_CONTROLLER] 初始化失敗: " + throwable.getMessage());
                return null;
            });
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 初始化請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "初始化請求失敗");
            response.put("error", e.getMessage());
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 開始監聽指定分機
     * POST /api/standard-monitor/start-extension?extension=1420
     */
    @PostMapping("/start-extension")
    public ResponseEntity<Map<String, Object>> startExtensionMonitoring(@RequestParam String extension) {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到開始監聽分機請求: " + extension);
            
            String result = standardMonitorService.startMonitoringExtension(extension);
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", !result.startsWith("錯誤") && !result.contains("失敗"));
            response.put("message", result);
            response.put("extension", extension);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 開始監聽請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "開始監聽請求失敗");
            response.put("error", e.getMessage());
            response.put("extension", extension);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 停止監聽指定分機
     * POST /api/standard-monitor/stop-extension?extension=1420
     */
    @PostMapping("/stop-extension")
    public ResponseEntity<Map<String, Object>> stopExtensionMonitoring(@RequestParam String extension) {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到停止監聽分機請求: " + extension);
            
            String result = standardMonitorService.stopMonitoringExtension(extension);
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", !result.contains("失敗"));
            response.put("message", result);
            response.put("extension", extension);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 停止監聽請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "停止監聽請求失敗");
            response.put("error", e.getMessage());
            response.put("extension", extension);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 查詢監聽服務狀態
     * GET /api/standard-monitor/status
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getServiceStatus() {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到服務狀態查詢請求");
            
            Map<String, Object> serviceStatus = standardMonitorService.getServiceStatus();
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "服務狀態查詢成功");
            response.putAll(serviceStatus);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 狀態查詢請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "狀態查詢失敗");
            response.put("error", e.getMessage());
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 批量開始監聽多個分機
     * POST /api/standard-monitor/start-extensions
     * Body: {"extensions": ["1420", "1421", "1422"]}
     */
    @PostMapping("/start-extensions")
    public ResponseEntity<Map<String, Object>> startMultipleExtensionsMonitoring(@RequestBody Map<String, Object> request) {
        try {
            @SuppressWarnings("unchecked")
            java.util.List<String> extensions = (java.util.List<String>) request.get("extensions");
            
            if (extensions == null || extensions.isEmpty()) {
                Map<String, Object> response = new HashMap<>();
                response.put("success", false);
                response.put("message", "沒有提供要監聽的分機列表");
                response.put("timestamp", System.currentTimeMillis());
                return ResponseEntity.badRequest().body(response);
            }
            
            System.out.println("[STANDARD_CONTROLLER] 收到批量監聽請求: " + extensions);
            
            Map<String, String> results = new HashMap<>();
            int successCount = 0;
            
            for (String extension : extensions) {
                try {
                    String result = standardMonitorService.startMonitoringExtension(extension);
                    results.put(extension, result);
                    if (!result.startsWith("錯誤") && !result.contains("失敗")) {
                        successCount++;
                    }
                } catch (Exception e) {
                    results.put(extension, "監聽失敗: " + e.getMessage());
                }
            }
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", successCount > 0);
            response.put("message", String.format("批量監聽完成，成功: %d, 總數: %d", successCount, extensions.size()));
            response.put("results", results);
            response.put("successCount", successCount);
            response.put("totalCount", extensions.size());
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 批量監聽請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "批量監聽請求失敗");
            response.put("error", e.getMessage());
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 批量停止監聽多個分機
     * POST /api/standard-monitor/stop-extensions
     * Body: {"extensions": ["1420", "1421", "1422"]}
     */
    @PostMapping("/stop-extensions")
    public ResponseEntity<Map<String, Object>> stopMultipleExtensionsMonitoring(@RequestBody Map<String, Object> request) {
        try {
            @SuppressWarnings("unchecked")
            java.util.List<String> extensions = (java.util.List<String>) request.get("extensions");
            
            if (extensions == null || extensions.isEmpty()) {
                Map<String, Object> response = new HashMap<>();
                response.put("success", false);
                response.put("message", "沒有提供要停止監聽的分機列表");
                response.put("timestamp", System.currentTimeMillis());
                return ResponseEntity.badRequest().body(response);
            }
            
            System.out.println("[STANDARD_CONTROLLER] 收到批量停止監聽請求: " + extensions);
            
            Map<String, String> results = new HashMap<>();
            int successCount = 0;
            
            for (String extension : extensions) {
                try {
                    String result = standardMonitorService.stopMonitoringExtension(extension);
                    results.put(extension, result);
                    if (!result.contains("失敗")) {
                        successCount++;
                    }
                } catch (Exception e) {
                    results.put(extension, "停止監聽失敗: " + e.getMessage());
                }
            }
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", successCount > 0);
            response.put("message", String.format("批量停止監聽完成，成功: %d, 總數: %d", successCount, extensions.size()));
            response.put("results", results);
            response.put("successCount", successCount);
            response.put("totalCount", extensions.size());
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 批量停止監聽請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "批量停止監聽請求失敗");
            response.put("error", e.getMessage());
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 停止所有監聽
     * POST /api/standard-monitor/stop-all
     */
    @PostMapping("/stop-all")
    public ResponseEntity<Map<String, Object>> stopAllMonitoring() {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到停止所有監聽請求");
            
            Map<String, Object> serviceStatus = standardMonitorService.getServiceStatus();
            @SuppressWarnings("unchecked")
            java.util.Set<String> monitoredExtensions = (java.util.Set<String>) serviceStatus.get("monitoredExtensions");
            
            Map<String, String> results = new HashMap<>();
            int successCount = 0;
            
            if (monitoredExtensions != null) {
                for (String extension : monitoredExtensions) {
                    try {
                        String result = standardMonitorService.stopMonitoringExtension(extension);
                        results.put(extension, result);
                        if (!result.contains("失敗")) {
                            successCount++;
                        }
                    } catch (Exception e) {
                        results.put(extension, "停止監聽失敗: " + e.getMessage());
                    }
                }
            }
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", String.format("停止所有監聽完成，成功停止: %d 個分機", successCount));
            response.put("results", results);
            response.put("successCount", successCount);
            response.put("totalCount", monitoredExtensions != null ? monitoredExtensions.size() : 0);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 停止所有監聽請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "停止所有監聽請求失敗");
            response.put("error", e.getMessage());
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 根據監督者權限開始監聽
     * POST /api/standard-monitor/start-by-supervisor?supervisorId=2420
     */
    @PostMapping("/start-by-supervisor")
    public ResponseEntity<Map<String, Object>> startMonitoringBySupervisor(@RequestParam String supervisorId) {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到監督者權限監聽請求: " + supervisorId);
            
            String result = standardMonitorService.startMonitoringBySupervisor(supervisorId);
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", !result.startsWith("錯誤") && !result.contains("失敗"));
            response.put("message", result);
            response.put("supervisorId", supervisorId);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 監督者權限監聽請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "監督者權限監聽請求失敗");
            response.put("error", e.getMessage());
            response.put("supervisorId", supervisorId);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 根據監督者權限停止監聽
     * POST /api/standard-monitor/stop-by-supervisor?supervisorId=2420
     */
    @PostMapping("/stop-by-supervisor")
    public ResponseEntity<Map<String, Object>> stopMonitoringBySupervisor(@RequestParam String supervisorId) {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到監督者權限停止監聽請求: " + supervisorId);
            
            String result = standardMonitorService.stopMonitoringBySupervisor(supervisorId);
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", !result.contains("失敗"));
            response.put("message", result);
            response.put("supervisorId", supervisorId);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 監督者權限停止監聽請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "監督者權限停止監聽請求失敗");
            response.put("error", e.getMessage());
            response.put("supervisorId", supervisorId);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 取得監督者的監聽狀態
     * GET /api/standard-monitor/supervisor-status?supervisorId=2420
     */
    @GetMapping("/supervisor-status")
    public ResponseEntity<Map<String, Object>> getSupervisorStatus(@RequestParam String supervisorId) {
        try {
            System.out.println("[STANDARD_CONTROLLER] 收到監督者狀態查詢請求: " + supervisorId);
            
            Map<String, Object> supervisorStatus = standardMonitorService.getSupervisorMonitorStatus(supervisorId);
            
            return ResponseEntity.ok(supervisorStatus);
            
        } catch (Exception e) {
            System.err.println("[STANDARD_CONTROLLER] 監督者狀態查詢請求處理失敗: " + e.getMessage());
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "監督者狀態查詢失敗");
            response.put("error", e.getMessage());
            response.put("supervisorId", supervisorId);
            response.put("timestamp", System.currentTimeMillis());
            
            return ResponseEntity.status(500).body(response);
        }
    }
    
    /**
     * 健康檢查端點
     * GET /api/standard-monitor/health
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> healthCheck() {
        Map<String, Object> health = new HashMap<>();
        health.put("service", "StandardAvayaMonitorService");
        health.put("status", "UP");
        health.put("timestamp", System.currentTimeMillis());
        
        try {
            Map<String, Object> serviceStatus = standardMonitorService.getServiceStatus();
            health.put("providerReady", serviceStatus.get("providerReady"));
            health.put("monitoredExtensionsCount", 
                serviceStatus.get("monitoredExtensions") != null ? 
                    ((java.util.Set<?>) serviceStatus.get("monitoredExtensions")).size() : 0);
        } catch (Exception e) {
            health.put("providerReady", false);
            health.put("monitoredExtensionsCount", 0);
            health.put("error", e.getMessage());
        }
        
        return ResponseEntity.ok(health);
    }
}