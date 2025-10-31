package com.example.jtapi_develop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * DMCC 錄音服務 - 負責管理 DMCC Softphone 外部進程的啟動和停止
 *
 * 這個服務會為每個分機啟動兩個獨立的 Java 外部進程:
 * - customer: 錄製對方聲音 (ALL_BUT_MAIN_STATION)
 * - agent: 錄製本地聲音 (MAIN_STATION_ONLY)
 *
 * 外部進程隔離方案 + 心跳監測機制:
 * - 每個 Softphone 實例運行在獨立的 JVM 中，完全隔離避免資源共享
 * - 主進程定期發送心跳，子進程監測心跳，超時自動清理並退出
 */
@Service
public class DmccRecordingService {

    private static final Logger logger = LoggerFactory.getLogger(DmccRecordingService.class);

    // *** 重要修改：儲存外部 Process 而不是 Thread ***
    private final ConcurrentHashMap<String, Process> activeProcesses = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> activeHeartbeatIds = new ConcurrentHashMap<>();

    // *** 重要新增：用於心跳的排程執行緒池 ***
    private final ScheduledExecutorService heartbeatScheduler = Executors.newSingleThreadScheduledExecutor();

    // DMCC 連線設定 (應該從 application.properties 讀取會更好)
    private static final String CALL_SERVER = "192.168.88.51";
    private static final String CMAPI_SERVER_IP = "192.168.88.43";
    private static final String CMAPI_USERNAME = "ctiuser";
    private static final String CMAPI_PASSWORD = "Avaya123!";
    private static final String CMAPI_PORT = "4721";

    // Azure Speech 設定
    private static final String AZURE_SUBSCRIPTION_KEY = "99e48c0371e1493585bbf47549c53d07";
    private static final String AZURE_REGION = "eastus";

    // OpenAI 設定（從 application.properties 注入）
    @Value("${openai.enabled:false}")
    private boolean openaiEnabled;

    @Value("${openai.api.key:}")
    private String openaiApiKey;

    @Value("${openai.model.name:gpt-4}")
    private String openaiModelName;

    @Value("${openai.api.endpoint:https://nse-ce.openai.azure.com}")
    private String openaiApiEndpoint;

    @Value("${openai.api.version:2023-07-01-preview}")
    private String openaiApiVersion;

    /**
     * *** 重要新增：初始化服務時，啟動心跳排程 ***
     */
    @PostConstruct
    public void init() {
        // 每 15 秒執行一次心跳更新任務
        heartbeatScheduler.scheduleAtFixedRate(this::sendHeartbeats, 0, 15, TimeUnit.SECONDS);
        logger.info("DMCC Heartbeat scheduler started.");

        // 除錯：顯示 OpenAI 設定是否成功注入
        System.out.println("\n=== DmccRecordingService 初始化完成 ===");
        System.out.println("[DmccRecordingService] 🔑 OpenAI API Key: " + (openaiApiKey != null && !openaiApiKey.isEmpty() ? "已設定 (長度: " + openaiApiKey.length() + ")" : "未設定"));
        System.out.println("[DmccRecordingService] 🤖 OpenAI Enabled: " + openaiEnabled);
        System.out.println("[DmccRecordingService] 🧠 OpenAI Model: " + openaiModelName);
        System.out.println("[DmccRecordingService] 🌐 OpenAI Endpoint: " + openaiApiEndpoint);
        System.out.println("[DmccRecordingService] 📌 OpenAI API Version: " + openaiApiVersion);
        System.out.println("==========================================\n");
    }

    /**
     * *** 重要新增：應用程式關閉時，清理資源 ***
     */
    @PreDestroy
    public void onDestroy() {
        logger.info("Shutting down DmccRecordingService...");
        stopAllRecordings();
        heartbeatScheduler.shutdownNow();
    }

