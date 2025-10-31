package com.example.jtapi_develop;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.concurrent.CompletableFuture;
import java.util.HashMap;
import java.util.Map;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import javax.telephony.*;
// DMCC錄音服務
// import com.example.jtapi_develop.DmccRecordingService; // 已在同一個package中，不需要import


/**
 * 統一話機控制器 - 模擬IP話機的按鍵操作
 */
@RestController
@RequestMapping("/api/unified-phone")
public class UnifiedPhoneController {

    @Autowired
    private UnifiedPhoneService phoneService;

    @Autowired
    private PhoneCallService phoneCallService; // 用於兼容舊版API

    @Autowired
    private AgentService agentService;

    @Autowired
    private SseService sseService;

    @Autowired
    private MonitorService monitorService;


    @Autowired
    private FunctionUsageTracker usageTracker;
    
    @Autowired
    private DmccRecordingService dmccRecordingService;

    @Autowired
    private MultiLineService multiLineService;

    // ========================================
    // 測試和診斷
    // ========================================

   /* SSE 事件訂閱端點
     * 前端將通過此 API 建立持久連接以接收伺服器事件
     * GET /api/unified-phone/events?ext=1420
     */
    @GetMapping(value = "/events", produces = "text/event-stream")
    public SseEmitter subscribeToEvents(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/events", "分機:" + ext + " [SSE事件訂閱]");

        System.out.println("[SSE] 收到SSE連接請求，分機: " + ext);

        // 為該分機設置JTAPI事件監聽器
        phoneCallService.setupListenerForExtension(ext);

        return sseService.addEmitter(ext);
    }

    /**
     * 測試SSE推送功能
     * POST /api/unified-phone/test-sse?ext=1420&message=test
     */
    @PostMapping("/test-sse")
    public String testSse(@RequestParam String ext, @RequestParam(defaultValue = "測試消息") String message) {
        usageTracker.trackApiUsage("/api/unified-phone/test-sse", "分機:" + ext + " [測試功能-歷史遺骸]");
        Map<String, String> eventData = new HashMap<>();
        eventData.put("extension", ext);
        eventData.put("eventType", "TEST");
        eventData.put("message", message);
        eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

        sseService.sendEvent(ext, "phone_event", eventData);
        return "已向分機 " + ext + " 發送測試SSE事件: " + message;
    }

    /**
     * SSE連接狀態查詢
     * POST /api/unified-phone/sse-status?ext=1420
     */
    @PostMapping("/sse-status")
    public String getSseStatus(@RequestParam String ext) {
        int totalConnections = sseService.getActiveConnectionCount();
        StringBuilder status = new StringBuilder();

        status.append("=== SSE連接狀態 ===\n");
        status.append("查詢分機: ").append(ext).append("\n");
        status.append("目前總連接數: ").append(totalConnections).append("\n");
        status.append("伺服器時間: ").append(new java.util.Date()).append("\n");

        // 測試發送一個狀態事件
        Map<String, String> testData = new HashMap<>();
        testData.put("extension", ext);
        testData.put("eventType", "STATUS_CHECK");
        testData.put("message", "SSE狀態檢查");
        testData.put("timestamp", String.valueOf(System.currentTimeMillis()));

        sseService.sendEvent(ext, "phone_event", testData);
        status.append("✅ 已發送狀態檢查事件\n");

        return status.toString();
    }

    /**
     * 強制設置分機監聽器 - 確保JTAPI事件能推送
     * POST /api/unified-phone/setup-listener?ext=1420
     */
    @PostMapping("/setup-listener")
    public String setupListener(@RequestParam String ext) {
        try {
            return phoneCallService.forceSetupListener(ext);
        } catch (Exception e) {
            return "❌ 設置監聽器失敗: " + e.getMessage();
        }
    }

