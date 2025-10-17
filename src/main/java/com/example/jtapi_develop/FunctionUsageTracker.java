package com.example.jtapi_develop;

import org.springframework.stereotype.Service;
import java.io.FileWriter;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

/**
 * 功能使用追蹤器 - 記錄所有API和前端功能的使用情況
 */
@Service
public class FunctionUsageTracker {

    private static final String LOG_FILE_PATH = "function-usage-log.agentt";
    private final ConcurrentHashMap<String, AtomicLong> usageCount = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> lastUsedTime = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> functionDescriptions = new ConcurrentHashMap<>();

    public FunctionUsageTracker() {
        // 初始化功能描述
        initializeFunctionDescriptions();

        // 創建日志文件標頭
        try (FileWriter writer = new FileWriter(LOG_FILE_PATH, false)) {
            writer.write("=== 功能使用追蹤日志 ===\n");
            writer.write("開始時間: " + getCurrentTimestamp() + "\n");
            writer.write("格式: [時間] [類型] [功能名稱] - [描述]\n\n");
        } catch (IOException e) {
            System.err.println("無法創建功能使用日志文件: " + e.getMessage());
        }
    }

    private void initializeFunctionDescriptions() {
        // API 端點描述
        functionDescriptions.put("API:/api/unified-phone/login", "用戶登入系統");
        functionDescriptions.put("API:/api/unified-phone/events", "SSE事件訂閱");
        functionDescriptions.put("API:/api/unified-phone/dial", "撥號功能");
        functionDescriptions.put("API:/api/unified-phone/answer", "接聽電話");
        functionDescriptions.put("API:/api/unified-phone/hangup", "掛斷電話");
        functionDescriptions.put("API:/api/unified-phone/hold", "保持通話");
        functionDescriptions.put("API:/api/unified-phone/unhold", "取消保持");
        functionDescriptions.put("API:/api/unified-phone/transfer", "轉接電話");
        functionDescriptions.put("API:/api/unified-phone/conference", "會議通話");
        functionDescriptions.put("API:/api/unified-phone/status", "查看話機狀態");
        functionDescriptions.put("API:/api/unified-phone/clear-ghost-calls", "清除幽靈電話");
        functionDescriptions.put("API:/api/unified-phone/dial-on-line", "指定線路撥號");
        functionDescriptions.put("API:/api/unified-phone/hangup-line", "掛斷指定線路");
        functionDescriptions.put("API:/api/unified-phone/hold-line", "保持指定線路");
        functionDescriptions.put("API:/api/unified-phone/select-line-and-dial", "選擇線路撥號");
        functionDescriptions.put("API:/api/unified-phone/import-calls", "導入現有通話");
        functionDescriptions.put("API:/api/unified-phone/cleanup", "清理重複線路");
        functionDescriptions.put("API:/api/unified-phone/display", "顯示話機狀態");
        functionDescriptions.put("API:/api/unified-phone/debug-calls", "調試通話信息");

        // 前端功能描述
        functionDescriptions.put("FRONTEND:login", "前端登入操作");
        functionDescriptions.put("FRONTEND:dial", "前端撥號操作");
        functionDescriptions.put("FRONTEND:answer", "前端接聽操作");
        functionDescriptions.put("FRONTEND:hangup", "前端掛斷操作");
        functionDescriptions.put("FRONTEND:hold", "前端保持操作");
        functionDescriptions.put("FRONTEND:transfer", "前端轉接操作");
        functionDescriptions.put("FRONTEND:conference", "前端會議操作");
        functionDescriptions.put("FRONTEND:clearGhostCalls", "前端清除幽靈電話");
        functionDescriptions.put("FRONTEND:multilineDial", "前端多線撥號");
        functionDescriptions.put("FRONTEND:showMonitorPanel", "顯示監聽面板");
        functionDescriptions.put("FRONTEND:startMonitoring", "開始監聽");
        functionDescriptions.put("FRONTEND:stopMonitoring", "停止監聽");
        functionDescriptions.put("FRONTEND:refreshLines", "刷新線路狀態");
        functionDescriptions.put("FRONTEND:showUUIPopup", "顯示UUI彈窗");
        functionDescriptions.put("FRONTEND:hideUUIPopup", "隱藏UUI彈窗");
    }

