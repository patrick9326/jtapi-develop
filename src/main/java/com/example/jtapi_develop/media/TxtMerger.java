package com.example.jtapi_develop.media;

import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TxtMerger {

    private static final String RECORDING_DIR = "recording/txt";

    // 時間戳記格式: [10:25:12.798]
    private static final Pattern TIMESTAMP_PATTERN = Pattern.compile("^\\[(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})\\]");

    /**
     * 代表一行轉錄文字，包含時間戳記
     */
    private static class TranscriptLine implements Comparable<TranscriptLine> {
        long timestampMillis;  // 轉換成毫秒，用於排序
        String fullLine;       // 完整的一行內容，例如 "[10:25:12.798] agent: 第一次。"

        public TranscriptLine(String fullLine) {
            this.fullLine = fullLine;
            parseTimestamp(fullLine);
        }

        private void parseTimestamp(String line) {
            Matcher matcher = TIMESTAMP_PATTERN.matcher(line);
            if (matcher.find()) {
                int hour = Integer.parseInt(matcher.group(1));
                int minute = Integer.parseInt(matcher.group(2));
                int second = Integer.parseInt(matcher.group(3));
                int millis = Integer.parseInt(matcher.group(4));

                this.timestampMillis = (hour * 3600000L) + (minute * 60000L) + (second * 1000L) + millis;
            } else {
                // 如果沒有時間戳記，設為最大值（排到最後）
                this.timestampMillis = Long.MAX_VALUE;
            }
        }

        @Override
        public int compareTo(TranscriptLine other) {
            return Long.compare(this.timestampMillis, other.timestampMillis);
        }
    }

    /**
     * 合併同一個 UCID 的所有 TXT 檔案（按時間戳記排序）
     *
     * @param ucid 通話的 UCID
     * @param extension 分機號碼
     * @return 合併後的檔案路徑，如果失敗則返回 null
     */
    public static String mergeCallTranscripts(String ucid, String extension) {
        try {
            File recordingDir = new File(RECORDING_DIR);
            if (!recordingDir.exists()) {
                System.err.println("[TxtMerger] 轉錄目錄不存在: " + RECORDING_DIR);
                return null;
            }

            System.out.println("[TxtMerger] ========================================");
            System.out.println("[TxtMerger] 開始合併 UCID: " + ucid + ", 分機: " + extension);

            // 找出所有包含此 UCID 的檔案
            File[] files = recordingDir.listFiles((dir, name) ->
                name.contains("UCID-" + ucid) && name.endsWith(".txt") && name.contains(extension)
            );

            if (files == null || files.length == 0) {
                System.out.println("[TxtMerger] 沒有找到 UCID " + ucid + " 的轉錄檔案");
                return null;
            }

            System.out.println("[TxtMerger] 找到 " + files.length + " 個轉錄檔案:");
            for (File file : files) {
                System.out.println("[TxtMerger]   - " + file.getName());
            }

            // 分類 agent 和 customer 檔案
            List<File> agentFiles = new ArrayList<>();
            List<File> customerFiles = new ArrayList<>();

            for (File file : files) {
                String name = file.getName();
                if (name.startsWith("agent_")) {
                    agentFiles.add(file);
                } else if (name.startsWith("customer_")) {
                    customerFiles.add(file);
                }
            }

            // 按檔名排序
            agentFiles.sort(Comparator.comparing(File::getName));
            customerFiles.sort(Comparator.comparing(File::getName));

            System.out.println("[TxtMerger] Agent 檔案數量: " + agentFiles.size());
            System.out.println("[TxtMerger] Customer 檔案數量: " + customerFiles.size());

            if (agentFiles.isEmpty() && customerFiles.isEmpty()) {
                System.out.println("[TxtMerger] 沒有找到可合併的檔案");
                return null;
            }

            // *** 核心修改：將所有內容讀取到 List，並按時間戳記排序 ***
            List<TranscriptLine> allLines = new ArrayList<>();

            // 讀取所有 agent 檔案
            for (File agentFile : agentFiles) {
                List<String> lines = Files.readAllLines(agentFile.toPath());
                for (String line : lines) {
                    if (!line.trim().isEmpty()) {
                        allLines.add(new TranscriptLine(line));
                    }
                }
                System.out.println("[TxtMerger]   已讀取: " + agentFile.getName() + " (" + lines.size() + " 行)");
            }

            // 讀取所有 customer 檔案
            for (File customerFile : customerFiles) {
                List<String> lines = Files.readAllLines(customerFile.toPath());
                for (String line : lines) {
                    if (!line.trim().isEmpty()) {
                        allLines.add(new TranscriptLine(line));
                    }
                }
                System.out.println("[TxtMerger]   已讀取: " + customerFile.getName() + " (" + lines.size() + " 行)");
            }

            // *** 按時間戳記排序 ***
            Collections.sort(allLines);
            System.out.println("[TxtMerger] 總共 " + allLines.size() + " 行，已按時間排序");

            // 生成輸出檔名: {分機}_{YYMMDD}_{HHMMSS}_{UCID}.txt
            String timestamp = new SimpleDateFormat("yyMMdd_HHmmss").format(new Date());
            String outputFileName = extension + "_" + timestamp + "_" + ucid + ".txt";
            File outputFile = new File(RECORDING_DIR, outputFileName);

            // 寫入排序後的內容
            try (FileWriter writer = new FileWriter(outputFile)) {
                for (TranscriptLine line : allLines) {
                    writer.write(line.fullLine);
                    writer.write("\n");
                }
                // 強制刷新緩衝區到磁碟
                writer.flush();
            }

            System.out.println("[TxtMerger] ✅ 合併完成: " + outputFileName);
            System.out.println("[TxtMerger] 📁 檔案路徑: " + outputFile.getAbsolutePath());
            System.out.println("[TxtMerger] 📊 檔案大小: " + outputFile.length() + " bytes");
            System.out.println("[TxtMerger] ========================================");

            // 返回合併後的檔案完整路徑
            return outputFile.getAbsolutePath();

        } catch (Exception e) {
            System.err.println("[TxtMerger] 合併失敗: " + e.getMessage());
            e.printStackTrace();
            return null;
        }
    }
}