    /**
     * 模擬電話事件推送
     * POST /api/unified-phone/simulate-event?ext=1420&type=RINGING
     */
    @PostMapping("/simulate-event")
    public String simulatePhoneEvent(@RequestParam String ext,
                                   @RequestParam(defaultValue = "RINGING") String type) {
        Map<String, String> eventData = new HashMap<>();
        eventData.put("extension", ext);
        eventData.put("eventType", type);

        String message;
        switch (type.toUpperCase()) {
            case "RINGING":
                message = "模擬來電響鈴";
                break;
            case "ACTIVE":
                message = "模擬電話接通";
                break;
            case "DROPPED":
                message = "模擬電話掛斷";
                break;
            case "HELD":
                message = "模擬電話保持";
                break;
            default:
                message = "模擬" + type + "事件";
        }

        eventData.put("message", message);
        eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

        sseService.sendEvent(ext, "phone_event", eventData);
        return "✅ 已模擬 " + type + " 事件推送到分機 " + ext + "\n訊息: " + message;
    }

    /**
     * 模擬監聽事件推送
     * POST /api/unified-phone/simulate-monitor-event?ext=1420&action=start&type=SILENT&target=1424
     */
    @PostMapping("/simulate-monitor-event")
    public String simulateMonitorEvent(@RequestParam String ext,
                                     @RequestParam(defaultValue = "start") String action,
                                     @RequestParam(defaultValue = "SILENT") String type,
                                     @RequestParam(defaultValue = "1424") String target) {
        Map<String, String> eventData = new HashMap<>();
        eventData.put("action", action);
        eventData.put("type", type);
        eventData.put("supervisor", ext);
        eventData.put("target", target);
        eventData.put("status", "success");
        eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

        String message = String.format("模擬監聽事件: %s %s 監聽 %s", ext, action.equals("start") ? "開始" : "停止", target);

        sseService.sendEvent(ext, "monitor_event", eventData);
        return "✅ 已模擬監聽事件推送到分機 " + ext + "\n訊息: " + message;
    }
    // ========================================
    // 基本通話控制（綠色/紅色按鍵）
    // ========================================

    /**
     * 接聽鍵 (綠色按鍵)
     * POST /api/unified-phone/answer?ext=1420
     */
    @PostMapping("/answer")
    public String answer(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/answer", "分機:" + ext);
        return phoneService.answerCall(ext);
    }

    /**
     * 撥號 (POST版本 - 安全版本，參數不會暴露在URL中)
     * POST /api/unified-phone/dial
     * Body: {"ext": "1420", "number": "1424"}
     */
    @PostMapping("/dial")
    public String dial(@RequestParam String ext, @RequestParam String number) {
        usageTracker.trackApiUsage("/api/unified-phone/dial", "分機:" + ext + " 撥號:" + number);
        return phoneService.makeCall(ext, number);
    }

    /**
     * 掛斷鍵 (紅色按鍵)
     * POST /api/unified-phone/hangup?ext=1420
     */
    @PostMapping("/hangup")
    public String hangup(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/hangup", "分機:" + ext);
        return phoneService.hangupCurrentLine(ext);
    }



    // ========================================
    // 多線控制（線路管理）
    // ========================================

    /**
     * Hold鍵 (保持當前線路)
     * POST /api/unified-phone/hold?ext=1420
     */
    @PostMapping("/hold")
    public String hold(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/hold", "分機:" + ext);
        return phoneService.holdCurrentLine(ext);
    }

    /**
     * 線路選擇鍵 (切換到指定線路)
     * POST /api/unified-phone/line?ext=1420&line=1420_L2
     */
    @PostMapping("/line")
    public String selectLine(@RequestParam String ext, @RequestParam String line) {
        return phoneService.switchToLine(ext, line);
    }

    /**
     * Flash鍵 (快速切換線路)
     * POST /api/unified-phone/flash?ext=1420
     */
    @PostMapping("/flash")
    public String flash(@RequestParam String ext) {
        return phoneService.flashSwitch(ext);
    }

    // ========================================
    // 對話紀錄管理
    // ========================================

    /**
     * 將訊息記錄到當前活躍線路
     * POST /api/unified-phone/log-message
     * Body: {"ext": "1420", "message": "對話內容"}
     */
    @PostMapping("/log-message")
    public String logMessageToActiveLine(@RequestBody Map<String, String> request) {
        String ext = request.get("ext");
        String message = request.get("message");

        if (ext == null || message == null) {
            return "錯誤：缺少必要參數";
        }

        return phoneService.appendMessageToActiveLine(ext, message);
    }

