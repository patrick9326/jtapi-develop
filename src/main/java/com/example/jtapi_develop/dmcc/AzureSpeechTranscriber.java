package com.example.jtapi_develop.dmcc;

import com.microsoft.cognitiveservices.speech.*;
import com.microsoft.cognitiveservices.speech.audio.*;

import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ExecutionException;

/**
 * This class encapsulates all interactions with the Azure Speech-to-Text service.
 * It receives audio streams, performs real-time recognition, and writes results to files.
 *
 * Audio Format Requirements:
 * - Format: PCM (Linear PCM)
 * - Sample Rate: 8000 Hz (matches DMCC telephony audio)
 * - Bit Depth: 16-bit (converted from G.711 by TutorialSpeaker)
 * - Channels: Mono (1 channel)
 *
 * Usage:
 * 1. Create an instance with callId and role (customer/agent)
 * 2. Call startTranscription() to begin recognition
 * 3. Feed audio data via writeAudio()
 * 4. Call stopTranscription() when call ends
 */
public class AzureSpeechTranscriber {

    // ************* AZURE CONFIGURATION *************
    // TODO: Replace with your Azure Speech Service credentials
    private static final String AZURE_SUBSCRIPTION_KEY = "99e48c0371e1493585bbf47549c53d07";
    private static final String AZURE_REGION = "eastus"; // e.g., "eastus", "southeastasia"
    // *************************************************

    private SpeechRecognizer speechRecognizer;
    private PushAudioInputStream audioStream;
    private String role; // "customer" or "agent"
    private String callId;
    private boolean isRecognizing = false;

    // Extension number for HTTP callback
    private String extension;
    // UCID for tracking which line this call belongs to
    private String ucid;
    private static final String CALLBACK_URL = "http://localhost:8080/api/dmcc/stt-callback";

    // *** 修改：改用 StringBuilder 暫存所有文字，通話結束時才寫入檔案 ***
    // 這樣可以像 WAV 一樣，在 stopTranscription 時才決定檔名
    private StringBuilder transcriptBuffer = new StringBuilder();

    // *** 用於同步 remix 檔案寫入的鎖 ***
    private static final Object REMIX_FILE_LOCK = new Object();

    /**
     * Constructor - Initialize the Azure Speech recognizer
     *
     * @param callId Unique identifier for this call (e.g., "call-20231027-103000")
     * @param role Either "customer" (remote audio) or "agent" (local audio)
     * @param extension The extension number (for HTTP callback)
     * @throws IOException If configuration fails
     */
    public AzureSpeechTranscriber(String callId, String role, String extension) throws IOException {
        this.callId = callId;
        this.role = role;
        this.extension = extension;

        // *** 修改：改用暫存模式，所有文字先存在 transcriptBuffer 中 ***
        // 通話結束時(stopTranscription)才寫入檔案，這時 UCID 已經確定
        System.out.println("[" + this.role + "] AzureSpeechTranscriber 初始化");
        System.out.println("[" + this.role + "] 初始 callId: " + callId);
        System.out.println("[" + this.role + "] 💾 文字將暫存在記憶體中，通話結束時才寫入檔案");

        // ✅ 確保目錄存在，如果不存在則建立
        java.io.File transcriptDir = new java.io.File("recording/txt");
        if (!transcriptDir.exists()) {
            boolean created = transcriptDir.mkdirs();
            if (created) {
                System.out.println("[" + this.role + "] ✅ 建立轉錄文字目錄: " + transcriptDir.getAbsolutePath());
            } else {
                System.err.println("[" + this.role + "] ❌ 無法建立轉錄文字目錄: " + transcriptDir.getAbsolutePath());
                throw new IOException("Failed to create transcript directory: " + transcriptDir.getAbsolutePath());
            }
        }

        try {
            // 1. Configure Azure Speech Service connection
            SpeechConfig speechConfig = SpeechConfig.fromSubscription(AZURE_SUBSCRIPTION_KEY, AZURE_REGION);

            // 2. Set recognition language to Traditional Chinese (Taiwan)
            // For other languages, use: "en-US", "ja-JP", etc.
            speechConfig.setSpeechRecognitionLanguage("zh-TW");

            // 3. Configure audio format (PCM, 8000Hz, 16-bit, Mono)
            // This matches the output format from TutorialSpeaker's G.711 decoder
            AudioStreamFormat streamFormat = AudioStreamFormat.getWaveFormatPCM(
                8000,    // Sample rate: 8kHz (telephony quality)
                (short) 16,   // Bit depth: 16-bit
                (short) 1     // Channels: Mono
            );

            // 4. Create a push stream that allows us to feed audio manually
            this.audioStream = AudioInputStream.createPushStream(streamFormat);
            AudioConfig audioConfig = AudioConfig.fromStreamInput(this.audioStream);

            // 5. Create the speech recognizer
            this.speechRecognizer = new SpeechRecognizer(speechConfig, audioConfig);

            // 6. Setup event handlers for recognition results
            setupEventHandlers();

            System.out.println("[" + this.role + "] AzureSpeechTranscriber initialized.");
            System.out.println("[" + this.role + "] Transcript 將在通話結束時儲存");

        } catch (Exception e) {
            System.err.println("[" + this.role + "] FAILED to initialize Azure Speech Recognizer: " + e.getMessage());
            throw new IOException("Azure Speech initialization failed", e);
        }
    }