    /**
     * 記錄API使用
     */
    public void trackApiUsage(String endpoint, String userInfo) {
        String functionKey = "API:" + endpoint;
        trackUsage(functionKey, "API", userInfo);
    }

    /**
     * 記錄前端功能使用
     */
    public void trackFrontendUsage(String functionName, String userInfo) {
        String functionKey = "FRONTEND:" + functionName;
        trackUsage(functionKey, "FRONTEND", userInfo);
    }

    private void trackUsage(String functionKey, String type, String userInfo) {
        // 更新使用次數
        usageCount.computeIfAbsent(functionKey, k -> new AtomicLong(0)).incrementAndGet();

        // 更新最後使用時間
        String timestamp = getCurrentTimestamp();
        lastUsedTime.put(functionKey, timestamp);

        // 寫入日志文件
        String description = functionDescriptions.getOrDefault(functionKey, "未知功能");
        String logEntry = String.format("[%s] [%s] [%s] - %s (%s)",
                timestamp, type, functionKey, description, userInfo);

        try (FileWriter writer = new FileWriter(LOG_FILE_PATH, true)) {
            writer.write(logEntry + "\n");
        } catch (IOException e) {
            System.err.println("無法寫入功能使用日志: " + e.getMessage());
        }

        System.out.println("📊 [USAGE_TRACKER] " + logEntry);
    }

    /**
     * 獲取使用統計報告
     */
    public String getUsageReport() {
        StringBuilder report = new StringBuilder();
        report.append("=== 功能使用統計報告 ===\n");
        report.append("報告生成時間: ").append(getCurrentTimestamp()).append("\n\n");

        // 按使用次數排序
        List<Map.Entry<String, AtomicLong>> sortedEntries = new ArrayList<>(usageCount.entrySet());
        sortedEntries.sort((e1, e2) -> e2.getValue().get() - e1.getValue().get() > 0 ? 1 : -1);

        report.append("🔥 使用次數排行榜:\n");
        for (Map.Entry<String, AtomicLong> entry : sortedEntries) {
            String functionKey = entry.getKey();
            long count = entry.getValue().get();
            String lastUsed = lastUsedTime.getOrDefault(functionKey, "未知");
            String description = functionDescriptions.getOrDefault(functionKey, "未知功能");

            report.append(String.format("  %s - %d次 (最後使用: %s) - %s\n",
                    functionKey, count, lastUsed, description));
        }

        // 詳細分類統計
        report.append("\n📈 詳細分類統計:\n");

        // API分類統計
        Map<String, Long> apiCategories = new HashMap<>();
        apiCategories.put("核心通話功能", 0L);
        apiCategories.put("進階功能", 0L);
        apiCategories.put("多線功能", 0L);
        apiCategories.put("診斷功能", 0L);
        apiCategories.put("測試功能", 0L);
        apiCategories.put("便利功能", 0L);
        apiCategories.put("SSE事件", 0L);

        // 統計API分類使用次數
        for (Map.Entry<String, AtomicLong> entry : usageCount.entrySet()) {
            String key = entry.getKey();
            long count = entry.getValue().get();
            String desc = functionDescriptions.getOrDefault(key, "");

            if (key.startsWith("API:")) {
                if (desc.contains("[多線功能]")) {
                    apiCategories.put("多線功能", apiCategories.get("多線功能") + count);
                } else if (desc.contains("[診斷功能]") || desc.contains("[調試功能]")) {
                    apiCategories.put("診斷功能", apiCategories.get("診斷功能") + count);
                } else if (desc.contains("[測試功能]") || desc.contains("[歷史遺骸]")) {
                    apiCategories.put("測試功能", apiCategories.get("測試功能") + count);
                } else if (desc.contains("[便利功能]")) {
                    apiCategories.put("便利功能", apiCategories.get("便利功能") + count);
                } else if (desc.contains("[SSE事件]") || key.contains("events") || key.contains("sse")) {
                    apiCategories.put("SSE事件", apiCategories.get("SSE事件") + count);
                } else if (key.contains("transfer") || key.contains("conference")) {
                    apiCategories.put("進階功能", apiCategories.get("進階功能") + count);
                } else {
                    apiCategories.put("核心通話功能", apiCategories.get("核心通話功能") + count);
                }
            }
        }

        // 顯示分類統計
        for (Map.Entry<String, Long> entry : apiCategories.entrySet()) {
            report.append(String.format("  📞 %s: %d次\n", entry.getKey(), entry.getValue()));
        }

        // 總體統計
        long apiUsage = usageCount.entrySet().stream()
                .filter(e -> e.getKey().startsWith("API:"))
                .mapToLong(e -> e.getValue().get())
                .sum();

        long frontendUsage = usageCount.entrySet().stream()
                .filter(e -> e.getKey().startsWith("FRONTEND:"))
                .mapToLong(e -> e.getValue().get())
                .sum();

        report.append("\n📊 總體統計:\n");
        report.append("  API調用總數: ").append(apiUsage).append("次\n");
        report.append("  前端操作總數: ").append(frontendUsage).append("次\n");
        report.append("  總使用次數: ").append(apiUsage + frontendUsage).append("次\n");

        return report.toString();
    }