    /**
     * 獲取指定線路的對話紀錄
     * GET /api/unified-phone/conversation-log?ext=1420&lineId=1420_L1
     */
    @GetMapping("/conversation-log")
    public String getConversationLog(@RequestParam String ext, @RequestParam String lineId) {
        usageTracker.trackApiUsage("/api/unified-phone/conversation-log", "分機:" + ext + " 線路:" + lineId);
        return phoneService.getConversationLogForLine(ext, lineId);
    }

    /**
     * 獲取當前活躍線路的對話紀錄
     * GET /api/unified-phone/active-conversation-log?ext=1420
     */
    @GetMapping("/active-conversation-log")
    public String getActiveConversationLog(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/active-conversation-log", "分機:" + ext);
        return phoneService.getActiveLineConversationLog(ext);
    }

    /**
     * 清除指定線路的對話紀錄
     * POST /api/unified-phone/clear-conversation-log
     * Body: {"ext": "1420", "lineId": "1420_L1"}
     */
    @PostMapping("/clear-conversation-log")
    public String clearConversationLog(@RequestBody Map<String, String> request) {
        String ext = request.get("ext");
        String lineId = request.get("lineId");

        if (ext == null || lineId == null) {
            return "錯誤：缺少必要參數";
        }

        return phoneService.clearConversationLogForLine(ext, lineId);
    }

    /**
     * 獲取當前活躍線路的 ID
     * GET /api/unified-phone/active-line-id?ext=1420
     */
    @GetMapping("/active-line-id")
    public String getActiveLineId(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/active-line-id", "分機:" + ext);
        return phoneService.getActiveLineId(ext);
    }

    // ========================================
    // 高級功能（轉接和會議）
    // ========================================

    /**
     * 轉接鍵 - 開始轉接
     * POST /api/unified-phone/transfer?ext=1420&target=1425
     */
    @PostMapping("/transfer")
    public String transfer(@RequestParam String ext, @RequestParam String target) {
        usageTracker.trackApiUsage("/api/unified-phone/transfer", "分機:" + ext + " 轉接至:" + target);
        return phoneService.startTransfer(ext, target);
    }

    /**
     * 轉接鍵 - 完成轉接 (第二次按轉接鍵)
     * POST /api/unified-phone/transfer-complete?ext=1420
     */
    @PostMapping("/transfer-complete")
    public String completeTransfer(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/transfer-complete", "分機:" + ext);
        return phoneService.completeTransfer(ext);
    }

    /**
     * 會議鍵 (建立三方通話)
     * POST /api/unified-phone/conference?ext=1420
     */
    @PostMapping("/conference")
    public String conference(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/conference", "分機:" + ext);
        return phoneService.startConference(ext);
    }

    // ========================================
    // 話機狀態顯示
    // ========================================

    /**
     * 話機顯示屏 (查看所有線路狀態)
     * POST /api/unified-phone/display?ext=1420
     */
    @PostMapping("/display")
    public String display(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/display", "分機:" + ext + " [診斷功能]");
        return phoneService.getPhoneDisplay(ext);
    }

    /**
     * 手動導入現有通話 (當自動檢測失敗時使用)
     * POST /api/unified-phone/import-calls?ext=1420
     */
    @PostMapping("/import-calls")
    public String importExistingCalls(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/import-calls", "分機:" + ext + " [診斷功能]");
        return phoneService.importExistingCalls(ext);
    }


    /**
     * 查看所有話機通話狀態總覽
     * POST /api/unified-phone/status-all
     */
    @PostMapping("/status-all")
    public String getAllPhoneStatus() {
        usageTracker.trackApiUsage("/api/unified-phone/status-all", "系統管理員 [診斷功能-可能歷史遺骸]");
        return phoneService.getAllPhoneStatus();
    }
    
    /**
     * 查看所有已登入用戶狀態
     * POST /api/unified-phone/extension-status
     */
    @PostMapping("/extension-status")
    public String getExtensionStatus() {
        usageTracker.trackApiUsage("/api/unified-phone/extension-status", "系統管理員 [診斷功能]");
        return phoneCallService.getExtensionStatus();
    }

    /**
     * 清理重複和無效的線路
     * POST /api/unified-phone/cleanup?ext=1420
     */
    @PostMapping("/cleanup")
    public String cleanup(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/cleanup", "分機:" + ext + " [診斷功能]");
        return phoneService.cleanupAndRefresh(ext);
    }

