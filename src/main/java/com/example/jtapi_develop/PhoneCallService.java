package com.example.jtapi_develop;

import com.example.jtapi_develop.repository.MonitorPermissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import javax.telephony.*;
import javax.telephony.callcontrol.*;
import com.avaya.jtapi.tsapi.ITsapiCallIDPrivate;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.Map;
import java.util.List;
import javax.telephony.events.TermConnRingingEv;
import javax.telephony.events.TermConnActiveEv;
import javax.telephony.events.TermConnDroppedEv;
import javax.telephony.events.TermConnEv;
import javax.telephony.events.CallEv;
import javax.telephony.events.TermEv;
// 嘗試導入可能的Hold事件類型
import javax.telephony.events.*;
import javax.telephony.callcontrol.events.CallCtlTermConnBridgedEv;
import javax.telephony.callcontrol.events.CallCtlTermConnHeldEv;
import javax.telephony.callcontrol.events.CallCtlTermConnTalkingEv;
import javax.telephony.callcontrol.CallControlTerminalConnectionListener;
import java.util.HashMap;
import javax.telephony.TerminalConnectionListener.*;
import jakarta.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.EnableScheduling;

@Service
public class PhoneCallService {


    // *** 簡化CSTA事件檢測器 - 僅用於日誌記錄 ***
    public void globalCSTAEventCheck(Object event, String source) {
        try {
            String eventClass = event.getClass().getSimpleName();
            if (eventClass.contains("Held") || eventClass.contains("Talking")) {
                System.out.println("[CSTA] " + source + " - " + eventClass);
            }
        } catch (Exception e) {
            System.err.println("[CSTA檢測錯誤] " + e.getMessage());
        }
    }

    @Autowired
    private ApplicationContext applicationContext;

    // *** 全域實例 - 用於靜態方法調用 ***
    private static PhoneCallService globalInstance;

    @PostConstruct
    public void setGlobalInstance() {
        globalInstance = this;
        System.out.println("🎯 [PhoneCallService] 全域實例已設置，準備自動檢測CSTA事件");
    }


    // *** UUI-MODIFIED ***: 注入新的 UuiService
    @Autowired
    private UuiService uuiService;

    @Autowired
    private SseService sseService;

    @Autowired
    private MonitorPermissionRepository monitorPermissionRepository;
    
    // 注入DMCC錄音服務
    // 使用延遲注入避免循環依賴
    private DmccRecordingService dmccRecordingService;
    
    private DmccRecordingService getDmccRecordingService() {
        if (dmccRecordingService == null) {
            try {
                dmccRecordingService = applicationContext.getBean(DmccRecordingService.class);
                System.out.println("[DMCC] ✅ DMCC錄音服務已取得");
                System.out.println("[DMCC] ℹ️ WAV檔案將儲存在: C:\\temp\\");
                System.out.println("[DMCC] ℹ️ STT文字檔將儲存在: 專案根目錄");
            } catch (Exception e) {
                System.err.println("[DMCC] ❌ 無法取得DMCC錄音服務: " + e.getMessage());
                return null;
            }
        }
        return dmccRecordingService;
    }
    // 存儲每個分機/用戶的連線信息
    private final ConcurrentHashMap<String, ExtensionConnection> extensions = new ConcurrentHashMap<>();

    /**
     * 分機連線信息類 (改為 public static 供其他服務使用)
     */
    public static class ExtensionConnection {
        public JtapiPeer peer;
        public Provider provider;
        public Address address;
        public Terminal terminal;
        public boolean isReady;
        public String serviceName;
        public String userType; // "extension", "cti", "cti_proxy"

        public ExtensionConnection() {
            this.isReady = false;
            this.userType = "extension"; // 預設為分機
        }
    }

    /**
     * 登入分機或 CTI 用戶 (統一的登入方法)
     * 分機登入成功後會自動啟動DMCC錄音
     * WAV檔案儲存在 C:\temp\\
     * STT文字檔儲存在專案根目錄
     */
    public CompletableFuture<String> loginExtension(String extension, String password) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                System.out.println("[" + extension + "] 開始登入...");

                ExtensionConnection conn = new ExtensionConnection();

                // 判斷是否為 CTI 用戶
                if ("ctiuser".equals(extension)) {
                    conn.userType = "cti";
                    System.out.println("[" + extension + "] 識別為 CTI 用戶");
                }

                // 建立 JtapiPeer
                try {
                    conn.peer = JtapiPeerFactory.getJtapiPeer(null);
                    System.out.println("[" + extension + "] JtapiPeer 創建成功");
                } catch (Exception e) {
                    try {
                        conn.peer = JtapiPeerFactory.getJtapiPeer("com.avaya.jtapi.tsapi.TsapiPeer");
                        System.out.println("[" + extension + "] JtapiPeer (Avaya) 創建成功");
                    } catch (Exception e2) {
                        throw new Exception("無法創建 JtapiPeer: " + e2.getMessage());
                    }
                }

                // 取得服務列表
                String[] services = conn.peer.getServices();
                if (services == null || services.length == 0) {
                    throw new Exception("找不到可用的服務");
                }

                conn.serviceName = services[0];
                System.out.println("[" + extension + "] 使用服務: " + conn.serviceName);

                // 建立連線字串
                String providerString = conn.serviceName + ";loginID=" + extension + ";passwd=" + password;
                System.out.println("[" + extension + "] 連線字串: " + providerString);

                // 建立 Provider
                conn.provider = conn.peer.getProvider(providerString);
                System.out.println("[" + extension + "] Provider 創建成功");

                // 等待 Provider 進入服務狀態
                final Object lock = new Object();
                final boolean[] isInService = {false};

                ProviderListener providerListener = new ProviderListener() {
                    @Override
                    public void providerEventTransmissionEnded(ProviderEvent event) {
                        checkForCSTAEvents(event, "TRANSMISSION_ENDED");
                    }

                    @Override
                    public void providerInService(ProviderEvent event) {
                        synchronized (lock) {
                            isInService[0] = true;
                            lock.notify();
                        }
                        checkForCSTAEvents(event, "IN_SERVICE");
                    }

                    @Override
                    public void providerOutOfService(ProviderEvent event) {
                        checkForCSTAEvents(event, "OUT_OF_SERVICE");
                    }

                    @Override
                    public void providerShutdown(ProviderEvent event) {
                        checkForCSTAEvents(event, "SHUTDOWN");
                    }

                    private void checkForCSTAEvents(ProviderEvent event, String eventType) {
                        // 簡化CSTA檢測
                        globalCSTAEventCheck(event, "Provider-" + eventType);
                    }
                };

                conn.provider.addProviderListener(providerListener);


