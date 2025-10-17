package com.example.jtapi_develop.service;

import com.microsoft.cognitiveservices.speech.*;
import com.microsoft.cognitiveservices.speech.audio.AudioConfig;

import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Semaphore;

/**
 * 負責處理立體聲 WAV 檔案的批次語音轉文字。
 * 使用標準的 SpeechRecognizer 處理立體聲檔案的左右聲道。
 *
 * 注意：由於 Azure Speech SDK 的 Diarization 功能在標準 SDK 中支援有限，
 * 此版本採用簡化的方法，將所有辨識結果依時間順序記錄。
 */
public class BatchSpeechToTextService {

    // Azure Speech Service 設定
    private static final String AZURE_SUBSCRIPTION_KEY = "99e48c0371e1493585bbf47549c53d07";
    private static final String AZURE_REGION = "eastus";

    /**
     * 對指定的立體聲 WAV 檔案進行語音辨識，並將結果存檔。
     * @param wavFilePath   來源 WAV 檔案的完整路徑
     * @param outputTxtPath 輸出 TXT 檔案的完整路徑
     */
    public void transcribeStereoWav(String wavFilePath, String outputTxtPath) {
        System.out.println("[BatchSTT] 開始處理檔案: " + wavFilePath);
        System.out.println("[BatchSTT] 輸出路徑: " + outputTxtPath);

        try {
            // 1. 設定 Azure Speech 配置
            SpeechConfig speechConfig = SpeechConfig.fromSubscription(AZURE_SUBSCRIPTION_KEY, AZURE_REGION);
            speechConfig.setSpeechRecognitionLanguage("zh-TW");

            // 2. 設定音訊輸入
            AudioConfig audioConfig = AudioConfig.fromWavFileInput(wavFilePath);

            // 3. 建立語音辨識器
            SpeechRecognizer recognizer = new SpeechRecognizer(speechConfig, audioConfig);

            // 用於存放辨識結果
            List<String> transcriptLines = new ArrayList<>();
            SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS");

            // 4. 設定事件處理器 - 當辨識到一段語音時觸發
            recognizer.recognized.addEventListener((s, e) -> {
                if (e.getResult().getReason() == ResultReason.RecognizedSpeech) {
                    String text = e.getResult().getText();
                    if (text != null && !text.trim().isEmpty()) {
                        String timestamp = timeFormat.format(new Date());
                        String line = "[" + timestamp + "] " + text;
                        transcriptLines.add(line);
                        System.out.println("[BatchSTT] 辨識: " + line);
                    }
                }
            });

            // 使用 Semaphore 來等待辨識完成
            Semaphore stopRecognitionSemaphore = new Semaphore(0);

            // 5. 設定會話結束事件
            recognizer.sessionStopped.addEventListener((s, e) -> {
                System.out.println("[BatchSTT] 辨識作業階段結束。");
                stopRecognitionSemaphore.release();
            });

            // 6. 設定取消事件
            recognizer.canceled.addEventListener((s, e) -> {
                System.err.println("[BatchSTT] 辨識被取消: " + e.getReason());
                if (e.getReason() == CancellationReason.Error) {
                    System.err.println("  錯誤碼: " + e.getErrorCode());
                    System.err.println("  錯誤細節: " + e.getErrorDetails());
                }
                stopRecognitionSemaphore.release();
            });

            // 7. 開始連續辨識 (會處理整個檔案)
            System.out.println("[BatchSTT] 開始連續辨識...");
            recognizer.startContinuousRecognitionAsync().get();

            // 8. 等待直到 sessionStopped 事件被觸發
            stopRecognitionSemaphore.acquire();

            // 9. 停止辨識
            recognizer.stopContinuousRecognitionAsync().get();

            // 10. 釋放資源
            recognizer.close();
            audioConfig.close();
            speechConfig.close();

            // 11. 格式化並寫入檔案
            StringBuilder outputContent = new StringBuilder();
            outputContent.append("=== 立體聲錄音轉錄結果 ===\n");
            outputContent.append("檔案: ").append(wavFilePath).append("\n");
            outputContent.append("時間: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append("\n");
            outputContent.append("=========================\n\n");

            if (transcriptLines.isEmpty()) {
                outputContent.append("(無法辨識任何語音內容)\n");
                System.out.println("[BatchSTT] ⚠️ 警告：沒有辨識到任何語音內容");
            } else {
                for (String line : transcriptLines) {
                    outputContent.append(line).append("\n");
                }
                System.out.println("[BatchSTT] ✅ 成功辨識 " + transcriptLines.size() + " 段語音");
            }

            // 12. 寫入檔案
            try (FileWriter writer = new FileWriter(outputTxtPath)) {
                writer.write(outputContent.toString());
                System.out.println("[BatchSTT] ✅ 轉錄文字成功儲存至: " + outputTxtPath);
            }

        } catch (Exception ex) {
            System.err.println("[BatchSTT] ❌ 轉錄失敗: " + ex.getMessage());
            ex.printStackTrace();
        }
    }
}

