package com.example.jtapi_develop.service;

import com.example.jtapi_develop.MonitorSetupController;
import com.example.jtapi_develop.UnifiedPhoneService;
import com.example.jtapi_develop.repository.MonitorPermissionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;

/**
 * 幽靈電話清理服務
 * SSE推播時清理監聽對象的幽靈電話，確保系統狀態正確
 */
@Service
public class GhostCallCleanupService {

    private static final Logger logger = LoggerFactory.getLogger(GhostCallCleanupService.class);

    @Autowired
    private MonitorSetupController monitorSetupController;
    
    @Autowired
    private MonitorPermissionRepository monitorPermissionRepository;
    
    @Autowired
    private UnifiedPhoneService unifiedPhoneService;

    /**
     * 當SSE推播時觸發幽靈電話清理
     */
    public void onSseBroadcast() {
        try {
            logger.debug("SSE推播觸發，檢測並清理幽靈電話...");
            
            Map<String, Object> cleanupResult = performGhostCallCleanup();
            
            if ((Boolean) cleanupResult.get("success")) {
                int totalGhostCalls = (Integer) cleanupResult.get("totalGhostCalls");
                int totalCleaned = (Integer) cleanupResult.get("totalCleaned");
                int totalChecked = (Integer) cleanupResult.get("totalChecked");
                
                if (totalGhostCalls > 0) {
                    logger.warn("🔥 SSE觸發清理完成: 檢查了 {} 個分機，發現並清理了 {} 個幽靈電話", totalChecked, totalCleaned);
                    
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> cleanupDetails = (List<Map<String, Object>>) cleanupResult.get("cleanupResults");
                    
                    for (Map<String, Object> detail : cleanupDetails) {
                        String extension = (String) detail.get("extension");
                        Boolean hadGhostCalls = (Boolean) detail.get("hadGhostCalls");
                        
                        if (hadGhostCalls != null && hadGhostCalls) {
                            @SuppressWarnings("unchecked")
                            List<String> ghostDetails = (List<String>) detail.get("ghostDetails");
                            logger.warn("清理分機 {} 幽靈電話: {}", extension, String.join(", ", ghostDetails));
                        }
                    }
                }
            }
            
        } catch (Exception e) {
            logger.error("SSE觸發幽靈電話清理發生錯誤", e);
        }
    }
    
    /**
     * 執行幽靈電話清理邏輯
     */
    private Map<String, Object> performGhostCallCleanup() {
        Map<String, Object> result = new HashMap<>();
        List<Map<String, Object>> cleanupResults = new ArrayList<>();
        int totalGhostCalls = 0;
        int totalCleaned = 0;
        int totalChecked = 0;
        
        try {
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
                        
                        logger.debug("🔥 SSE觸發清理 - 分機 {} 幽靈電話: {}", ext, String.join(", ", ghostDetails));
                        
                    } else {
                        // 沒有幽靈電話，記錄正常狀態
                        Map<String, Object> extResult = new HashMap<>();
                        extResult.put("extension", ext);
                        extResult.put("hadGhostCalls", false);
                        extResult.put("status", "正常");
                        extResult.put("timestamp", System.currentTimeMillis());
                        
                        cleanupResults.add(extResult);
                    }
                    
                    Thread.sleep(50); // 減少延遲
                    
                } catch (Exception e) {
                    Map<String, Object> extResult = new HashMap<>();
                    extResult.put("extension", ext);
                    extResult.put("hadGhostCalls", false);
                    extResult.put("cleaned", false);
                    extResult.put("error", e.getMessage());
                    extResult.put("timestamp", System.currentTimeMillis());
                    
                    cleanupResults.add(extResult);
                    logger.error("檢測/清理分機 {} 幽靈電話失敗: {}", ext, e.getMessage());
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
            result.put("timestamp", System.currentTimeMillis());
            
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "SSE觸發清理幽靈電話失敗: " + e.getMessage());
            result.put("totalChecked", totalChecked);
            result.put("totalGhostCalls", totalGhostCalls);
            result.put("totalCleaned", totalCleaned);
            result.put("cleanupResults", cleanupResults);
        }
        
        return result;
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

    // 每天凌晨 2 點執行深度清理（更徹底的清理）
    @Scheduled(cron = "0 0 2 * * ?")
    public void deepCleanupGhostCalls() {
        try {
            logger.info("開始深度幽靈電話清理...");
            
            // 執行更徹底的清理
            Map<String, Object> cleanupResult = performGhostCallCleanup();
            
            if ((Boolean) cleanupResult.get("success")) {
                int totalCleaned = (Integer) cleanupResult.get("totalCleaned");
                int totalChecked = (Integer) cleanupResult.get("totalChecked");
                
                logger.info("深度幽靈電話清理完成: 檢查了 {} 個分機，成功清理 {} 個", totalChecked, totalCleaned);
            } else {
                logger.error("深度清理幽靈電話失敗: {}", cleanupResult.get("message"));
            }
            
        } catch (Exception e) {
            logger.error("深度幽靈電話清理發生錯誤", e);
        }
    }
    
    /**
     * 手動觸發幽靈電話清理（供其他服務調用）
     */
    public Map<String, Object> triggerGhostCallCleanup() {
        logger.info("手動觸發幽靈電話清理");
        return performGhostCallCleanup();
    }
}