                // 等待最多 30 秒
                synchronized (lock) {
                    long startTime = System.currentTimeMillis();
                    while (!isInService[0] && (System.currentTimeMillis() - startTime) < 30000) {
                        lock.wait(1000);
                        System.out.println("[" + extension + "] 等待 Provider 進入服務狀態... " +
                                         ((System.currentTimeMillis() - startTime) / 1000) + "秒");
                    }
                }

                if (!isInService[0]) {
                    throw new Exception("Provider 無法進入服務狀態，超時");
                }

                System.out.println("[" + extension + "] Provider 已進入服務狀態");
                // 在成功取得 Terminal 後，加入監聽器
                // 對於一般分機，嘗試取得地址和終端
                 if ("extension".equals(conn.userType)) {
                    try {
                        conn.address = conn.provider.getAddress(extension);
                        System.out.println("[" + extension + "] 地址創建成功");

                        Terminal[] terminals = conn.address.getTerminals();
                        if (terminals != null && terminals.length > 0) {
                            conn.terminal = terminals[0];
                            System.out.println("[" + extension + "] 終端創建成功");
                        } else {
                            conn.terminal = conn.provider.getTerminal(extension);
                            System.out.println("[" + extension + "] 終端創建成功 (直接方式)");
                        }

                        // ================== 新增監聽器 ==================
                        if (conn.terminal != null && conn.address != null) { // *** 已修改 ***
                            addTerminalListener(extension, conn.terminal, conn.address); // *** 已修改 ***
                        }
                        // ===============================================

                    } catch (Exception e) {
                        System.out.println("[" + extension + "] 無法取得地址或終端: " + e.getMessage());
                    }
                }

                conn.isReady = true;
                extensions.put(extension, conn);

                String resultMessage;
                if ("cti".equals(conn.userType)) {
                    resultMessage = "CTI 用戶 " + extension + " 登入成功，具備分機控制權限";
                    System.out.println("[" + extension + "] CTI 用戶登入成功");

                    // ================== 重要：為所有可監聽分機建立JTAPI事件監聽器 ==================
                    setupAllMonitorableExtensionListeners(conn);
                    System.out.println("[" + extension + "] 已為 CTI 用戶設置所有監聽器");
                    // ================================================================
                } else {
                    resultMessage = "分機 " + extension + " 登入成功";
                    System.out.println("[" + extension + "] 分機登入成功");
                    
                    // ================== 自動啟動DMCC錄音 ==================
                    // 只為一般分機啟動DMCC，不為CTI用戶啟動
                    if (!"ctiuser".equals(extension)) {
                        try {
                            // 確保錄音目錄存在
                            java.io.File tempDir = new java.io.File("C:\\temp");
                            if (!tempDir.exists()) {
                                tempDir.mkdirs();
                                System.out.println("[DMCC] ✅ 已建立錄音目錄: C:\\temp");
                            }
                            
                            DmccRecordingService dmccService = getDmccRecordingService();
                            if (dmccService != null) {
                                boolean dmccStarted = dmccService.startRecording(extension, password);
                                if (dmccStarted) {
                                    System.out.println("[" + extension + "] ✅ DMCC錄音已自動啟動 (customer+agent 雙軌錄音)");
                                    System.out.println("[" + extension + "] ✅ WAV檔案將儲存在: C:\\temp\\ (customer_*.wav, agent_*.wav)");
                                    System.out.println("[" + extension + "] ✅ STT文字檔將儲存在: 專案根目錄 (call-*-customer.agentt, call-*-agent.agentt)");
                                    resultMessage += "，DMCC錄音已啟動";
                                } else {
                                    System.out.println("[" + extension + "] ❌ DMCC錄音啟動失敗");
                                }
                            }
                        } catch (Exception dmccError) {
                            System.err.println("[" + extension + "] DMCC錄音啟動異常: " + dmccError.getMessage());
                        }
                    } else {
                        System.out.println("[" + extension + "] CTI用戶不啟動DMCC錄音");
                    }
                    // =====================================================
                }