    // ========================================
    // 便利操作（組合動作）
    // ========================================




    /**
     * 快速狀態 (簡化版顯示)
     * POST /api/unified-phone/status?ext=1420
     */
    @PostMapping("/status")
    public String status(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/status", "分機:" + ext + " [便利功能]");
        String fullDisplay = phoneService.getPhoneDisplay(ext);
        // 簡化顯示，只顯示重要信息
        String[] lines = fullDisplay.split("\n");
        StringBuilder result = new StringBuilder();
        for (String line : lines) {
            if (line.contains(">>>") || line.contains("===") || line.contains("空閒")) {
                result.append(line).append("\n");
            }
        }
        return result.toString();
    }

    // ========================================
    // DMCC錄音控制
    // ========================================
    
    /**
     * 手動啟動DMCC錄音
     * POST /api/unified-phone/start-dmcc-recording?extension=1420&password=1234
     */
    @PostMapping("/start-dmcc-recording")
    public String startDmccRecording(@RequestParam String extension, 
                                   @RequestParam(defaultValue = "1234") String password) {
        usageTracker.trackApiUsage("/api/unified-phone/start-dmcc-recording", "分機:" + extension + " [手動啟動DMCC]");
        try {
            boolean success = dmccRecordingService.startRecording(extension, password);
            if (success) {
                return "✅ 分機 " + extension + " DMCC錄音已啟動\n" +
                       "📁 WAV檔案將儲存在: C:\\temp\\\n" +
                       "📄 STT文字檔將儲存在: 專案根目錄";
            } else {
                return "❌ 分機 " + extension + " DMCC錄音啟動失敗";
            }
        } catch (Exception e) {
            return "❌ 啟動DMCC錄音異常: " + e.getMessage();
        }
    }
    
    /**
     * 手動停止DMCC錄音
     * POST /api/unified-phone/stop-dmcc-recording?extension=1420
     */
    @PostMapping("/stop-dmcc-recording")
    public String stopDmccRecording(@RequestParam String extension) {
        usageTracker.trackApiUsage("/api/unified-phone/stop-dmcc-recording", "分機:" + extension + " [手動停止DMCC]");
        try {
            dmccRecordingService.stopRecording(extension);
            return "✅ 分機 " + extension + " DMCC錄音已停止\n" +
                   "📁 錄音檔案請至 C:\\temp\\ 查看\n" +
                   "📄 文字檔案請至專案根目錄查看";
        } catch (Exception e) {
            return "❌ 停止DMCC錄音異常: " + e.getMessage();
        }
    }
    
    /**
     * DMCC錄音狀態查詢
     * POST /api/unified-phone/dmcc-status?extension=1420
     */
    @PostMapping("/dmcc-status")
    public String getDmccStatus(@RequestParam String extension) {
        usageTracker.trackApiUsage("/api/unified-phone/dmcc-status", "分機:" + extension + " [DMCC狀態查詢]");
        try {
            boolean isRecording = dmccRecordingService.isRecording(extension);
            int activeCount = dmccRecordingService.getActiveInstanceCount();
            
            StringBuilder status = new StringBuilder();
            status.append("=== DMCC錄音狀態 ===\n");
            status.append("查詢分機: ").append(extension).append("\n");
            status.append("錄音狀態: ").append(isRecording ? "🔴 錄音中" : "⚪ 未錄音").append("\n");
            status.append("系統活躍實例數: ").append(activeCount).append("\n");
            status.append("WAV檔案位置: C:\\temp\\\n");
            status.append("STT文字檔位置: 專案根目錄\n");
            
            return status.toString();
        } catch (Exception e) {
            return "❌ 查詢DMCC狀態失敗: " + e.getMessage();
        }
    }
    
    // ========================================
    // 舊版API兼容（漸進遷移）
    // ========================================


    @org.springframework.beans.factory.annotation.Value("${cti.username}")
    private String ctiUsername;

    @org.springframework.beans.factory.annotation.Value("${cti.password}")
    private String ctiPassword;