    /**
     * Setup event handlers for speech recognition events
     */
    private void setupEventHandlers() {
        // Event: Final recognition result (triggered when a sentence is complete)
        speechRecognizer.recognized.addEventListener((s, e) -> {
            if (e.getResult().getReason() == ResultReason.RecognizedSpeech) {
                String recognizedText = e.getResult().getText();

                // Only process non-empty results
                if (recognizedText != null && !recognizedText.trim().isEmpty()) {
                    String timestamp = new SimpleDateFormat("HH:mm:ss.SSS").format(new Date());
                    String formattedText = String.format("[%s] %s: %s\n", timestamp, this.role, recognizedText);

                    // Output to console
                    System.out.print(formattedText);

                    // *** 修改：只暫存到 buffer,不立即寫入檔案 ***
                    transcriptBuffer.append(formattedText);

                    // Push to web frontend via SSE
                    pushToWebFrontend(recognizedText);
                }
            } else if (e.getResult().getReason() == ResultReason.NoMatch) {
                // Speech was detected but could not be recognized
                System.out.println("[" + this.role + "] No speech could be recognized.");
            }
        });

        // Event: Intermediate recognition result (real-time partial results)
        // Uncomment this if you want to see partial results
        /*
        speechRecognizer.recognizing.addEventListener((s, e) -> {
            if (e.getResult().getReason() == ResultReason.RecognizingSpeech) {
                System.out.print("\r[" + this.role + "] Recognizing: " + e.getResult().getText());
            }
        });
        */

        // Event: Recognition session started
        speechRecognizer.sessionStarted.addEventListener((s, e) -> {
            System.out.println("[" + this.role + "] Recognition session started. Session ID: " + e.getSessionId());
        });

        // Event: Recognition session stopped
        speechRecognizer.sessionStopped.addEventListener((s, e) -> {
            System.out.println("[" + this.role + "] Recognition session stopped. Session ID: " + e.getSessionId());
        });

        // Event: Recognition was canceled or an error occurred
        speechRecognizer.canceled.addEventListener((s, e) -> {
            System.err.println("[" + this.role + "] RECOGNITION CANCELED: Reason=" + e.getReason());

            if (e.getReason() == CancellationReason.Error) {
                System.err.println("[" + this.role + "] Error Code: " + e.getErrorCode());
                System.err.println("[" + this.role + "] Error Details: " + e.getErrorDetails());
                System.err.println("[" + this.role + "] Note: If you see authentication errors, check your Azure subscription key and region.");
            }

            isRecognizing = false;
        });
    }

    /**
     * Public method to feed audio data from TutorialSpeaker
     * This method is called repeatedly (every ~20ms) with small audio chunks
     *
     * @param buffer PCM audio data (16-bit, 8kHz, Mono)
     */
    public void writeAudio(byte[] buffer) {
        if (this.audioStream != null && buffer != null && buffer.length > 0) {
            try {
                // Push audio data to Azure SDK
                this.audioStream.write(buffer);
            } catch (Exception e) {
                System.err.println("[" + this.role + "] Error writing audio to stream: " + e.getMessage());
            }
        }
    }

