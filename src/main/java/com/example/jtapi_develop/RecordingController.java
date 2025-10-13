package com.example.jtapi_develop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * Recording Controller - Provides HTTP API for controlling line-based recordings
 *
 * This controller manages "One Line One File" recording sessions.
 * Each line (L1/L2/L3) can be controlled independently.
 *
 * API Endpoints:
 * - POST /api/recording/start - Start recording for a specific line
 * - POST /api/recording/stop - Stop recording and convert to WAV
 * - POST /api/recording/pause - Pause recording (during Hold)
 * - POST /api/recording/resume - Resume recording (after Un-Hold)
 * - GET /api/recording/status - Check recording status for a line
 */
@RestController
@RequestMapping("/api/recording")
@CrossOrigin(origins = "*")
public class RecordingController {

    private static final Logger logger = LoggerFactory.getLogger(RecordingController.class);

    @Autowired
    private CallRecordingManager recordingManager;

    /**
     * Start recording for a specific line
     *
     * POST /api/recording/start
     * Body: {
     *   "extension": "1420",
     *   "lineId": "1420_L1",
     *   "recordingId": "rec_20250113_001"
     * }
     */
    @PostMapping("/start")
    public ResponseEntity<Map<String, Object>> startRecording(@RequestBody Map<String, String> request) {
        Map<String, Object> response = new HashMap<>();

        try {
            String extension = request.get("extension");
            String lineId = request.get("lineId");
            String recordingId = request.get("recordingId");

            if (extension == null || lineId == null || recordingId == null) {
                response.put("status", "error");
                response.put("message", "Missing required parameters: extension, lineId, recordingId");
                return ResponseEntity.badRequest().body(response);
            }

            logger.info("Start recording request: extension={}, lineId={}, recordingId={}", extension, lineId, recordingId);

            String pcmFilePath = recordingManager.startRecording(extension, lineId, recordingId);

            if (pcmFilePath != null) {
                response.put("status", "success");
                response.put("message", "Recording started");
                response.put("lineId", lineId);
                response.put("pcmFilePath", pcmFilePath);
                return ResponseEntity.ok(response);
            } else {
                response.put("status", "error");
                response.put("message", "Failed to start recording");
                return ResponseEntity.status(500).body(response);
            }

        } catch (Exception e) {
            logger.error("Error starting recording", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * Stop recording and convert to WAV
     *
     * POST /api/recording/stop
     * Body: {
     *   "lineId": "1420_L1",
     *   "recordingId": "rec_20250113_001"
     * }
     */
    @PostMapping("/stop")
    public ResponseEntity<Map<String, Object>> stopRecording(@RequestBody Map<String, String> request) {
        Map<String, Object> response = new HashMap<>();

        try {
            String lineId = request.get("lineId");
            String recordingId = request.get("recordingId");

            if (lineId == null || recordingId == null) {
                response.put("status", "error");
                response.put("message", "Missing required parameters: lineId, recordingId");
                return ResponseEntity.badRequest().body(response);
            }

            logger.info("Stop recording request: lineId={}, recordingId={}", lineId, recordingId);

            recordingManager.stopAndSaveRecording(lineId, recordingId);

            response.put("status", "success");
            response.put("message", "Recording stopped and saved");
            response.put("lineId", lineId);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error stopping recording", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * Pause recording (e.g., during Hold)
     *
     * POST /api/recording/pause
     * Body: {
     *   "lineId": "1420_L1"
     * }
     */
    @PostMapping("/pause")
    public ResponseEntity<Map<String, Object>> pauseRecording(@RequestBody Map<String, String> request) {
        Map<String, Object> response = new HashMap<>();

        try {
            String lineId = request.get("lineId");

            if (lineId == null) {
                response.put("status", "error");
                response.put("message", "Missing required parameter: lineId");
                return ResponseEntity.badRequest().body(response);
            }

            logger.info("Pause recording request: lineId={}", lineId);

            recordingManager.pauseRecording(lineId);

            response.put("status", "success");
            response.put("message", "Recording paused");
            response.put("lineId", lineId);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error pausing recording", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * Resume recording (e.g., after Un-Hold)
     *
     * POST /api/recording/resume
     * Body: {
     *   "lineId": "1420_L1"
     * }
     */
    @PostMapping("/resume")
    public ResponseEntity<Map<String, Object>> resumeRecording(@RequestBody Map<String, String> request) {
        Map<String, Object> response = new HashMap<>();

        try {
            String lineId = request.get("lineId");

            if (lineId == null) {
                response.put("status", "error");
                response.put("message", "Missing required parameter: lineId");
                return ResponseEntity.badRequest().body(response);
            }

            logger.info("Resume recording request: lineId={}", lineId);

            recordingManager.resumeRecording(lineId);

            response.put("status", "success");
            response.put("message", "Recording resumed");
            response.put("lineId", lineId);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error resuming recording", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * Check recording status for a line
     *
     * GET /api/recording/status?lineId=1420_L1
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getRecordingStatus(@RequestParam String lineId) {
        Map<String, Object> response = new HashMap<>();

        try {
            boolean isRecording = recordingManager.isRecording(lineId);
            String pcmFilePath = recordingManager.getPcmFilePath(lineId);

            response.put("status", "success");
            response.put("lineId", lineId);
            response.put("isRecording", isRecording);
            response.put("pcmFilePath", pcmFilePath);
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error checking recording status", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * Stop all recordings
     *
     * POST /api/recording/stop-all
     */
    @PostMapping("/stop-all")
    public ResponseEntity<Map<String, Object>> stopAllRecordings() {
        Map<String, Object> response = new HashMap<>();

        try {
            logger.info("Stop all recordings request");

            recordingManager.stopAllRecordings();

            response.put("status", "success");
            response.put("message", "All recordings stopped");
            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("Error stopping all recordings", e);
            response.put("status", "error");
            response.put("message", "Exception: " + e.getMessage());
            return ResponseEntity.status(500).body(response);
        }
    }

    /**
     * Test endpoint
     *
     * GET /api/recording/test
     */
    @GetMapping("/test")
    public ResponseEntity<Map<String, Object>> testService() {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "success");
        response.put("message", "Recording Service is running");
        response.put("service", "CallRecordingManager");
        return ResponseEntity.ok(response);
    }
}
