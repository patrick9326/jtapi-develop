package com.example.jtapi_develop.media;

import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;
// import com.example.jtapi_develop.service.BatchSpeechToTextService; // 已停用批次 STT

public class WavMerger {

    private static final String RECORDING_DIR = "recording/wav";

    /**
     * 合併同一個 UCID 的所有 WAV 檔案（支援 Hold/Unhold 產生的多個片段）
     * - 收集所有同 UCID 的 agent 和 customer 檔案
     * - 按時間排序
     * - 依序串接成一個完整的立體聲檔案（agent=左聲道，customer=右聲道）
     *
     * @param ucid 通話的 UCID
     * @param extension 分機號碼
     */
    public static void mergeCallRecordings(String ucid, String extension) {
        try {
            File recordingDir = new File(RECORDING_DIR);
            if (!recordingDir.exists()) {
                System.err.println("[WavMerger] 錄音目錄不存在: " + RECORDING_DIR);
                return;
            }

            System.out.println("[WavMerger] ========================================");
            System.out.println("[WavMerger] 開始合併 UCID: " + ucid + ", 分機: " + extension);

            // 找出所有包含此 UCID 的檔案
            File[] files = recordingDir.listFiles((dir, name) ->
                name.contains("UCID-" + ucid) && name.endsWith(".wav") && !name.startsWith("remix_")
            );

            if (files == null || files.length == 0) {
                System.out.println("[WavMerger] 沒有找到 UCID " + ucid + " 的錄音檔案");
                return;
            }

            System.out.println("[WavMerger] 找到 " + files.length + " 個錄音檔案:");
            for (File file : files) {
                System.out.println("[WavMerger]   - " + file.getName());
            }

            // 分類並排序 agent 和 customer 檔案（按時間戳記）
            List<File> agentFiles = new ArrayList<>();
            List<File> customerFiles = new ArrayList<>();

            for (File file : files) {
                String name = file.getName();
                if (name.startsWith("agent_") && name.contains(extension)) {
                    agentFiles.add(file);
                } else if (name.startsWith("customer_") && name.contains(extension)) {
                    customerFiles.add(file);
                }
            }

            // 按檔名排序（檔名包含時間戳記，所以按字母順序即可）
            agentFiles.sort(Comparator.comparing(File::getName));
            customerFiles.sort(Comparator.comparing(File::getName));

            System.out.println("[WavMerger] Agent 檔案數量: " + agentFiles.size());
            System.out.println("[WavMerger] Customer 檔案數量: " + customerFiles.size());

            if (agentFiles.isEmpty() && customerFiles.isEmpty()) {
                System.out.println("[WavMerger] 沒有找到可合併的檔案");
                return;
            }

            // 生成輸出檔名: {分機}_{YYMMDD_HHMMSS}_{UCID}.wav
            String timestamp = new SimpleDateFormat("yyMMdd_HHmmss").format(new Date());
            String outputFileName = extension + "_" + timestamp + "_" + ucid + ".wav";
            File outputFile = new File(RECORDING_DIR, outputFileName);

            // 執行合併
            if (!agentFiles.isEmpty() && !customerFiles.isEmpty()) {
                // 串接所有 agent 和 customer 檔案，然後合併成立體聲
                mergeStereoMultipleFiles(agentFiles, customerFiles, outputFile);
                System.out.println("[WavMerger] ✅ 合併完成: " + outputFileName);
                System.out.println("[WavMerger] 已合併 " + agentFiles.size() + " 個 agent 片段 + " + customerFiles.size() + " 個 customer 片段");
            } else if (!agentFiles.isEmpty()) {
                // 只有 agent，串接後轉成左聲道
                concatenateAndConvertToStereo(agentFiles, outputFile, true);
                System.out.println("[WavMerger] ✅ 只有 agent，已串接並轉換: " + outputFileName);
            } else {
                // 只有 customer，串接後轉成右聲道
                concatenateAndConvertToStereo(customerFiles, outputFile, false);
                System.out.println("[WavMerger] ✅ 只有 customer，已串接並轉換: " + outputFileName);
            }

            System.out.println("[WavMerger] ========================================");

        } catch (Exception e) {
            System.err.println("[WavMerger] 合併失敗: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 串接多個 agent 和 customer 檔案，然後合併成立體聲
     * agent=左聲道，customer=右聲道
     */
    private static void mergeStereoMultipleFiles(List<File> agentFiles, List<File> customerFiles, File outputFile) throws Exception {
        System.out.println("[WavMerger] 開始串接並合併多個片段...");

        // 串接所有 agent 檔案
        byte[] agentData = concatenateWavFiles(agentFiles);
        System.out.println("[WavMerger] Agent 總長度: " + agentData.length + " bytes");

        // 串接所有 customer 檔案
        byte[] customerData = concatenateWavFiles(customerFiles);
        System.out.println("[WavMerger] Customer 總長度: " + customerData.length + " bytes");

        // 合併成立體聲
        AudioInputStream agentStream = agentFiles.get(0).exists() ? AudioSystem.getAudioInputStream(agentFiles.get(0)) : null;
        if (agentStream == null) {
            throw new IOException("無法讀取 agent 檔案格式");
        }

        AudioFormat monoFormat = agentStream.getFormat();
        agentStream.close();

        // 建立立體聲格式
        AudioFormat stereoFormat = new AudioFormat(
            monoFormat.getEncoding(),
            monoFormat.getSampleRate(),
            monoFormat.getSampleSizeInBits(),
            2, // 2 聲道
            monoFormat.getFrameSize() * 2,
            monoFormat.getFrameRate(),
            monoFormat.isBigEndian()
        );

        // 使用較長的音訊作為基準
        int maxLength = Math.max(agentData.length, customerData.length);
        byte[] stereoData = new byte[maxLength * 2];

        // 交錯合併（agent=左，customer=右）
        int bytesPerSample = monoFormat.getSampleSizeInBits() / 8;
        for (int i = 0; i < maxLength; i += bytesPerSample) {
            // 左聲道 (agent)
            for (int j = 0; j < bytesPerSample; j++) {
                stereoData[i * 2 + j] = (i + j < agentData.length) ? agentData[i + j] : 0;
            }
            // 右聲道 (customer)
            for (int j = 0; j < bytesPerSample; j++) {
                stereoData[i * 2 + bytesPerSample + j] = (i + j < customerData.length) ? customerData[i + j] : 0;
            }
        }

        // 寫入檔案
        ByteArrayInputStream bais = new ByteArrayInputStream(stereoData);
        AudioInputStream stereoStream = new AudioInputStream(bais, stereoFormat, stereoData.length / stereoFormat.getFrameSize());
        AudioSystem.write(stereoStream, AudioFileFormat.Type.WAVE, outputFile);

        stereoStream.close();
        System.out.println("[WavMerger] 立體聲檔案已儲存");

        // ==================【已停用】==================
        // 觸發後續的批次語音轉文字服務 (已停用，改用即時 STT)
        // triggerBatchStt(outputFile);
        // ===============================================
    }

    /**
     * 串接多個 WAV 檔案的音訊資料（只串接 PCM data，不包含 header）
     */
    private static byte[] concatenateWavFiles(List<File> files) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        for (File file : files) {
            AudioInputStream audioStream = AudioSystem.getAudioInputStream(file);
            byte[] audioData = audioStream.readAllBytes();
            output.write(audioData);
            audioStream.close();
            System.out.println("[WavMerger]   串接片段: " + file.getName() + " (" + audioData.length + " bytes)");
        }

        return output.toByteArray();
    }

    /**
     * 串接多個檔案後轉成立體聲（只填充左或右聲道）
     */
    private static void concatenateAndConvertToStereo(List<File> files, File outputFile, boolean isLeft) throws Exception {
        System.out.println("[WavMerger] 串接 " + files.size() + " 個檔案並轉換為立體聲...");

        // 串接所有檔案
        byte[] monoData = concatenateWavFiles(files);

        // 取得音訊格式
        AudioInputStream inputStream = AudioSystem.getAudioInputStream(files.get(0));
        AudioFormat monoFormat = inputStream.getFormat();
        inputStream.close();

        AudioFormat stereoFormat = new AudioFormat(
            monoFormat.getEncoding(),
            monoFormat.getSampleRate(),
            monoFormat.getSampleSizeInBits(),
            2,
            monoFormat.getFrameSize() * 2,
            monoFormat.getFrameRate(),
            monoFormat.isBigEndian()
        );

        byte[] stereoData = new byte[monoData.length * 2];

        int bytesPerSample = monoFormat.getSampleSizeInBits() / 8;
        for (int i = 0; i < monoData.length; i += bytesPerSample) {
            if (isLeft) {
                // 填充左聲道
                for (int j = 0; j < bytesPerSample; j++) {
                    stereoData[i * 2 + j] = monoData[i + j];
                }
            } else {
                // 填充右聲道
                for (int j = 0; j < bytesPerSample; j++) {
                    stereoData[i * 2 + bytesPerSample + j] = monoData[i + j];
                }
            }
        }

        ByteArrayInputStream bais = new ByteArrayInputStream(stereoData);
        AudioInputStream stereoStream = new AudioInputStream(bais, stereoFormat, stereoData.length / stereoFormat.getFrameSize());
        AudioSystem.write(stereoStream, AudioFileFormat.Type.WAVE, outputFile);

        stereoStream.close();
        System.out.println("[WavMerger] 立體聲檔案已儲存");

        // ==================【已停用】==================
        // 觸發後續的批次語音轉文字服務 (已停用，改用即時 STT)
        // triggerBatchStt(outputFile);
        // ===============================================
    }

    /**
     * 觸發批次 STT 服務。(已停用)
     *
     * 註: 此功能已停用，因為現在改用即時 STT (在錄音時同步辨識)
     * 不再需要錄音結束後批次轉換
     *
     * @param mergedWavFile 合併後的 WAV 檔案物件
     * @deprecated 已停用，改用即時 STT
     */
    @Deprecated
    private static void triggerBatchStt(File mergedWavFile) {
        // 此方法已停用
        System.out.println("[WavMerger] ⚠️ triggerBatchStt 已停用，改用即時 STT");

        /* 原始程式碼已註解
        try {
            String ucid = extractUcidFromFileName(mergedWavFile.getName());
            String extension = extractExtensionFromFileName(mergedWavFile.getName());

            if (ucid != null && extension != null) {
                // 依照格式建立 TXT 檔名與路徑
                String txtFileName = extension + "_STT_" + ucid + ".txt";
                File txtOutputFile = new File(mergedWavFile.getParent(), txtFileName);

                System.out.println("[WavMerger] ▶️ 準備觸發批次 STT 服務，輸出至: " + txtOutputFile.getName());

                BatchSpeechToTextService sttService = new BatchSpeechToTextService();

                // 使用新的執行緒來執行，避免阻擋主要程式
                new Thread(() -> {
                    sttService.transcribeStereoWav(mergedWavFile.getAbsolutePath(), txtOutputFile.getAbsolutePath());
                }).start();

            } else {
                System.err.println("[WavMerger] ⚠️ 無法從檔名解析 UCID 或分機號碼，跳過 STT 服務。");
            }
        } catch (Exception e) {
            System.err.println("[WavMerger] ❌ 觸發批次 STT 服務失敗: " + e.getMessage());
            e.printStackTrace();
        }
        */
    }

    /**
     * 從合併後的檔名解析出 UCID。(已停用)
     * 檔名格式: {extension}_{timestamp}_{ucid}.wav
     * @deprecated 此方法僅供 triggerBatchStt 使用，已停用
     */
    @Deprecated
    private static String extractUcidFromFileName(String fileName) {
        String[] parts = fileName.replace(".wav", "").split("_");
        if (parts.length >= 3) {
            return parts[parts.length - 1]; // UCID 是最後一部分
        }
        return null;
    }

    /**
     * 從合併後的檔名解析出分機號碼。(已停用)
     * @deprecated 此方法僅供 triggerBatchStt 使用，已停用
     */
    @Deprecated
    private static String extractExtensionFromFileName(String fileName) {
        String[] parts = fileName.split("_");
        if (parts.length > 0) {
            return parts[0]; // 分機號碼是第一部分
        }
        return null;
    }
}
