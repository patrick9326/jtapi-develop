package com.example.jtapi_develop.controller;

import com.example.jtapi_develop.service.OpenAIService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * OpenAI API 控制器 - 提供測試和手動生成摘要的 API
 */
@RestController
@RequestMapping("/api/openai")
@CrossOrigin(origins = "*")
public class OpenAIController {

    @Autowired
    private OpenAIService openaiService;

    /**
     * 測試 OpenAI API 連線
     *
     * GET /api/openai/test
     */
    @GetMapping("/test")
    public Map<String, Object> testConnection() {
        Map<String, Object> response = new HashMap<>();

        if (!openaiService.isEnabled()) {
            response.put("success", false);
            response.put("message", "OpenAI API 未啟用");
            response.put("hint", "請在 application.properties 設定 openai.enabled=true 並設定 OPENAI_API_KEY 環境變數");
            return response;
        }

        String testResult = openaiService.testConnection();
        response.put("success", testResult.contains("✅"));
        response.put("message", testResult);

        return response;
    }

    /**
     * 為指定的 txt 檔案生成摘要
     *
     * POST /api/openai/summarize?filePath=錄音檔路徑
     *
     * 範例: /api/openai/summarize?filePath=recording/txt/1420_251017_143025_6552.txt
     */
    @PostMapping("/summarize")
    public Map<String, Object> generateSummary(@RequestParam String filePath) {
        Map<String, Object> response = new HashMap<>();

        if (!openaiService.isEnabled()) {
            response.put("success", false);
            response.put("message", "OpenAI API 未啟用");
            return response;
        }

        // 檢查檔案是否存在
        File file = new File(filePath);
        if (!file.exists()) {
            response.put("success", false);
            response.put("message", "檔案不存在: " + filePath);
            return response;
        }

        try {
            String summary = openaiService.generateCallSummary(filePath);

            if (summary != null) {
                response.put("success", true);
                response.put("message", "摘要生成成功");
                response.put("summary", summary);
                response.put("summaryFile", filePath.replace(".txt", "_summary.txt"));
            } else {
                response.put("success", false);
                response.put("message", "摘要生成失敗");
            }
        } catch (Exception e) {
            response.put("success", false);
            response.put("message", "錯誤: " + e.getMessage());
        }

        return response;
    }

    /**
     * 檢查 OpenAI 服務狀態
     *
     * GET /api/openai/status
     */
    @GetMapping("/status")
    public Map<String, Object> getStatus() {
        Map<String, Object> response = new HashMap<>();
        response.put("enabled", openaiService.isEnabled());

        if (openaiService.isEnabled()) {
            response.put("message", "OpenAI API 服務運行中");
        } else {
            response.put("message", "OpenAI API 服務未啟用");
            response.put("hint", "請設定環境變數 OPENAI_API_KEY 或在 application.properties 中設定 openai.api.key");
        }

        return response;
    }
}