    /**
     * 統一話機登入API (安全版本 - 使用後端配置的帳號密碼)
     * 會自動啟動DMCC錄音
     * POST /api/unified-phone/login
     */
    @PostMapping("/login")
    public CompletableFuture<String> login() {
        usageTracker.trackApiUsage("/api/unified-phone/login", "ctiuser登入");
        return phoneCallService.loginExtension(ctiUsername, ctiPassword);
    }
    
    /**
     * 統一話機登出API
     * 會自動停止DMCC錄音
     * POST /api/unified-phone/logout?extension=1420
     */
    @PostMapping("/logout")
    public String logout(@RequestParam String extension) {
        usageTracker.trackApiUsage("/api/unified-phone/logout", "分機:" + extension + " 登出");
        return phoneCallService.logoutExtension(extension);
    }

    /**
     * 登入 (POST版本 - 安全版本，帳號密碼不會暴露在URL中)
     * 分機登入成功後會自動啟動DMCC錄音
     * POST /api/unified-phone/login-secure
     * Body: {"extension": "ctiuser", "password": "Avaya123!"}
     */
    @PostMapping("/login-secure")
    public CompletableFuture<String> loginPost(@RequestBody Map<String, String> request) {
        String extension = request.get("extension");
        String password = request.get("password");

        if (extension == null || password == null) {
            return CompletableFuture.completedFuture("❌ 參數錯誤：需要提供 extension 和 password");
        }

        usageTracker.trackApiUsage("/api/unified-phone/login-secure", "分機:" + extension + " 安全登入");
        return phoneCallService.loginExtension(extension, password);
    }
    
    /**
     * 登出 (POST版本 - 安全版本)
     * 分機登出時會自動停止DMCC錄音
     * POST /api/unified-phone/logout-secure
     * Body: {"extension": "1420"}
     */
    @PostMapping("/logout-secure")
    public String logoutPost(@RequestBody Map<String, String> request) {
        String extension = request.get("extension");

        if (extension == null) {
            return "❌ 參數錯誤：需要提供 extension";
        }

        usageTracker.trackApiUsage("/api/unified-phone/logout-secure", "分機:" + extension + " 安全登出");
        return phoneCallService.logoutExtension(extension);
    }

    // ========================================
    // 新增/修改的 API 端點
    // ========================================

    /**
     * 一般 Unhold 功能 (恢復被 Hold 的通話)
     * POST /api/unified-phone/unhold?ext=1420
     */
    @PostMapping("/unhold")
    public String unhold(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/unhold", "分機:" + ext);
        return phoneService.unholdCall(ext);
    }

    /**
     * 指定線路 Hold (POST版本 - 安全版本)
     * POST /api/unified-phone/hold-line
     * Body: {"ext": "1420", "lineId": "1420_L2"}
     */
    @PostMapping("/hold-line")
    public String holdLine(@RequestBody Map<String, String> request) {
        String ext = request.get("ext");
        String lineId = request.get("lineId");

        usageTracker.trackApiUsage("/api/unified-phone/hold-line", "分機:" + ext + " 線路:" + lineId + " [多線功能]");

        if (ext == null || lineId == null) {
            return "❌ 參數錯誤：需要提供 ext 和 lineId";
        }

        return phoneService.holdSpecificLine(ext, lineId);
    }

    /**
     * 指定線路 Unhold (POST版本 - 安全版本)
     * POST /api/unified-phone/unhold-line
     * Body: {"ext": "1420", "lineId": "1420_L2"}
     */
    @PostMapping("/unhold-line")
    public String unholdLine(@RequestBody Map<String, String> request) {
        String ext = request.get("ext");
        String lineId = request.get("lineId");

        usageTracker.trackApiUsage("/api/unified-phone/unhold-line", "分機:" + ext + " 線路:" + lineId + " [多線功能]");

        if (ext == null || lineId == null) {
            return "❌ 參數錯誤：需要提供 ext 和 lineId";
        }

        return phoneService.unholdSpecificLine(ext, lineId);
    }

    /**
     * Hold 活躍通話
     * POST /api/unified-phone/hold-active?ext=1420
     */
    @PostMapping("/hold-active")
    public String holdActive(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/hold-active", "分機:" + ext + " [多線功能-可能歷史遺骸]");
        return phoneService.holdActiveCall(ext);
    }



