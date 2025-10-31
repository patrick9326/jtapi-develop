package com.example.jtapi_develop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * DMCC 錄音控制器 - 提供 HTTP API 來控制 DMCC 錄音
 */
@RestController
@RequestMapping("/api/dmcc")
@CrossOrigin(origins = "*")
public class DmccController {

    private static final Logger logger = LoggerFactory.getLogger(DmccController.class);

    @Autowired
    private DmccRecordingService dmccRecordingService;

    @Autowired
    private SseService sseService;

    /**
     * 啟動錄音
     * GET /api/dmcc/start?extension=1420&password=1234
     */
    @GetMapping("/start")
    public ResponseEntity<Map<String, Object>> startRecording(
            @RequestParam String extension,
            @RequestParam(defaultValue = "1234") String password) {

        logger.info("Received request to start DMCC recording for extension: {}", extension);

        Map<String, Object> response = new HashMap<>();

        try {
            boolean success = dmccRecordingService.startRecording(extension, password);

            if (success) {
                response.put("status", "success");
                response.put("message", "DMCC recording started for extension: " + extension);
                response.put("extension", extension);
                return ResponseEntity.ok(response);
            } else {
                response.put("status", "error");
                response.put("message", "Failed to start DMCC recording for extension: " + extension);
                return ResponseEntity.status(500).body(response);
            }

        } catch (Exception e) {
            logger.error("Error starting DMCC recording for extension: {}", extension, e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * 停止錄音
     * GET /api/dmcc/stop?extension=1420
     */
    @GetMapping("/stop")
    public ResponseEntity<Map<String, Object>> stopRecording(@RequestParam String extension) {

        logger.info("Received request to stop DMCC recording for extension: {}", extension);

        Map<String, Object> response = new HashMap<>();

        try {
            dmccRecordingService.stopRecording(extension);

            response.put("status", "success");
            response.put("message", "DMCC recording stopped for extension: " + extension);
            response.put("extension", extension);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error stopping DMCC recording for extension: {}", extension, e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * 檢查錄音狀態
     * GET /api/dmcc/status?extension=1420
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getRecordingStatus(@RequestParam String extension) {

        Map<String, Object> response = new HashMap<>();

        try {
            boolean isRecording = dmccRecordingService.isRecording(extension);

            response.put("status", "success");
            response.put("extension", extension);
            response.put("isRecording", isRecording);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error checking DMCC recording status for extension: {}", extension, e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * 停止所有錄音
     * GET /api/dmcc/stop-all
     */
    @GetMapping("/stop-all")
    public ResponseEntity<Map<String, Object>> stopAllRecordings() {

        logger.info("Received request to stop all DMCC recordings");

        Map<String, Object> response = new HashMap<>();

        try {
            dmccRecordingService.stopAllRecordings();

            response.put("status", "success");
            response.put("message", "All DMCC recordings stopped");
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error stopping all DMCC recordings", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * 測試 DMCC 服務是否可用
     * GET /api/dmcc/test
     */
    @GetMapping("/test")
    public ResponseEntity<Map<String, Object>> testService() {

        Map<String, Object> response = new HashMap<>();
        response.put("status", "success");
        response.put("message", "DMCC Recording Service is running");
        response.put("service", "DmccRecordingService");
        return ResponseEntity.ok(response);
    }

    /**
     * STT HTTP Callback - 接收子進程的 STT 結果並推送到前端
     * POST /api/dmcc/stt-callback
     * Body: {"extension": "1420", "role": "customer", "text": "你好"}
     */
    @PostMapping("/stt-callback")
    public ResponseEntity<Map<String, Object>> sttCallback(@RequestBody Map<String, String> payload) {

        Map<String, Object> response = new HashMap<>();

        try {
            String extension = payload.get("extension");
            String role = payload.get("role");
            String text = payload.get("text");
            String ucid = payload.get("ucid"); // 接收 UCID，用於前端追蹤線路

            if (extension == null || role == null || text == null) {
                response.put("status", "error");
                response.put("message", "Missing required fields: extension, role, text");
                return ResponseEntity.badRequest().body(response);
            }

            logger.info("[STT-Callback] 收到 STT 訊息 - 分機: {}, 角色: {}, UCID: {}, 文字: {}", extension, role, ucid, text);

            // 推送到前端 via SSE，包含 UCID 用於多線路追蹤
            Map<String, String> sseData = new HashMap<>();
            sseData.put("role", role);
            sseData.put("text", text);
            sseData.put("ucid", ucid != null ? ucid : "unknown");
            sseService.sendEvent(extension, "stt_message", sseData);

            response.put("status", "success");
            response.put("message", "STT message pushed to frontend");
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("[STT-Callback] 推送 STT 訊息失敗", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }
}