    /**
     * Start continuous recognition
     * This method starts the asynchronous recognition process
     */
    public void startTranscription() {
        if (this.speechRecognizer != null && !isRecognizing) {
            try {
                System.out.println("[" + this.role + "] Starting speech recognition...");

                // Start continuous recognition (non-blocking)
                this.speechRecognizer.startContinuousRecognitionAsync().get();
                isRecognizing = true;

                System.out.println("[" + this.role + "] Speech recognition is now active.");

            } catch (InterruptedException | ExecutionException e) {
                System.err.println("[" + this.role + "] Failed to start recognition: " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    /**
     * Stop recognition and release all resources
     * This method should be called when the call ends
     */
    public void stopTranscription() {
        if (this.speechRecognizer != null && isRecognizing) {
            try {
                System.out.println("[" + this.role + "] Stopping speech recognition...");

                // Stop continuous recognition
                this.speechRecognizer.stopContinuousRecognitionAsync().get();
                isRecognizing = false;

                System.out.println("[" + this.role + "] Speech recognition stopped.");

            } catch (InterruptedException | ExecutionException e) {
                System.err.println("[" + this.role + "] Error stopping recognition: " + e.getMessage());
                e.printStackTrace();
            }
        }

        // *** 新增：在這裡寫入檔案，這時 UCID 已經確定 ***
        writeBufferToFiles();

        // Clean up resources
        cleanup();
    }

    /**
     * 將暫存的文字寫入檔案
     * 這個方法在 stopTranscription 時被呼叫，這時 UCID 已經確定
     */
    private void writeBufferToFiles() {
        try {
            System.out.println("[" + this.role + "] 💾 開始寫入暫存的文字紀錄...");
            System.out.println("[" + this.role + "] 使用 callId: " + this.callId);

            // 解析 callId: "UCID-extension-role" -> 取得 UCID 和 extension
            String[] parts = this.callId.split("-");
            String ucid = parts[0];
            String extension = parts[1];

            // 取得當前時間
            Date now = new Date();
            String timeHHmmss = new SimpleDateFormat("HHmmss").format(now);
            String dateYYMMDD = new SimpleDateFormat("yyMMdd").format(now);

            // 個別檔案: {role}_{extension}_{YYMMDD}_{HHMMSS}_UCID-{ucid}.txt
            String transcriptFilePath = "recording/txt/" + this.role + "_" + extension + "_" + dateYYMMDD + "_" + timeHHmmss + "_UCID-" + ucid + ".txt";

            // 寫入個別的 transcript 檔案
            try (FileWriter fw = new FileWriter(transcriptFilePath)) {
                fw.write(transcriptBuffer.toString());
                System.out.println("[" + this.role + "] ✅ Transcript 已儲存: " + transcriptFilePath);
            } catch (IOException e) {
                System.err.println("[" + this.role + "] ❌ 寫入 transcript 失敗: " + e.getMessage());
            }

            System.out.println("[" + this.role + "] 共寫入 " + transcriptBuffer.length() + " 個字元");

        } catch (Exception e) {
            System.err.println("[" + this.role + "] ❌ 寫入檔案時發生錯誤: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Release all Azure SDK resources
     */
    private void cleanup() {
        try {
            if (this.speechRecognizer != null) {
                this.speechRecognizer.close();
                this.speechRecognizer = null;
            }

            if (this.audioStream != null) {
                this.audioStream.close();
                this.audioStream = null;
            }

            System.out.println("[" + this.role + "] Azure Speech resources cleaned up.");

        } catch (Exception e) {
            System.err.println("[" + this.role + "] Error during cleanup: " + e.getMessage());
        }
    }

    /**
     * 更新 Call ID（當 UCID 從 UNKNOWN 變成實際值時使用）
     * 由於改用 buffer 方式，可以隨時更新 callId
     *
     * @param newCallId 新的 Call ID（包含正確的 UCID）
     */
    public void updateCallId(String newCallId) {
        this.callId = newCallId;

        // 從 callId 解析出 UCID (格式: "UCID-extension-role")
        try {
            String[] parts = newCallId.split("-");
            if (parts.length >= 1) {
                this.ucid = parts[0];
                System.out.println("[" + this.role + "] ✅ Call ID 已更新為: " + newCallId + ", UCID: " + this.ucid);
            }
        } catch (Exception e) {
            System.err.println("[" + this.role + "] ⚠️ 無法從 callId 解析 UCID: " + e.getMessage());
        }
    }

    /**
     * Get the role of this transcriber
     *
     * @return "customer" or "agent"
     */
    public String getRole() {
        return this.role;
    }

    /**
     * Check if recognition is currently active
     *
     * @return true if recognition is running
     */
    public boolean isRecognizing() {
        return this.isRecognizing;
    }

    /**
     * Push recognized text to main process via HTTP callback
     *
     * @param text The recognized text to push
     */
    private void pushToWebFrontend(String text) {
        if (this.extension == null) {
            System.out.println("[STT-HTTP] ⚠️ Extension 為 null，無法推送訊息");
            return;
        }

        try {
            // Create JSON payload with UCID for line tracking
            String jsonPayload = String.format(
                "{\"extension\":\"%s\",\"role\":\"%s\",\"text\":\"%s\",\"ucid\":\"%s\"}",
                this.extension,
                this.role,
                text.replace("\"", "\\\""),
                this.ucid != null ? this.ucid : "unknown"
            );

            // Send HTTP POST request to main process
            URL url = new URL(CALLBACK_URL);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                byte[] input = jsonPayload.getBytes(StandardCharsets.UTF_8);
                os.write(input, 0, input.length);
            }

            int responseCode = conn.getResponseCode();
            if (responseCode == HttpURLConnection.HTTP_OK) {
                System.out.println("[STT-HTTP] ✅ 已推送 STT 訊息到主進程 - 分機 " + this.extension + " (" + this.role + "): " + text);
            } else {
                System.err.println("[STT-HTTP] ❌ HTTP 回應錯誤: " + responseCode);
            }

        } catch (Exception ex) {
            System.err.println("[STT-HTTP] ❌ 推送 STT 訊息失敗: " + ex.getMessage());
        }
    }
}
