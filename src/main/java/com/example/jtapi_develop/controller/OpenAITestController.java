package com.example.jtapi_develop.controller;

import com.example.jtapi_develop.DmccRecordingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/openai-test")
public class OpenAITestController {

    @Autowired
    private DmccRecordingService dmccRecordingService;

    @GetMapping("/restart-dmcc")
    public String restartDmcc(@RequestParam(defaultValue = "1420") String extension) {
        System.out.println("\n=== [測試] 重新啟動 DMCC 錄音 ===");

        // 先停止
        dmccRecordingService.stopRecording(extension);

        // 等待 2 秒
        try {
            Thread.sleep(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        // 重新啟動
        boolean started = dmccRecordingService.startRecording(extension, "1234");

        if (started) {
            return "✅ DMCC 錄音已重新啟動！請檢查 console 日誌看看是否有 OpenAI 參數輸出。";
        } else {
            return "❌ DMCC 錄音重新啟動失敗！請檢查 console 日誌。";
        }
    }

    @GetMapping("/test-summary")
    public String testSummary(
            @RequestParam(defaultValue = "recording/txt/1420_251017_164930_7144.txt") String filePath,
            @RequestParam(defaultValue = "1420") String extension) {
        // 設定系統屬性 (模擬外部進程)
        System.setProperty("OPENAI_API_KEY", "e41c6763d4e84e3ab6c6fa7e370ea332");
        System.setProperty("openai.enabled", "true");
        System.setProperty("openai.model.name", "gpt-4");
        System.setProperty("openai.api.endpoint", "https://nse-ce.openai.azure.com");
        System.setProperty("openai.api.version", "2023-07-01-preview");

        System.out.println("=== [測試] 開始呼叫 OpenAISummaryHelper ===");
        System.out.println("[測試] 目標檔案: " + filePath);
        System.out.println("[測試] 分機號碼: " + extension);

        try {
            com.example.jtapi_develop.media.OpenAISummaryHelper.generateSummaryIfEnabled(filePath, extension);
            return "測試完成！請檢查 console 日誌和 recording/txt/ 目錄，摘要應該已推送到前端";
        } catch (Exception e) {
            e.printStackTrace();
            return "測試失敗: " + e.getMessage();
        }
    }
}