                return resultMessage;

            } catch (Exception e) {
                System.err.println("[" + extension + "] 登入失敗: " + e.getMessage());
                e.printStackTrace();
                return "用戶 " + extension + " 登入失敗: " + e.getMessage();
            }
        });
    }



    // 用於追蹤已設置監聽器的分機
    private final Set<String> extensionsWithListeners = ConcurrentHashMap.newKeySet();

    /**
     * 為指定分機建立JTAPI事件監聽器
     */
    public void setupListenerForExtension(String extension) {
        // 檢查是否已經設置過監聽器
        if (extensionsWithListeners.contains(extension)) {
            System.out.println("[SETUP_LISTENERS] 分機 " + extension + " 已經設置過監聽器，跳過");
            return;
        }

        ExtensionConnection ctiConn = findCTIConnection();
        if (ctiConn == null) {
            System.err.println("[SETUP_LISTENERS] 沒有可用的CTI連接，無法為分機 " + extension + " 設置監聽器");
            return;
        }

        try {
            System.out.println("[SETUP_LISTENERS] 開始為分機 " + extension + " 建立監聽器...");

            Address address = ctiConn.provider.getAddress(extension);
            Terminal[] terminals = address.getTerminals();

            if (terminals != null && terminals.length > 0) {
                Terminal terminal = terminals[0];
                addTerminalListener(extension, terminal, address);
                extensionsWithListeners.add(extension); // 記錄已設置
                System.out.println("[SETUP_LISTENERS] ✅ 已為分機 " + extension + " 建立監聽器");
            } else {
                System.out.println("[SETUP_LISTENERS] ❌ 分機 " + extension + " 沒有可用的Terminal");
            }
        } catch (Exception e) {
            System.err.println("[SETUP_LISTENERS] ❌ 為分機 " + extension + " 建立監聽器失敗: " + e.getMessage());
        }
    }

    /**
     * 為所有可監聽分機建立JTAPI事件監聽器
     */
    private void setupAllMonitorableExtensionListeners(ExtensionConnection ctiConn) {
        try {
            System.out.println("[SETUP_LISTENERS] 開始為所有可監聽分機建立監聽器...");

            // 直接使用注入的 Repository 獲取所有可被監聽的分機
            List<String> targetExtensions = monitorPermissionRepository.findAllTargetExtensions();

            if (targetExtensions.isEmpty()) {
                System.out.println("[SETUP_LISTENERS] 沒有找到可監聽的分機");
                return;
            }

            System.out.println("[SETUP_LISTENERS] 找到 " + targetExtensions.size() + " 個可監聽分機: " + targetExtensions);

            int successCount = 0;
            for (String ext : targetExtensions) {
                try {
                    Address address = ctiConn.provider.getAddress(ext);
                    Terminal[] terminals = address.getTerminals();

                    if (terminals != null && terminals.length > 0) {
                        Terminal terminal = terminals[0];
                        addTerminalListener(ext, terminal, address);
                        System.out.println("[SETUP_LISTENERS] ✅ 已為分機 " + ext + " 建立監聽器");
                        successCount++;
                    } else {
                        System.out.println("[SETUP_LISTENERS] ❌ 分機 " + ext + " 沒有可用的Terminal");
                    }
                } catch (Exception e) {
                    System.err.println("[SETUP_LISTENERS] ❌ 為分機 " + ext + " 建立監聽器失敗: " + e.getMessage());
                }
            }

            System.out.println("[SETUP_LISTENERS] 監聽器設置完成: " + successCount + "/" + targetExtensions.size() + " 成功");
        } catch (Exception e) {
            System.err.println("[SETUP_LISTENERS] 設置監聽器時發生錯誤: " + e.getMessage());
        }
    }

    /**
     * 強制為指定分機設置監聽器
     */
    public String forceSetupListener(String extension) {
        try {
            ExtensionConnection ctiConn = getExtensionConnection("ctiuser");
            if (ctiConn == null || !ctiConn.isReady) {
                return "❌ CTI用戶未登入，請先登入CTI用戶";
            }

            System.out.println("[FORCE_SETUP] 開始為分機 " + extension + " 強制設置監聽器...");

            // 獲取分機地址和終端
            Address address = ctiConn.provider.getAddress(extension);
            Terminal[] terminals = address.getTerminals();

            if (terminals == null || terminals.length == 0) {
                return "❌ 分機 " + extension + " 沒有可用的Terminal";
            }

            Terminal terminal = terminals[0];

            // 設置監聽器
            addTerminalListener(extension, terminal, address);

            return "✅ 已為分機 " + extension + " 設置JTAPI事件監聽器\n現在來電/接聽/掛斷事件會自動推送到SSE";

        } catch (Exception e) {
            System.err.println("[FORCE_SETUP] 設置監聽器失敗: " + e.getMessage());
            return "❌ 設置監聽器失敗: " + e.getMessage();
        }
    }

    /**
     * API端點：強制設置監聽器
     */
    @PostMapping("/force-setup-listener")
    public String forceSetupListenerApi(@RequestParam String extension) {
        return forceSetupListener(extension);
    }

    // 事件去重：儲存最後發送的事件類型和時間戳
    private final Map<String, String> lastEventType = new ConcurrentHashMap<>();
    private final Map<String, Long> lastEventTime = new ConcurrentHashMap<>();

    /**
     * 新增方法：發送更新事件到前端 - 優化版本，加入事件去重
     */
    private void sendUpdateEvent(String extension, String eventType, String message) {
        try {
            // 事件去重：避免短時間內重複發送相同事件
            String lastType = lastEventType.get(extension);
            Long lastTime = lastEventTime.get(extension);
            long currentTime = System.currentTimeMillis();

            // 如果相同事件在500毫秒內重複發送，則跳過
            if (eventType.equals(lastType) && lastTime != null && (currentTime - lastTime) < 500) {
                System.out.println("[SSE_DEDUPE] 跳過重複事件 " + eventType + " (分機 " + extension + ")");
                return;
            }

            Map<String, String> eventData = new HashMap<>();
            eventData.put("extension", extension);
            eventData.put("eventType", eventType);
            eventData.put("message", message);
            eventData.put("timestamp", String.valueOf(currentTime));

            // 使用 SseService 推送事件，事件名稱統一為 "phone_event"
            sseService.sendEvent(extension, "phone_event", eventData);
            System.out.println("[SSE_UPDATE] 已推送 " + eventType + " 事件到分機 " + extension);

            // 更新去重記錄
            lastEventType.put(extension, eventType);
            lastEventTime.put(extension, currentTime);
        } catch (Exception e) {
            System.err.println("[SSE_UPDATE] 推送事件失敗: " + e.getMessage());
        }
    }


    /**
     * 撥打電話 (支援 CTI 控制)
     */
    public String makeCall(String callerExt, String calleeExt) {
        try {
            System.out.println("[CALL] 嘗試撥打: " + callerExt + " → " + calleeExt);

            // 檢查被叫方Agent狀態
            if (!isAgentAvailable(calleeExt)) {
                return "撥打失敗: 分機 " + calleeExt + " 的Agent目前不接受來電";
            }

            // 方法1: 檢查分機是否直接登入
            ExtensionConnection directConn = extensions.get(callerExt);
            if (directConn != null && directConn.isReady && directConn.terminal != null) {
                System.out.println("[CALL] 使用直接登入模式");
                Call call = directConn.provider.createCall();
                call.connect(directConn.terminal, directConn.address, calleeExt);
                return "分機 " + callerExt + " 正在撥打給 " + calleeExt + " (直接模式)";
            }

            // 方法2: 使用 CTI 控制模式
            ExtensionConnection ctiConn = null;

            // 尋找可用的 CTI 連線
            for (Map.Entry<String, ExtensionConnection> entry : extensions.entrySet()) {
                ExtensionConnection conn = entry.getValue();
                if (conn.isReady && conn.provider != null && "cti".equals(conn.userType)) {
                    ctiConn = conn;
                    System.out.println("[CALL] 找到 CTI 連線: " + entry.getKey());
                    break;
                }
            }

            // 如果沒有 CTI 連線，尋找任何可用的連線
            if (ctiConn == null) {
                for (Map.Entry<String, ExtensionConnection> entry : extensions.entrySet()) {
                    ExtensionConnection conn = entry.getValue();
                    if (conn.isReady && conn.provider != null) {
                        ctiConn = conn;
                        System.out.println("[CALL] 找到可用連線: " + entry.getKey());
                        break;
                    }
                }
            }

            if (ctiConn == null) {
                return "錯誤：沒有可用的連線，請先登入用戶";
            }

            System.out.println("[CALL] 使用 CTI 控制模式控制分機 " + callerExt);

            // 使用 CTI 連線取得目標分機的地址和終端
            Address callerAddress = null;
            Terminal callerTerminal = null;

            try {
                callerAddress = ctiConn.provider.getAddress(callerExt);
                System.out.println("[CALL] 成功取得分機 " + callerExt + " 的地址");

                // 嘗試取得終端
                Terminal[] terminals = callerAddress.getTerminals();
                if (terminals != null && terminals.length > 0) {
                    callerTerminal = terminals[0];
                    System.out.println("[CALL] 成功取得分機 " + callerExt + " 的終端");
                } else {
                    // 如果沒有終端陣列，嘗試直接取得
                    try {
                        callerTerminal = ctiConn.provider.getTerminal(callerExt);
                        System.out.println("[CALL] 直接取得分機 " + callerExt + " 的終端");
                    } catch (Exception e) {
                        System.out.println("[CALL] 無法取得分機 " + callerExt + " 的終端: " + e.getMessage());
                        return "錯誤：無法控制分機 " + callerExt + "，可能沒有權限或分機不存在";
                    }
                }
            } catch (Exception e) {
                System.err.println("[CALL] 取得分機地址失敗: " + e.getMessage());
                return "錯誤：無法找到分機 " + callerExt + "，請檢查分機號碼是否正確";
            }

            if (callerTerminal == null) {
                return "錯誤：分機 " + callerExt + " 沒有可用的終端設備";
            }

            // ================== 確保監聽器已設置 ==================
            try {
                // *** 已修正 *** 把 callerAddress 作為第3個參數傳入
                addTerminalListener(callerExt, callerTerminal, callerAddress);
                System.out.println("[CALL] 已確保分機 " + callerExt + " 監聽器設置");
            } catch (Exception e) {
                System.out.println("[CALL] 設置監聽器失敗: " + e.getMessage());
            }
            // ===================================================

            // 建立通話
            System.out.println("[CALL] 開始建立通話連線...");
            Call call = ctiConn.provider.createCall();
            call.connect(callerTerminal, callerAddress, calleeExt);

            System.out.println("[CALL] CTI 控制成功：" + callerExt + " → " + calleeExt);
            return "CTI 控制：分機 " + callerExt + " 正在撥打給 " + calleeExt;

        } catch (Exception e) {
            System.err.println("[CALL] 撥打失敗: " + e.getMessage());
            e.printStackTrace();
            return "撥打失敗: " + e.getMessage();
        }
    }

    /**
     * 接聽電話 (支援 CTI 控制)
     */
    public String answerCall(String extension) {
        try {
            System.out.println("[ANSWER] 嘗試接聽分機 " + extension + " 的電話");

            // 檢查分機是否直接登入
            ExtensionConnection directConn = extensions.get(extension);
            if (directConn != null && directConn.isReady && directConn.terminal != null) {
                String result = answerCallDirect(extension, directConn);
                if (result.contains("已接聽")) {
                } else {
                }
                return result;
            }

            // 使用 CTI 控制模式
            ExtensionConnection ctiConn = findCTIConnection();
            if (ctiConn == null) {
                return "錯誤：沒有可用的 CTI 連線";
            }

            String result = answerCallByCTI(extension, ctiConn);
            if (result.contains("已接聽")) {
            } else {
            }
            return result;

        } catch (Exception e) {
            System.err.println("[ANSWER] 接聽失敗: " + e.getMessage());
            e.printStackTrace();
            return "接聽失敗: " + e.getMessage();
        }
    }

    /**
     * 掛斷電話 (支援 CTI 控制)
     */
    public String hangupCall(String extension) {
        try {
            System.out.println("[HANGUP] 嘗試掛斷分機 " + extension + " 的電話");

            // 檢查分機是否直接登入
            ExtensionConnection directConn = extensions.get(extension);
            if (directConn != null && directConn.isReady && directConn.terminal != null) {
                String result = hangupCallDirect(extension, directConn);
                if (result.contains("已掛斷")) {
                } else {
                }
                return result;
            }

            // 使用 CTI 控制模式
            ExtensionConnection ctiConn = findCTIConnection();
            if (ctiConn == null) {
                return "錯誤：沒有可用的 CTI 連線";
            }

            String result = hangupCallByCTI(extension, ctiConn);
            if (result.contains("已掛斷")) {
            } else {
            }
            return result;

        } catch (Exception e) {
            System.err.println("[HANGUP] 掛斷失敗: " + e.getMessage());
            e.printStackTrace();
            return "掛斷失敗: " + e.getMessage();
        }
    }

    /**
     * 登出分機
     * 分機登出時會自動停止DMCC錄音
     * 錄音檔案可至 C:\temp\\ 查看
     */
    public String logoutExtension(String extension) {
        try {
            ExtensionConnection conn = extensions.remove(extension);
            if (conn != null) {
                // ================== 自動停止DMCC錄音 ==================
                // 只為一般分機停止DMCC，不為CTI用戶停止
                if ("extension".equals(conn.userType) && !"ctiuser".equals(extension)) {
                    try {
                        DmccRecordingService dmccService = getDmccRecordingService();
                        if (dmccService != null) {
                            dmccService.stopRecording(extension);
                            System.out.println("[" + extension + "] ✅ DMCC錄音已自動停止 (customer+agent 雙軌停止)");
                            System.out.println("[" + extension + "] ℹ️ WAV檔案請至 C:\\temp\\ 查看 (customer_*.wav, agent_*.wav)");
                            System.out.println("[" + extension + "] ℹ️ STT文字檔請至專案根目錄查看 (call-*-customer.agentt, call-*-agent.agentt)");
                        }
                    } catch (Exception dmccError) {
                        System.err.println("[" + extension + "] DMCC錄音停止異常: " + dmccError.getMessage());
                    }
                }
                // =====================================================
                
                // 關閉 Provider
                if (conn.provider != null) {
                    conn.provider.shutdown();
                }

                System.out.println("[" + extension + "] 已登出");
                return "用戶 " + extension + " 已登出";
            } else {
                return "用戶 " + extension + " 未登入";
            }
        } catch (Exception e) {
            System.err.println("[" + extension + "] 登出失敗: " + e.getMessage());
            e.printStackTrace();
            return "登出失敗: " + e.getMessage();
        }
    }

    /**
     * 取得所有用戶狀態
     */
    public String getExtensionStatus() {
        if (extensions.isEmpty()) {
            return "目前沒有已登入的用戶";
        }

        StringBuilder status = new StringBuilder("已登入的用戶:\n");
        for (String ext : extensions.keySet()) {
            ExtensionConnection conn = extensions.get(ext);
            String state = conn.isReady ? "就緒" : "未就緒";
            String terminalStatus = conn.terminal != null ? "有終端" : "無終端";
            String userType = "cti".equals(conn.userType) ? "(CTI控制用戶)" : "(分機)";
            status.append("用戶 ").append(ext).append(" - ").append(state)
                  .append(" (").append(terminalStatus).append(") ")
                  .append(userType).append("\n");
        }
        return status.toString();
    }

    // ========================================
    // 以下是新增的轉接支援方法
    // ========================================

    /**
     * 提供給其他服務存取連線信息的方法
     * 讓 TransferService 可以取得分機連線
     */
    /**
     * 取得所有分機連線 (供 AgentService 查詢所有 Agent 使用)
     */
    public ConcurrentHashMap<String, ExtensionConnection> getAllExtensionConnections() {
        return extensions;
    }

    /**
     * 取得 Provider (供 AgentService 使用)
     */
    public Provider getProvider() {
        // 嘗試找到任何可用的 Provider
        for (ExtensionConnection conn : extensions.values()) {
            if (conn.isReady && conn.provider != null) {
                return conn.provider;
            }
        }
        return null;
    }

    public ExtensionConnection getExtensionConnection(String extension) {
        // 先檢查直接登入的分機
        ExtensionConnection directConn = extensions.get(extension);
        if (directConn != null && directConn.isReady) {
            return directConn;
        }

        // 如果沒有直接登入，找 CTI 連線
        for (Map.Entry<String, ExtensionConnection> entry : extensions.entrySet()) {
            ExtensionConnection conn = entry.getValue();
            if (conn.isReady && conn.provider != null && "cti".equals(conn.userType)) {
                // 回傳 CTI 連線，但需要設定目標分機地址
                try {
                    ExtensionConnection ctiForExtension = new ExtensionConnection();
                    ctiForExtension.peer = conn.peer;
                    ctiForExtension.provider = conn.provider;
                    ctiForExtension.serviceName = conn.serviceName;
                    ctiForExtension.userType = "cti_proxy";
                    ctiForExtension.isReady = true;

                    // 取得目標分機的地址和終端
                    ctiForExtension.address = conn.provider.getAddress(extension);
                    Terminal[] terminals = ctiForExtension.address.getTerminals();
                    if (terminals != null && terminals.length > 0) {
                        ctiForExtension.terminal = terminals[0];
                    } else {
                        ctiForExtension.terminal = conn.provider.getTerminal(extension);
                    }

                    return ctiForExtension;
                } catch (Exception e) {
                    System.err.println("[CTI_PROXY] 建立 CTI 代理連線失敗: " + e.getMessage());
                }
            }
        }

        return null;
    }

    /**
     * 清理指定分機的連線（用於 Agent 硬登出）
     * 會自動停止DMCC錄音
     */
    public void clearExtensionConnection(String extension) {
        ExtensionConnection conn = extensions.get(extension);
        if (conn != null) {
            try {
                // ================== 自動停止DMCC錄音 ==================
                // 只為一般分機停止DMCC，不為CTI用戶停止
                if ("extension".equals(conn.userType) && !"ctiuser".equals(extension)) {
                    try {
                        DmccRecordingService dmccService = getDmccRecordingService();
                        if (dmccService != null) {
                            dmccService.stopRecording(extension);
                            System.out.println("[" + extension + "] ✅ DMCC錄音已自動停止（清理連線）");
                            System.out.println("[" + extension + "] ℹ️ 錄音檔案請至 C:\\temp\\ 查看");
                        }
                    } catch (Exception dmccError) {
                        System.err.println("[" + extension + "] DMCC錄音停止異常: " + dmccError.getMessage());
                    }
                }
                // =====================================================
                
                // 關閉 Provider 連線
                if (conn.provider != null) {
                    conn.provider.shutdown();
                }

                // 從連線池中移除
                extensions.remove(extension);
                System.out.println("[" + extension + "] 連線已從池中清理");

            } catch (Exception e) {
                System.err.println("[" + extension + "] 清理連線時發生錯誤: " + e.getMessage());
            }
        }
    }

    /**
     * 檢查分機是否有活躍通話
     */
    public boolean hasActiveCall(String extension) {
        try {
            ExtensionConnection conn = getExtensionConnection(extension);
            if (conn != null && conn.terminal != null) {
                TerminalConnection[] termConnections = conn.terminal.getTerminalConnections();
                if (termConnections != null) {
                    for (TerminalConnection termConn : termConnections) {
                        if (termConn.getState() == TerminalConnection.ACTIVE) {
                            return true;
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[CHECK_CALL] 檢查通話狀態失敗: " + e.getMessage());
        }
        return false;
    }

    /**
     * 取得分機的活躍通話
     */
    public Call getActiveCall(String extension) {
        try {
            ExtensionConnection conn = getExtensionConnection(extension);
            if (conn != null && conn.terminal != null) {
                TerminalConnection[] termConnections = conn.terminal.getTerminalConnections();
                if (termConnections != null) {
                    for (TerminalConnection termConn : termConnections) {
                        if (termConn.getState() == TerminalConnection.ACTIVE) {
                            return termConn.getConnection().getCall();
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[GET_CALL] 取得活躍通話失敗: " + e.getMessage());
        }
        return null;
    }

    /**
     * 取得分機的所有通話 (包括保持中的通話)
     */
    public Call[] getAllCalls(String extension) {
        try {
            ExtensionConnection conn = getExtensionConnection(extension);
            if (conn != null && conn.terminal != null) {
                TerminalConnection[] termConnections = conn.terminal.getTerminalConnections();
                if (termConnections != null) {
                    Call[] calls = new Call[termConnections.length];
                    for (int i = 0; i < termConnections.length; i++) {
                        calls[i] = termConnections[i].getConnection().getCall();
                    }
                    return calls;
                }
            }
        } catch (Exception e) {
            System.err.println("[GET_ALL_CALLS] 取得所有通話失敗: " + e.getMessage());
        }
        return new Call[0];
    }

    /**
     * 檢查分機是否有保持中的通話
     */
    public boolean hasHeldCall(String extension) {
        try {
            ExtensionConnection conn = getExtensionConnection(extension);
            if (conn != null && conn.terminal != null) {
                TerminalConnection[] termConnections = conn.terminal.getTerminalConnections();
                if (termConnections != null) {
                    for (TerminalConnection termConn : termConnections) {
                        if (termConn instanceof CallControlTerminalConnection) {
                            CallControlTerminalConnection controlTermConn = (CallControlTerminalConnection) termConn;
                            if (controlTermConn.getCallControlState() == CallControlTerminalConnection.HELD) {
                                return true;
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[CHECK_HELD_CALL] 檢查保持通話狀態失敗: " + e.getMessage());
        }
        return false;
    }

    /**
     * 新增方法：為 Terminal 和 Address 新增監聽器 (*** 已修正版本 ***)
     * 這是最關鍵的修正：我們現在傳入 Address 物件，並將監聽器(Observer)加到它上面。
     */
    /**
     * 新增方法：為 Terminal 和 Address 新增監聽器 (*** 已修正版本 ***)
     * 這是最關鍵的修正：我們現在傳入 Address 物件，並將監聽器(Observer)加到它上面。
     */
    private void addTerminalListener(String extension, Terminal terminal, Address address) {
        try {
            // 檢查此地址是否已有監聽器，避免重複添加
            CallObserver[] existingObservers = address.getCallObservers();
            if (existingObservers != null && existingObservers.length > 0) {
                // 如果已經有監聽器，我們可以假設它就是我們需要的類型
                // 為了保險起見，可以檢查一下監聽器類型，但通常跳過即可
                System.out.println("[" + extension + "] ✅ CallObserver 已經存在於此地址，跳過重複設定。");
                return;
            }

            CallObserver callObserver = new CallObserver() {
                /**
                 * 這是 JTAPI 處理所有事件的核心方法。
                 * Avaya Server 的所有事件都會被送到這裡。
                 */
                @Override
                public void callChangedEvent(CallEv[] eventList) {
                    // 遍歷收到的事件陣列
                    for (CallEv event : eventList) {
                        try {
                            // 取得事件中的 Call 物件
                            Call call = event.getCall();

                            // ==================【主要修改處】==================
                            // 檢查 Call 物件是否為 ITsapiCallIDPrivate 的實例
                            if (call instanceof ITsapiCallIDPrivate) {
                                // 將 call 物件轉換為 ITsapiCallIDPrivate
                                ITsapiCallIDPrivate tsapiCall = (ITsapiCallIDPrivate) call;
                                
                                // 取得 TSAPI Call ID
                                int callID = tsapiCall.getTsapiCallID();
                                
                                // 取得通話詳細資訊進行驗證
                                Connection[] connections = call.getConnections();
                                String callInfo = "參與者: ";
                                if (connections != null) {
                                    for (Connection conn : connections) {
                                        callInfo += conn.getAddress().getName() + " ";
                                    }
                                }
                                
                                // 取得事件類型名稱
                                String eventTypeName = event.getClass().getSimpleName();
                                
                                // 將 Call ID 和驗證資訊印出到日誌
                                System.out.println("✅ 成功取得 Call ID: " + callID + "，事件ID: " + event.getID() + " (" + eventTypeName + ")，" + callInfo);
                                System.out.println("   通話狀態: " + call.getState() + "，連線數: " + (connections != null ? connections.length : 0));
                                
                            } else {
                                System.out.println("此 Call 物件不支援取得 TSAPI Call ID。");
                            }
                            // =================================================

                        } catch (Exception callIdError) {
                            System.err.println("取得 Call ID 時發生錯誤: " + callIdError.getMessage());
                        }
                        // 為了方便除錯，先用 sout 輸出，正式環境建議用 Logger
                        String eventClassName = event.getClass().getSimpleName();
                        String fullEventName = event.getClass().getName();
                        String eventString = event.toString();

                        // *** 加強診斷：專注於 A打B vs B打A 的事件差異 ***
                        System.out.println(">>>>> [終極診斷] 分機 " + extension + " 收到一個事件 <<<<<");
                        System.out.println("  - 事件的簡單類名: " + eventClassName);
                        System.out.println("  - 事件的完整類名: " + fullEventName);
                        System.out.println("  - 事件的 toString(): " + eventString);

                        // *** 增強Terminal相關資訊診斷 ***
                        try {
                            Call call = event.getCall();
                            Connection[] connections = call.getConnections();
                            System.out.println("  - 通話中的連線數量: " + (connections != null ? connections.length : 0));

                            if (event instanceof TermConnEv) {
                                TermConnEv termEvent = (TermConnEv) event;
                                TerminalConnection termConn = termEvent.getTerminalConnection();
                                Terminal terminal = termConn.getTerminal();
                                System.out.println("  - 事件來自Terminal: " + terminal.getName());
                                System.out.println("  - TerminalConnection狀態: " + termConn.getState());

                                if (termConn instanceof CallControlTerminalConnection) {
                                    CallControlTerminalConnection ctrlTermConn = (CallControlTerminalConnection) termConn;
                                    System.out.println("  - CallControl狀態: " + ctrlTermConn.getCallControlState());
                                }
                            }
                        } catch (Exception diagError) {
                            System.out.println("  - 詳細診斷失敗: " + diagError.getMessage());
                        }

                        System.out.println(">>>>> [終極診斷] 事件內容結束 >>>>>");
                        System.out.println("");

                        // 簡化事件檢測 - 減少重複處理和日誌輸出
                        System.out.println("[EVENT] 分機 " + extension + " 事件: " + eventClassName);

                        // CSTA事件檢測
                        globalCSTAEventCheck(event, "Call-" + extension);

                        // 響鈴事件 - 支援多種事件類型
                        if (event instanceof TermConnRingingEv || eventClassName.contains("TermConnCreated") || eventClassName.contains("Ringing")) {
                            System.out.println(">>> [SSE_PUSH] " + extension + ": 電話響鈴 (RINGING). 事件: " + eventClassName);
                            sendUpdateEvent(extension, "RINGING", "電話響鈴");

                            // *** UUI-MODIFIED ***:
                            // 將事件物件 event 本身傳遞給 UuiService，在響鈴時嘗試提取 UUI
                            System.out.println("[UUI_TRIGGER] 響鈴事件觸發 UUI 解析...");
                            uuiService.extractAndStoreUuiData(event, extension);

                        } else if (event instanceof TermConnActiveEv || eventClassName.contains("TermConnActive") || eventClassName.contains("Active")) {
                            System.out.println(">>> [SSE_PUSH] " + extension + ": 電話變為活躍 (ACTIVE). 事件: " + eventClassName);
                            sendUpdateEvent(extension, "ACTIVE", "電話變為活躍");

                            // *** UUI-MODIFIED ***:
                            // 在接聽時也嘗試提取 UUI（以防響鈴時沒有成功）
                            System.out.println("[UUI_TRIGGER] 通話活躍事件也嘗試 UUI 解析...");
                            uuiService.extractAndStoreUuiData(event, extension);

                        } else if (event instanceof TermConnDroppedEv || eventClassName.contains("Dropped") || eventClassName.contains("Disconnected")) {
                            System.out.println(">>> [SSE_PUSH] " + extension + ": 電話被掛斷 (DROPPED). 事件: " + eventClassName);
                            sendUpdateEvent(extension, "DROPPED", "電話被掛斷");

                            // *** UUI-MODIFIED ***: 當電話掛斷時，通知 UuiService 清除資料
                            uuiService.clearUuiData(extension);

                        } else if (event instanceof CallCtlTermConnHeldEv) {
                            System.out.println("🔇 [HOLD_EVENT] " + extension + ": 實體話機被Hold (CallCtlTermConnHeldEv)");
                            sendUpdateEvent(extension, "HELD", "電話被保持");
                        } else if (event instanceof CallCtlTermConnTalkingEv) {
                            System.out.println("🗣️ [TALKING_EVENT] " + extension + ": 電話進入通話狀態 (CallCtlTermConnTalkingEv)");
                            sendUpdateEvent(extension, "ACTIVE", "電話恢復通話");
                        } else if (eventClassName.contains("Held")) {
                            System.out.println("🔇 [HOLD_EVENT_STR] " + extension + ": Hold事件 (字串匹配): " + eventClassName);
                            sendUpdateEvent(extension, "HELD", "電話被保持");
                        } else if (eventClassName.contains("Talking") || eventClassName.contains("Unheld")) {
                            System.out.println("🔊 [UNHOLD_EVENT_STR] " + extension + ": Unhold事件 (字串匹配): " + eventClassName);
                            sendUpdateEvent(extension, "ACTIVE", "電話恢復通話");

                        } else {
                            // 詳細記錄所有未處理的事件，特別關注hold/unhold相關事件
                            System.out.println("[JTAPI_EVENT_DEBUG] " + extension + ": 未明確處理的事件類型: " + eventClassName);
                            System.out.println("[JTAPI_EVENT_DEBUG] 完整事件類名: " + event.getClass().getName());

                        }

                        // *** 簡化的狀態同步 - 只在重要事件時觸發 ***
                        // 只在響鈴、接通、掛斷、Hold/Unhold事件時同步狀態
                        boolean isImportantEvent = eventClassName.contains("Ringing") ||
                                                 eventClassName.contains("Active") ||
                                                 eventClassName.contains("Dropped") ||
                                                 event instanceof CallCtlTermConnHeldEv ||
                                                 event instanceof CallCtlTermConnTalkingEv ||
                                                 eventClassName.contains("Held") ||
                                                 eventClassName.contains("Talking") ||
                                                 eventClassName.contains("Unheld");

                        // Hold/Unhold 事件優先處理 - 立即同步
                        boolean isHoldUnholdEvent = event instanceof CallCtlTermConnHeldEv ||
                                                   event instanceof CallCtlTermConnTalkingEv;

                        if (isHoldUnholdEvent) {
                            try {
                                System.out.println("🚀 [PRIORITY_SYNC] Hold/Unhold事件立即觸發同步: " + eventClassName);
                                // 通知監聽者（如果有的話）
                                notifyAllMonitors(extension, eventClassName, "分機 " + extension + " Hold/Unhold狀態變化");

                                // 立即觸發UnifiedPhoneService同步
                                UnifiedPhoneService unifiedPhoneService = applicationContext.getBean(UnifiedPhoneService.class);
                                unifiedPhoneService.syncPhoneStateFromJTAPI(extension);
                            } catch (Exception e) {
                                System.err.println("[PRIORITY_SYNC] Hold/Unhold事件同步失敗: " + e.getMessage());
                            }
                        } else if (isImportantEvent) {
                            try {
                                // 通知監聽者（如果有的話）
                                notifyAllMonitors(extension, eventClassName, "分機 " + extension + " 狀態變化");

                                // 只在重要狀態變化時觸發UnifiedPhoneService同步
                                UnifiedPhoneService unifiedPhoneService = applicationContext.getBean(UnifiedPhoneService.class);
                                unifiedPhoneService.syncPhoneStateFromJTAPI(extension);
                            } catch (Exception e) {
                                System.err.println("[EVENT_SYNC] 狀態同步失敗: " + e.getMessage());
                            }
                        }
                    }
                }
            };

            // *** 最關鍵的修正 ***
            // 將監聽器(Observer)添加到 ADDRESS 上，而不是單一的現有通話(Call)。
            // 這能確保此地址上所有未來的通話也都會被監聽到。
            address.addCallObserver(callObserver);

            System.out.println("[" + extension + "] ✅✅✅ 成功將 CallObserver 添加到 Address: " + address.getName());

            System.out.println("[" + extension + "] ✅ CallObserver已包含Hold/Unhold事件監聽功能");

            // === 💡 簡化處理：Hold/Unhold事件已經在上方CallObserver中完整處理 ===
            // CallObserver 中已經實現了精確的 instanceof 檢查：
            // - CallCtlTermConnHeldEv：捕捉實體話機 Hold 操作
            // - CallCtlTermConnTalkingEv：捕捉實體話機 Unhold 操作
            // 這些事件會立即觸發優先同步，無需額外的 TerminalListener
            System.out.println("[" + extension + "] 🎯 Hold/Unhold 事件已由 CallObserver 處理，具備完整的實體話機操作捕捉能力！");

            /* 註解舊的TerminalObserver - 重新實現
            // 新增TerminalObserver來監聽實體話機Hold/Unhold操作
            try {
                TerminalObserver terminalObserver = new TerminalObserver() {
                    @Override
                    public void terminalChangedEvent(TermEv[] eventList) {
                        for (TermEv event : eventList) {
                            String eventClassName = event.getClass().getSimpleName();
                            System.out.println("[TERMINAL_EVENT] " + extension + " 收到Terminal事件: " + eventClassName);

                            // *** 呼叫全域CSTA檢測器 ***
                            globalCSTAEventCheck(event, "TerminalObserver-" + extension);

                            // 檢查是否是我們關心的實體話機操作事件
                            String lowerEventName = eventClassName.toLowerCase();
                            if (lowerEventName.contains("terminalconnectiondropped") ||
                                       lowerEventName.contains("dropped")) {
                                System.out.println(">>> [SSE_PUSH] " + extension + ": 實體話機操作 (DROPPED). 事件: " + eventClassName);
                                sendUpdateEvent(extension, "DROPPED", "實體話機操作");
                            } else {
                                // 記錄所有Terminal事件以供調試
                                System.out.println("[TERMINAL_EVENT_DEBUG] " + extension + ": " + eventClassName + " (未處理)");
                            }
                        }
                    }
                };

                terminal.addObserver(terminalObserver);
                System.out.println("[" + extension + "] ✅ 成功添加 TerminalObserver 來監聽實體話機操作");
            } catch (Exception terminalObserverError) {
                System.err.println("[" + extension + "] ❌ 添加 TerminalObserver 失敗: " + terminalObserverError.getMessage());
            }
            */

            System.out.println("[" + extension + "] 🎯 現在已開始監聽此分機的所有通話事件（包括實體話機操作）！");

        } catch (Exception e) {
            System.err.println("[" + extension + "] ❌ 將監聽器添加到 Address 失敗: " + e.getMessage());
        }
    }



    // ========================================
    // 以下是原有的輔助方法
    // ========================================

    private ExtensionConnection findCTIConnection() {
        // 優先尋找 CTI 用戶
        for (Map.Entry<String, ExtensionConnection> entry : extensions.entrySet()) {
            ExtensionConnection conn = entry.getValue();
            if (conn.isReady && conn.provider != null && "cti".equals(conn.userType)) {
                System.out.println("[CTI] 找到 CTI 連線: " + entry.getKey());
                return conn;
            }
        }

        // 如果沒有，尋找任何可用的連線
        for (Map.Entry<String, ExtensionConnection> entry : extensions.entrySet()) {
            ExtensionConnection conn = entry.getValue();
            if (conn.isReady && conn.provider != null) {
                System.out.println("[CTI] 找到可用連線: " + entry.getKey());
                return conn;
            }
        }

        return null;
    }

    private String answerCallDirect(String extension, ExtensionConnection conn) {
        try {
            TerminalConnection[] termConnections = conn.terminal.getTerminalConnections();
            if (termConnections != null && termConnections.length > 0) {
                for (TerminalConnection termConn : termConnections) {
                    if (termConn.getState() == TerminalConnection.RINGING) {
                        System.out.println("[ANSWER] 分機 " + extension + " 接聽電話 (直接模式)");

                        if (termConn instanceof CallControlTerminalConnection) {
                            ((CallControlTerminalConnection) termConn).answer();
                        }

                        return "分機 " + extension + " 已接聽電話 (直接模式)";
                    }
                }
            }

            return "分機 " + extension + " 沒有響鈴的來電";

        } catch (Exception e) {
            return "直接接聽失敗: " + e.getMessage();
        }
    }

    private String answerCallByCTI(String extension, ExtensionConnection ctiConn) {
        try {
            Address address = ctiConn.provider.getAddress(extension);
            Terminal terminal = address.getTerminals()[0];

            TerminalConnection[] termConnections = terminal.getTerminalConnections();
            if (termConnections != null && termConnections.length > 0) {
                for (TerminalConnection termConn : termConnections) {
                    if (termConn.getState() == TerminalConnection.RINGING) {
                        System.out.println("[ANSWER] CTI 控制分機 " + extension + " 接聽電話");

                        if (termConn instanceof CallControlTerminalConnection) {
                            ((CallControlTerminalConnection) termConn).answer();
                        }

                        return "CTI 控制：分機 " + extension + " 已接聽電話";
                    }
                }
            }

            return "CTI 控制：分機 " + extension + " 沒有響鈴的來電";

        } catch (Exception e) {
            return "CTI 控制接聽失敗: " + e.getMessage();
        }
    }

    private String hangupCallDirect(String extension, ExtensionConnection conn) {
        try {
            boolean hasActiveCall = false;

            TerminalConnection[] termConnections = conn.terminal.getTerminalConnections();
            if (termConnections != null && termConnections.length > 0) {
                for (TerminalConnection termConn : termConnections) {
                    int state = termConn.getState();
                    if (state == TerminalConnection.ACTIVE ||
                        state == TerminalConnection.RINGING) {
                        System.out.println("[HANGUP] 分機 " + extension + " 掛斷電話 (直接模式)");
                        termConn.getConnection().disconnect();
                        hasActiveCall = true;
                    }
                }
            }

            if (hasActiveCall) {
                return "分機 " + extension + " 已掛斷電話 (直接模式)";
            } else {
                return "分機 " + extension + " 沒有活躍的通話";
            }

        } catch (Exception e) {
            return "直接掛斷失敗: " + e.getMessage();
        }
    }

    private String hangupCallByCTI(String extension, ExtensionConnection ctiConn) {
        try {
            Address address = ctiConn.provider.getAddress(extension);
            Terminal terminal = address.getTerminals()[0];

            boolean hasActiveCall = false;

            TerminalConnection[] termConnections = terminal.getTerminalConnections();
            if (termConnections != null && termConnections.length > 0) {
                for (TerminalConnection termConn : termConnections) {
                    int state = termConn.getState();
                    if (state == TerminalConnection.ACTIVE ||
                        state == TerminalConnection.RINGING) {
                        System.out.println("[HANGUP] CTI 控制分機 " + extension + " 掛斷電話");
                        termConn.getConnection().disconnect();
                        hasActiveCall = true;
                    }
                }
            }

            if (hasActiveCall) {
                return "CTI 控制：分機 " + extension + " 已掛斷電話";
            } else {
                return "CTI 控制：分機 " + extension + " 沒有活躍的通話";
            }

        } catch (Exception e) {
            return "CTI 控制掛斷失敗: " + e.getMessage();
        }
    }

    // ========================================
    // Agent狀態檢查功能
    // ========================================

    /**
     * 檢查Agent是否可接受來電
     */
    public boolean isAgentAvailable(String extension) {
        try {
            // 使用ApplicationContext來避免循環依賴
            AgentService agentService = applicationContext.getBean(AgentService.class);

            // 先檢查Agent是否登入
            String agentStatus = agentService.getAgentStatus(extension);

            // 如果沒有Agent登入，則允許通話（普通分機模式）
            if (agentStatus.contains("沒有 Agent 登入")) {
                System.out.println("[AGENT_CHECK] 分機 " + extension + " 沒有Agent登入，允許通話");
                return true;
            }

            // 有Agent登入，檢查狀態
            if (agentStatus.contains("待機中")) {
                System.out.println("[AGENT_CHECK] 分機 " + extension + " Agent處於待機狀態，允許通話");
                return true;
            } else if (agentStatus.contains("忙碌中") || agentStatus.contains("休息中")) {
                System.out.println("[AGENT_CHECK] 分機 " + extension + " Agent處於" +
                                 (agentStatus.contains("忙碌中") ? "忙碌" : "休息") + "狀態，拒絕通話");
                return false;
            }

            // 其他狀態預設允許
            return true;

        } catch (Exception e) {
            System.err.println("[AGENT_CHECK] 檢查Agent狀態失敗: " + e.getMessage());
            // 發生錯誤時預設允許通話
            return true;
        }
    }

    /**
     * 通知所有監聽者目標分機狀態變化（仿照 UnifiedPhoneService）
     */
    private void notifyAllMonitors(String targetExtension, String action, String message) {
        try {
            // 獲取所有活躍的SSE連接
            String[] activeExtensions = sseService.getActiveExtensions();

            Map<String, String> monitorEventData = new HashMap<>();
            monitorEventData.put("action", "target_status_change");
            monitorEventData.put("target", targetExtension);
            monitorEventData.put("target_action", action);
            monitorEventData.put("target_message", message);
            monitorEventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

            // 向所有活躍連接推送監聽事件
            for (String ext : activeExtensions) {
                try {
                    sseService.sendEvent(ext, "call_status_change", monitorEventData);
                    System.out.println("[MONITOR_NOTIFY] 通知 " + ext + " 目標分機 " + targetExtension + " 狀態: " + action);
                } catch (Exception e) {
                    System.err.println("[MONITOR_NOTIFY] 通知失敗: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            System.err.println("[MONITOR_NOTIFY] 監聽通知失敗: " + e.getMessage());
        }
    }

    /**
     * 檢查分機是否可接受來電（對外API）
     */
    public String checkExtensionAvailability(String extension) {
        if (isAgentAvailable(extension)) {
            return "分機 " + extension + " 可接受來電";
        } else {
            try {
                AgentService agentService = applicationContext.getBean(AgentService.class);
                String agentStatus = agentService.getAgentStatus(extension);
                if (agentStatus.contains("忙碌中")) {
                    return "分機 " + extension + " 的Agent處於忙碌狀態，暫時無法接受來電";
                } else if (agentStatus.contains("休息中")) {
                    return "分機 " + extension + " 的Agent處於休息狀態，暫時無法接受來電";
                } else {
                    return "分機 " + extension + " 暫時無法接受來電";
                }
            } catch (Exception e) {
                return "分機 " + extension + " 暫時無法接受來電";
            }
        }
    }
}