    /**
     * 指定線路撥號 (POST版本 - 安全版本)
     * POST /api/unified-phone/dial-on-line
     * Body: {"ext": "1420", "number": "1424", "lineId": "1420_L3"}
     */
    @PostMapping("/dial-on-line")
    public String dialOnSpecificLinePost(@RequestBody Map<String, String> request) {
        String ext = request.get("ext");
        String number = request.get("number");
        String lineId = request.get("lineId");

        usageTracker.trackApiUsage("/api/unified-phone/dial-on-line", "分機:" + ext + " 撥號:" + number + " 線路:" + lineId + " [多線功能]");

        if (ext == null || number == null) {
            return "❌ 參數錯誤：需要提供 ext 和 number";
        }

        return phoneService.makeCallOnSpecificLine(ext, number, lineId);
    }


    /**
     * 查看Server端實際可用線路
     * POST /api/unified-phone/server-lines?ext=1420
     */
    @PostMapping("/server-lines")
    public String getServerAvailableLines(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/server-lines", "分機:" + ext + " [多線功能]");
        return phoneService.getServerAvailableLines(ext);
    }

    /**
     * 線路選擇撥號（網頁專用）
     * POST /api/unified-phone/select-line-and-dial?ext=1420&number=1424&preferredLine=L3
     */
    @PostMapping("/select-line-and-dial")
    public String selectLineAndDial(@RequestParam String ext,
                                   @RequestParam String number,
                                   @RequestParam(required = false) String preferredLine) {
        // 將前端的線路選擇（L1, L2...）轉換為實際的線路ID
        String lineId = null;
        if (preferredLine != null && !preferredLine.isEmpty()) {
            // L1 -> 1420_L1, L2 -> 1420_L2 等等
            lineId = ext + "_" + preferredLine;
        }

        return phoneService.makeCallOnSpecificLine(ext, number, lineId);
    }

    // ========================================
    // Agent狀態檢查API
    // ========================================

    /**
     * 檢查分機Agent狀態
     * POST /api/unified-phone/check-agent?ext=1420
     */
    @PostMapping("/check-agent")
    public String checkAgent(@RequestParam String ext) {
        return phoneService.checkAgentStatus(ext);
    }

    /**
     * 檢查分機是否可接受來電
     * POST /api/unified-phone/check-availability?ext=1420
     */
    @PostMapping("/check-availability")
    public String checkAvailability(@RequestParam String ext) {
        return phoneCallService.checkExtensionAvailability(ext);
    }


    /**
     * 設定Agent狀態
     * POST /api/unified-phone/set-agent-status?ext=1420&status=BUSY
     */
    @PostMapping("/set-agent-status")
    public String setAgentStatus(@RequestParam String ext, @RequestParam String status) {
        return agentService.setAgentStatus(ext, status);
    }

    /**
     * 掛斷指定線路 (POST版本 - 安全版本)
     * POST /api/unified-phone/hangup-line
     * Body: {"ext": "1420", "lineId": "1420_L1"}
     */
    @PostMapping("/hangup-line")
    public String hangupLine(@RequestBody Map<String, String> request) {
        String ext = request.get("ext");
        String lineId = request.get("lineId");

        if (ext == null || lineId == null) {
            return "❌ 參數錯誤：需要提供 ext 和 lineId";
        }

        return phoneService.hangupSpecificLine(ext, lineId);
    }

    /**
     * 強制掛斷指定線路 (DELETE版本 - 清除卡住通話專用)
     * DELETE /api/unified-phone/{extension}/lines/{lineId}/hangup
     */
    @DeleteMapping("/{extension}/lines/{lineId}/hangup")
    public String forceHangupSpecificLine(@PathVariable String extension, @PathVariable String lineId) {
        if (extension == null || extension.isEmpty()) {
            return "❌ 參數錯誤：需要提供有效的分機號";
        }

        if (lineId == null || lineId.isEmpty()) {
            return "❌ 參數錯誤：需要提供有效的線路ID";
        }

        return phoneService.hangupSpecificLine(extension, lineId);
    }