    /**
     * 獲取未使用功能列表和清理建議
     */
    public String getUnusedFunctions() {
        StringBuilder report = new StringBuilder();
        report.append("=== 代碼清理建議報告 ===\n");
        report.append("分析時間: ").append(getCurrentTimestamp()).append("\n\n");

        // 分類未使用功能
        Map<String, List<String>> categories = new HashMap<>();
        categories.put("🔴 高風險歷史遺骸 (建議立即刪除)", new ArrayList<>());
        categories.put("🟡 低使用率功能 (建議評估刪除)", new ArrayList<>());
        categories.put("🟢 診斷測試功能 (可保留)", new ArrayList<>());
        categories.put("⚪ 未使用功能", new ArrayList<>());

        for (Map.Entry<String, String> entry : functionDescriptions.entrySet()) {
            String functionKey = entry.getKey();
            String description = entry.getValue();

            if (!usageCount.containsKey(functionKey)) {
                // 未使用功能分類
                if (description.contains("歷史遺骸") || description.contains("便利功能")) {
                    categories.get("🔴 高風險歷史遺骸 (建議立即刪除)").add(functionKey + " - " + description);
                } else if (description.contains("診斷功能") || description.contains("測試功能")) {
                    categories.get("🟢 診斷測試功能 (可保留)").add(functionKey + " - " + description);
                } else {
                    categories.get("⚪ 未使用功能").add(functionKey + " - " + description);
                }
            } else {
                // 檢查低使用率功能
                long count = usageCount.get(functionKey).get();
                if (count <= 2 && (description.contains("歷史遺骸") || description.contains("便利功能"))) {
                    categories.get("🟡 低使用率功能 (建議評估刪除)").add(functionKey + " - " + description + " (使用" + count + "次)");
                }
            }
        }

        // 輸出分類結果
        for (Map.Entry<String, List<String>> category : categories.entrySet()) {
            if (!category.getValue().isEmpty()) {
                report.append(category.getKey()).append(":\n");
                for (String item : category.getValue()) {
                    report.append("  ❌ ").append(item).append("\n");
                }
                report.append("\n");
            }
        }

        // 清理建議
        report.append("📋 清理建議:\n");
        report.append("1. 🔴 高風險歷史遺骸 - 這些功能從未被使用且可能是歷史包袱，建議立即刪除\n");
        report.append("2. 🟡 低使用率功能 - 這些功能使用率極低，建議評估業務需求後考慮刪除\n");
        report.append("3. 🟢 診斷測試功能 - 雖然未使用但可能在故障排除時有用，可以保留\n");
        report.append("4. ⚪ 未使用功能 - 需要進一步分析業務需求\n\n");

        report.append("⚠️ 删除建議:\n");
        report.append("- 優先刪除標記為 [歷史遺骸] 的API端點\n");
        report.append("- 刪除標記為 [便利功能] 且從未使用的組合操作\n");
        report.append("- 保留核心通話功能和診斷功能\n");

        return report.toString();
    }

    private String getCurrentTimestamp() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}