    /**
     * *** 重要新增：發送心跳的方法 ***
     */
    private void sendHeartbeats() {
        if (activeHeartbeatIds.isEmpty()) {
            return;
        }
        Path heartbeatDir = Paths.get(System.getProperty("java.io.tmpdir"), "dmcc_heartbeat");
        try {
            Files.createDirectories(heartbeatDir);
            for (String heartbeatId : activeHeartbeatIds.values()) {
                Path heartbeatFile = heartbeatDir.resolve(heartbeatId + ".hb");
                // 寫入當前時間戳來更新檔案的 "lastModified" 時間
                String timestamp = String.valueOf(System.currentTimeMillis());
                Files.write(heartbeatFile, timestamp.getBytes(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            }
        } catch (IOException e) {
            logger.error("Failed to send heartbeats", e);
        }
    }

    /**
     * 為指定分機啟動雙軌錄音
     *
     * @param extension 分機號碼
     * @param password 分機密碼
     * @return 是否成功啟動
     */
    public boolean startRecording(String extension, String password) {
        System.out.println("\n=== DMCC 錄音啟動 ===");
        System.out.println("[DMCC] 🎯 開始為分機 " + extension + " 啟動雙軌錄音 (外部進程模式)");
        logger.info("Starting DMCC recording for extension: {}", extension);

        try {
            // 檢查是否已經在錄音
            if (isRecording(extension)) {
                System.out.println("[DMCC] ⚠️ 分機 " + extension + " 已經在錄音中，跳過啟動");
                return true;
            }

            // 啟動 customer (對方聲音)
            System.out.println("[DMCC] 🔴 啟動 customer 錄音外部進程 (對方聲音)...");
            boolean customerStarted = startDmccInstance(extension, password, "customer", "ALL_BUT_MAIN_STATION", "4");

            // 啟動 agent (本地聲音)
            System.out.println("[DMCC] 🔵 啟動 agent 錄音外部進程 (本地聲音)...");
            boolean agentStarted = startDmccInstance(extension, password, "agent", "MAIN_STATION_ONLY", "5");

            if (customerStarted && agentStarted) {
                System.out.println("[DMCC] ✅ 分機 " + extension + " 雙軌錄音啟動成功！");
                System.out.println("[DMCC] 📁 WAV檔案將儲存在: C:\\temp\\");
                System.out.println("[DMCC] 📄 STT文字檔將儲存在專案根目錄");
                System.out.println("[DMCC] 💓 心跳監測已啟動，子進程會自動監測主進程狀態");
                logger.info("Successfully started both customer and agent recording for extension: {}", extension);
                return true;
            } else {
                System.out.println("[DMCC] ❌ 分機 " + extension + " 錄音啟動失敗 (customer:" + customerStarted + ", agent:" + agentStarted + ")");
                logger.error("Failed to start recording for extension: {}", extension);
                // 如果一個失敗，停止另一個
                stopRecording(extension);
                return false;
            }

        } catch (Exception e) {
            System.out.println("[DMCC] 💥 分機 " + extension + " 錄音啟動異常: " + e.getMessage());
            logger.error("Error starting DMCC recording for extension: {}", extension, e);
            e.printStackTrace();
            return false;
        }
    }

    /**
     * 停止指定分機的錄音
     *
     * @param extension 分機號碼
     */
    /**
     * 停止指定分機的錄音（優雅關閉版本）
     *
     * 流程：
     * 1. 發送關閉信號檔案給子進程
     * 2. 等待子進程自行執行 cleanup() 並退出（最多等 15 秒）
     * 3. 如果超時，才強制終止
     */
    public void stopRecording(String extension) {
        System.out.println("\n=== DMCC 錄音停止 (優雅關閉) ===");
        System.out.println("[DMCC] 🛑 停止分機 " + extension + " 的錄音...");
        logger.info("Stopping DMCC recording for extension: {}", extension);

        String[] roles = {"customer", "agent"};
        for (String role : roles) {
            String processKey = extension + "-" + role;
            Process process = activeProcesses.remove(processKey);
            String heartbeatId = activeHeartbeatIds.remove(processKey);

            if (process != null && process.isAlive()) {
                System.out.println("[DMCC] 📤 向 " + role + " 進程發送優雅關閉信號...");

                // *** 優雅關閉：創建關閉信號檔案 ***
                if (heartbeatId != null) {
                    try {
                        Path heartbeatDir = Paths.get(System.getProperty("java.io.tmpdir"), "dmcc_heartbeat");
                        Files.createDirectories(heartbeatDir); // 確保目錄存在

                        Path shutdownFile = heartbeatDir.resolve(heartbeatId + ".shutdown");
                        // *** 使用 SYNC 強制刷新到磁碟，避免緩存延遲 ***
                        Files.write(shutdownFile, "shutdown".getBytes(),
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.SYNC);
                        System.out.println("[DMCC] ✅ 關閉信號已發送: " + shutdownFile);
                        System.out.println("[DMCC] 🔍 檔案是否存在: " + Files.exists(shutdownFile));
                        System.out.println("[DMCC] 🔍 檔案大小: " + Files.size(shutdownFile) + " bytes");

                        // 等待子進程自行關閉（最多 1 秒）
                        System.out.println("[DMCC] ⏳ 等待 " + role + " 進程自行清理並退出...");
                        boolean terminated = process.waitFor(1, TimeUnit.SECONDS);

                        if (terminated) {
                            System.out.println("[DMCC] ✅ " + role + " 進程已優雅退出");
                            logger.info("{} process terminated gracefully for extension: {}", role, extension);
                        } else {
                            System.out.println("[DMCC] ⚠️ " + role + " 進程未在 1 秒內退出，執行強制終止");
                            process.destroyForcibly();
                            process.waitFor(1, TimeUnit.SECONDS);
                        }

                        // 清理關閉信號檔案
                        Files.deleteIfExists(shutdownFile);

                    } catch (IOException e) {
                        logger.error("Failed to create shutdown signal file", e);
                        // 失敗則直接強制終止
                        System.out.println("[DMCC] ⚠️ 無法發送關閉信號，執行強制終止");
                        process.destroy();
                    } catch (InterruptedException e) {
                        logger.warn("Interrupted while waiting for process termination", e);
                        Thread.currentThread().interrupt();
                        process.destroyForcibly();
                    }
                } else {
                    // 沒有 heartbeatId，直接強制終止
                    System.out.println("[DMCC] ⚠️ 無心跳ID，執行強制終止");
                    process.destroy();
                }

            } else {
                System.out.println("[DMCC] ⚠️ " + role + " 外部進程不存在或已停止");
            }

            // 清理心跳檔案
            if (heartbeatId != null) {
                try {
                    Path heartbeatFile = Paths.get(System.getProperty("java.io.tmpdir"), "dmcc_heartbeat", heartbeatId + ".hb");
                    Files.deleteIfExists(heartbeatFile);
                } catch (IOException e) {
                    logger.warn("Could not delete heartbeat file for {}", heartbeatId, e);
                }
            }
        }
        System.out.println("[DMCC] ✅ 分機 " + extension + " 錄音已停止");
    }

    /**
     * 啟動單個 DMCC 外部進程
     *
     * @param extension 分機號碼
     * @param password 分機密碼
     * @param role customer 或 agent
     * @param mediaContent ALL_BUT_MAIN_STATION 或 MAIN_STATION_ONLY
     * @param deviceInstance 設備實例編號
     * @return 是否成功啟動
     */
    private boolean startDmccInstance(String extension, String password, String role,
                                      String mediaContent, String deviceInstance) {
        try {
            System.out.println("[DMCC-" + role + "] 📝 建立配置檔案...");
            // 建立設定檔
            String configPath = createConfigFile(extension, password, role, mediaContent, deviceInstance);
            System.out.println("[DMCC-" + role + "] 📄 配置檔案已建立: " + configPath);

            // 產生心跳 ID
            String heartbeatId = String.format("%s-%s-%d", extension, role, System.currentTimeMillis());
            String processKey = extension + "-" + role;

            System.out.println("[DMCC-" + role + "] 🔧 建立外部進程命令...");
            System.out.println("[DMCC-" + role + "] 💓 心跳ID: " + heartbeatId);
            System.out.println("[DMCC-" + role + "] 🔑 OpenAI API Key: " + (openaiApiKey != null && !openaiApiKey.isEmpty() ? "已設定 (長度: " + openaiApiKey.length() + ")" : "未設定"));
            System.out.println("[DMCC-" + role + "] 🤖 OpenAI Enabled: " + openaiEnabled);
            System.out.println("[DMCC-" + role + "] 🧠 OpenAI Model: " + openaiModelName);
            System.out.println("[DMCC-" + role + "] 🌐 OpenAI Endpoint: " + openaiApiEndpoint);
            System.out.println("[DMCC-" + role + "] 📌 OpenAI API Version: " + openaiApiVersion);

            // --- 建立外部進程命令 ---
            // 系統屬性必須在 -cp 和 main class 之間，每個屬性是獨立的參數
            ProcessBuilder pb = new ProcessBuilder(
                "java",
                "-DOPENAI_API_KEY=" + openaiApiKey,
                "-Dopenai.enabled=" + openaiEnabled,
                "-Dopenai.model.name=" + openaiModelName,
                "-Dopenai.api.endpoint=" + openaiApiEndpoint,
                "-Dopenai.api.version=" + openaiApiVersion,
                "-cp",
                buildClasspath(),
                "com.example.jtapi_develop.dmcc.Softphone",
                configPath,
                heartbeatId
            );

            // 將子進程的輸出導向到主進程的輸出，方便除錯
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);

            System.out.println("[DMCC-" + role + "] ▶️ 啟動外部進程...");
            Process process = pb.start();

            // 立即檢查進程是否存活（不等待）
            if (!process.isAlive()) {
                System.out.println("[DMCC-" + role + "] ❌ 外部進程立即死亡！請檢查日誌輸出。");
                logger.error("DMCC {} process for extension {} died immediately", role, extension);
                return false;
            }

            System.out.println("[DMCC-" + role + "] ✅ 外部進程啟動成功！PID: " + process.pid());
            activeProcesses.put(processKey, process);
            activeHeartbeatIds.put(processKey, heartbeatId);
            logger.info("Successfully started DMCC {} process for extension: {}, PID: {}", role, extension, process.pid());
            return true;

        } catch (Exception e) {
            System.out.println("[DMCC-" + role + "] 💥 啟動失敗: " + e.getMessage());
            logger.error("Failed to start DMCC {} instance for extension: {}", role, extension, e);
            e.printStackTrace();
            return false;
        }
    }

    /**
     * *** 重要新增：建立 Classpath 的輔助方法 ***
     *
     * 包含：
     * 1. target/classes (專案類別)
     * 2. dmcc-lib/*.jar (DMCC 相關)
     * 3. lib/*.jar (其他庫)
     * 4. Maven 依賴 (Gson, OkHttp 等)
     */
    private String buildClasspath() {
        String separator = System.getProperty("path.separator"); // Windows 是 ; Linux 是 :
        StringBuilder cp = new StringBuilder();

        // 加上 target/classes 目錄，這樣才能找到 Softphone.class
        cp.append("target/classes").append(separator);

        // 加上 dmcc-lib 裡所有的 jar
        File dmccLibDir = new File("dmcc-lib");
        if (dmccLibDir.exists() && dmccLibDir.isDirectory()) {
            File[] jars = dmccLibDir.listFiles((dir, name) -> name.endsWith(".jar"));
            if (jars != null) {
                for (File jar : jars) {
                    cp.append(jar.getPath()).append(separator);
                }
            }
        }

        // 加上 lib 裡所有的 jar (如果有的話)
        File libDir = new File("lib");
        if (libDir.exists() && libDir.isDirectory()) {
            File[] jars = libDir.listFiles((dir, name) -> name.endsWith(".jar"));
            if (jars != null) {
                for (File jar : jars) {
                    cp.append(jar.getPath()).append(separator);
                }
            }
        }

        // *** 重要：加入 Maven 本地倉庫的依賴 ***
        String userHome = System.getProperty("user.home");
        String[] mavenDeps = {
            // Gson (用於 JSON 解析)
            userHome + "/.m2/repository/com/google/code/gson/gson/2.10.1/gson-2.10.1.jar",
            // OkHttp (用於 HTTP 請求)
            userHome + "/.m2/repository/com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0.jar",
            // Okio (OkHttp 的依賴)
            userHome + "/.m2/repository/com/squareup/okio/okio-jvm/3.6.0/okio-jvm-3.6.0.jar",
            // Kotlin stdlib (Okio 的依賴)
            userHome + "/.m2/repository/org/jetbrains/kotlin/kotlin-stdlib/1.9.25/kotlin-stdlib-1.9.25.jar"
        };

        for (String dep : mavenDeps) {
            File depFile = new File(dep);
            if (depFile.exists()) {
                cp.append(dep).append(separator);
            } else {
                logger.warn("Maven 依賴不存在: {}", dep);
            }
        }

        String classpath = cp.toString();
        logger.debug("Built classpath: {}", classpath);
        return classpath;
    }

    /**
     * 建立 DMCC 設定檔
     */
    private String createConfigFile(String extension, String password, String role,
                                    String mediaContent, String deviceInstance) throws IOException {
        Properties props = new Properties();

        // 基本設定
        props.setProperty("callserver", CALL_SERVER);
        props.setProperty("extension", extension);
        props.setProperty("password", password);
        props.setProperty("rtp.direction", "RCV_ONLY");
        props.setProperty("media.content", mediaContent);
        props.setProperty("dependency", "dependent");
        props.setProperty("media", "client");
        props.setProperty("codec", "g711U");
        props.setProperty("encryption", "none");
        props.setProperty("old_registration_type", "false");
        props.setProperty("forceLogin", "true");
        props.setProperty("deviceInstance", deviceInstance);
        props.setProperty("shared", "true");
        props.setProperty("getCallInfo", "false");
        props.setProperty("validatePassword", "false");

        // *** 重要新增: UDP 端口範圍設定 ***
        props.setProperty("com.avaya.mvcs.media.MediaManagerServices.local_udpport_min", "40000");
        props.setProperty("com.avaya.mvcs.media.MediaManagerServices.local_udpport_max", "48000");
        props.setProperty("localrtpaddr", "local");  // 讓系統自動選擇本地 IP

        // CMAPI 設定
        props.setProperty("cmapi1.server_ip", CMAPI_SERVER_IP);
        props.setProperty("cmapi1.username", CMAPI_USERNAME);
        props.setProperty("cmapi1.password", CMAPI_PASSWORD);
        props.setProperty("cmapi1.server_port", CMAPI_PORT);
        props.setProperty("cmapi1.secure", "false");

        // Azure Speech 設定
        props.setProperty("azure.subscriptionKey", AZURE_SUBSCRIPTION_KEY);
        props.setProperty("azure.region", AZURE_REGION);

        // 儲存設定檔到臨時目錄
        String configFileName = String.format("softphone_%s_%s.properties", extension, role);
        String tempDir = System.getProperty("java.io.tmpdir");
        String configPath = tempDir + File.separator + configFileName;

        System.out.println("[DMCC-" + role + "] 💾 儲存配置檔案到: " + configPath);

        try (FileOutputStream fos = new FileOutputStream(configPath)) {
            props.store(fos, "DMCC Configuration for " + extension + " - " + role);
        }

        logger.info("Created config file: {}", configPath);
        return configPath;
    }

    /**
     * 檢查指定分機是否正在錄音
     */
    public boolean isRecording(String extension) {
        String customerKey = extension + "-customer";
        String agentKey = extension + "-agent";

        Process customerProcess = activeProcesses.get(customerKey);
        Process agentProcess = activeProcesses.get(agentKey);

        boolean customerAlive = (customerProcess != null && customerProcess.isAlive());
        boolean agentAlive = (agentProcess != null && agentProcess.isAlive());

        System.out.println("[DMCC] 📊 分機 " + extension + " 錄音狀態: customer=" + customerAlive + ", agent=" + agentAlive);

        return customerAlive || agentAlive;
    }

    /**
     * 停止所有錄音
     */
    public void stopAllRecordings() {
        logger.info("Stopping all DMCC recordings...");

        // 複製一份 keySet 來避免在遍歷時修改 Map
        Set<String> extensions = Set.copyOf(activeProcesses.keySet());
        for (String key : extensions) {
            String extension = key.split("-")[0];
            stopRecording(extension);
        }

        logger.info("All DMCC recordings stopped.");
    }

    /**
     * 取得活動實例數量
     */
    public int getActiveInstanceCount() {
        int count = (int) activeProcesses.values().stream()
                .filter(Process::isAlive)
                .count();
        System.out.println("[DMCC] 📈 目前活動進程數量: " + count);
        return count;
    }
}