    /**
     * 手動清除幽靈電話 (POST版本)
     * POST /api/unified-phone/clear-ghost-calls?ext=1420
     */
    @PostMapping("/clear-ghost-calls")
    public String clearGhostCalls(@RequestParam String ext) {
        usageTracker.trackApiUsage("/api/unified-phone/clear-ghost-calls", "分機:" + ext);

        if (ext == null || ext.isEmpty()) {
            return "❌ 參數錯誤：需要提供有效的分機號";
        }

        try {
            // 調用UnifiedPhoneService的清除幽靈電話方法
            String result = phoneService.clearGhostCalls(ext);

            // 只有在實際清除了幽靈電話時才推播清除完成事件
            if (result.contains("總計清除") && !result.contains("總計清除 0 個")) {
                Map<String, String> eventData = new HashMap<>();
                eventData.put("extension", ext);
                eventData.put("eventType", "GHOST_CALLS_CLEARED");
                eventData.put("message", "幽靈通話已清除完成");
                eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

                sseService.sendEvent(ext, "ghost_call_event", eventData);
            }

            return result;
        } catch (Exception e) {
            return "❌ 清除幽靈電話失敗: " + e.getMessage();
        }
    }

    /**
     * 自動觸發來電CSTA Hold事件檢測（用於來電情況）
     * POST /api/unified-phone/auto-csta-hold?ext=1420
     */
    @PostMapping("/auto-csta-hold")
    public String autoCSTAHold(@RequestParam(required = false) String ext) {
        if (ext != null) {
            // 直接推送到指定分機
            System.out.println("🎯🎯🎯 [CSTA_AUTO_HOLD] 直接推送HELD到分機: " + ext);
            try {
                java.util.Map<String, String> eventData = new java.util.HashMap<>();
                eventData.put("extension", ext);
                eventData.put("eventType", "HELD");
                eventData.put("message", "CSTA自動Hold檢測");
                eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

                sseService.sendEvent(ext, "phone_event", eventData);
                return "✅ 已推送HELD事件到分機 " + ext;
            } catch (Exception e) {
                return "❌ 推送失敗: " + e.getMessage();
            }
        } else {
            return "✅ CSTA Hold檢測功能已移除";
        }
    }

    /**
     * 完整除錯：檢查整個系統狀態
     * POST /api/unified-phone/debug-full-system
     */
    @PostMapping("/debug-full-system")
    public String debugFullSystem() {
        StringBuilder debug = new StringBuilder();

        debug.append("=== 🔍 完整系統除錯報告 ===\n\n");

        // 1. SSE 服務狀態
        debug.append("1️⃣ SSE 服務狀態:\n");
        try {
            String[] activeExtensions = sseService.getActiveExtensions();
            debug.append("   - 活躍連接數量: ").append(activeExtensions.length).append("\n");
            debug.append("   - 活躍分機: ").append(String.join(", ", activeExtensions)).append("\n");

            if (activeExtensions.length > 0) {
                debug.append("   - ✅ SSE 服務正常\n");
            } else {
                debug.append("   - ❌ 沒有活躍的 SSE 連接！\n");
            }
        } catch (Exception e) {
            debug.append("   - ❌ SSE 服務錯誤: ").append(e.getMessage()).append("\n");
        }
        debug.append("\n");

        // 2. 手動測試 SSE 推送
        debug.append("3️⃣ 手動測試 SSE 推送:\n");
        try {
            String[] activeExtensions = sseService.getActiveExtensions();
            for (String ext : activeExtensions) {
                java.util.Map<String, String> testData = new java.util.HashMap<>();
                testData.put("extension", ext);
                testData.put("eventType", "DEBUG_TEST");
                testData.put("message", "除錯測試訊息");
                testData.put("timestamp", String.valueOf(System.currentTimeMillis()));

                sseService.sendEvent(ext, "phone_event", testData);
                debug.append("   - ✅ 已推送測試事件到分機 ").append(ext).append("\n");
            }
        } catch (Exception e) {
            debug.append("   - ❌ 手動推送失敗: ").append(e.getMessage()).append("\n");
        }
        debug.append("\n");

        debug.append("=== 除錯完成 ===\n");
        debug.append("請檢查網頁是否收到 DEBUG_TEST 事件！");

        return debug.toString();
    }

    /**
     * 自動觸發來電CSTA Unhold事件檢測（用於來電情況）
     * POST /api/unified-phone/auto-csta-unhold
     */
    @PostMapping("/auto-csta-unhold")
    public String autoCSTAUnhold() {
        return "✅ CSTA Unhold檢測功能已移除";
    }


    /**
     * 測試幽靈電話SSE事件推送
     * POST /api/unified-phone/test-ghost-events?ext=1420&type=NO_GHOST_CALLS
     */
    @PostMapping("/test-ghost-events")
    public String testGhostEvents(@RequestParam String ext,
                                @RequestParam(defaultValue = "NO_GHOST_CALLS") String type) {
        Map<String, String> eventData = new HashMap<>();
        eventData.put("extension", ext);
        eventData.put("eventType", type);
        eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

        String message;
        switch (type) {
            case "GHOST_CALL_DETECTED":
                message = "測試：檢測到幽靈電話";
                break;
            case "GHOST_CALLS_CLEARED":
                message = "測試：幽靈電話已清除";
                break;
            case "NO_GHOST_CALLS":
                message = "測試：沒有幽靈電話";
                break;
            default:
                message = "測試：" + type + "事件";
        }

        eventData.put("message", message);

        sseService.sendEvent(ext, "ghost_call_event", eventData);
        return "✅ 已發送 " + type + " 測試事件到分機 " + ext + "\n訊息: " + message;
    }

    /**
     * 功能使用統計報告
     * GET /api/unified-phone/usage-report
     */
    @GetMapping("/usage-report")
    public String getUsageReport() {
        usageTracker.trackApiUsage("/api/unified-phone/usage-report", "系統管理員");
        return usageTracker.getUsageReport();
    }

    /**
     * 未使用功能列表
     * GET /api/unified-phone/unused-functions
     */
    @GetMapping("/unused-functions")
    public String getUnusedFunctions() {
        usageTracker.trackApiUsage("/api/unified-phone/unused-functions", "系統管理員");
        return usageTracker.getUnusedFunctions();
    }

    /**
     * 接收前端功能使用追蹤
     * POST /api/unified-phone/track-frontend-usage
     */
    @PostMapping("/track-frontend-usage")
    public String trackFrontendUsage(@RequestBody Map<String, String> request) {
        String functionName = request.get("functionName");
        String userInfo = request.get("userInfo");

        if (functionName != null) {
            usageTracker.trackFrontendUsage(functionName, userInfo != null ? userInfo : "未知用戶");
            return "OK";
        }
        return "參數錯誤";
    }

    /**
     * 接收並推送通話摘要到前端
     * POST /api/unified-phone/push-summary
     * @param request 包含 extension, lineId, summary
     */
    @PostMapping("/push-summary")
    public Map<String, Object> pushCallSummary(@RequestBody Map<String, String> request) {
        Map<String, Object> response = new HashMap<>();

        try {
            String extension = request.get("extension");
            String lineId = request.get("lineId");
            String summary = request.get("summary");
            String ucid = request.get("ucid");

            if (extension == null || summary == null) {
                response.put("success", false);
                response.put("message", "參數不完整");
                return response;
            }

            System.out.println("[Summary] 收到摘要推送請求 - 分機: " + extension + ", 線路: " + lineId + ", UCID: " + ucid);
            System.out.println("[Summary] 摘要內容長度: " + summary.length() + " 字元");

            // 準備 SSE 事件數據
            Map<String, String> eventData = new HashMap<>();
            eventData.put("extension", extension);
            eventData.put("lineId", lineId != null ? lineId : "unknown");
            eventData.put("summary", summary);
            eventData.put("ucid", ucid != null ? ucid : "unknown");
            eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

            // 透過 SSE 推送到前端
            sseService.sendEvent(extension, "call_summary", eventData);

            System.out.println("[Summary] ✅ 摘要已透過 SSE 推送到分機 " + extension);

            response.put("success", true);
            response.put("message", "摘要已成功推送");
            return response;

        } catch (Exception e) {
            System.err.println("[Summary] ❌ 推送摘要失敗: " + e.getMessage());
            e.printStackTrace();
            response.put("success", false);
            response.put("message", "推送失敗: " + e.getMessage());
            return response;
        }
    }
}