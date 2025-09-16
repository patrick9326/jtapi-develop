package com.example.jtapi_develop;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.telephony.*;
import javax.telephony.callcontrol.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.HashMap;
import javax.telephony.Address;
import javax.telephony.callcontrol.CallControlCall;
import java.lang.reflect.Method;

/**
 * 統一話機服務 - 模擬真實IP話機的所有功能
 * 整合：基本通話、多線、轉接、三方通話
 */
@Service
public class UnifiedPhoneService {
    
    private static final Logger logger = LoggerFactory.getLogger(UnifiedPhoneService.class);
    
    @Autowired
    private PhoneCallService phoneCallService;
    
    @Autowired
    private ApplicationContext applicationContext;
    
    @Autowired
    private ConferenceService conferenceService;
    
    @Autowired
    private SseService sseService;
    
    // 狀態監控備用機制
    private final ScheduledExecutorService stateMonitor = Executors.newScheduledThreadPool(1);
    private final Map<String, Map<String, LineState>> lastKnownStates = new ConcurrentHashMap<>();
    
    /**
     * 話機線路狀態
     */
    public enum LineState {
        IDLE,           // 空閒
        RINGING,        // 響鈴
        TALKING,        // 通話中
        HELD,           // 保持
        CONFERENCING,   // 會議中
        TRANSFERRING,   // 轉接中
        DISCONNECTED    // 已斷線
    }
    
    /**
     * 通話線路類（模擬話機上的一條線路）
     */
    public static class PhoneLine {
        public String lineId;
        public Call call;
        public String remoteParty;
        public LineState state;
        public long startTime;
        public boolean isIncoming;
        
        // 特殊狀態標記
        public boolean isConference = false;      // 是否為會議通話
        public boolean isTransferring = false;    // 是否正在轉接
        public String transferTarget = null;      // 轉接目標
        
        public PhoneLine(String lineId, Call call, String remoteParty, boolean isIncoming) {
            this.lineId = lineId;
            this.call = call;
            this.remoteParty = remoteParty;
            this.isIncoming = isIncoming;
            this.startTime = System.currentTimeMillis();
            this.state = LineState.RINGING;
        }
        
        public String getDisplayName() {
            String direction = isIncoming ? "來電" : "撥出";
            String status = "";
            
            if (isConference) status = " [會議]";
            if (isTransferring) status = " [轉接中→" + transferTarget + "]";
            
            return direction + ": " + remoteParty + status;
        }
    }
    
    /**
     * 話機狀態（每個分機一個）
     */
    public static class PhoneState {
        public String extension;
        public List<PhoneLine> lines;           // 所有線路
        public String activeLine;              // 當前活躍線路
        public int maxLines = 3;               // 最大線路數（1420分機實際支援3條）
        private int nextLineNumber = 1;
        
        public PhoneState(String extension) {
            this.extension = extension;
            this.lines = new ArrayList<>();
        }
        
        public String generateLineId() {
            // 找到第一個可用的線路編號 (1-3)
            for (int i = 1; i <= maxLines; i++) {
                String candidateId = extension + "_L" + i;
                boolean isUsed = lines.stream().anyMatch(line -> 
                    line.lineId.equals(candidateId) && line.state != LineState.DISCONNECTED);
                if (!isUsed) {
                    return candidateId;
                }
            }
            // 如果都被占用，使用auto格式但保持數字一致性
            return extension + "_auto_" + (lines.size() + 1);
        }
        
        public PhoneLine findLine(String lineId) {
            return lines.stream().filter(l -> l.lineId.equals(lineId)).findFirst().orElse(null);
        }
        
        public PhoneLine getActiveLine() {
            return lines.stream().filter(l -> l.lineId.equals(activeLine)).findFirst().orElse(null);
        }
        
        public List<PhoneLine> getHeldLines() {
            return lines.stream().filter(l -> l.state == LineState.HELD).collect(java.util.stream.Collectors.toList());
        }
        
        public List<PhoneLine> getRingingLines() {
            return lines.stream().filter(l -> l.state == LineState.RINGING).collect(java.util.stream.Collectors.toList());
        }
        
        public int getActiveLineCount() {
            return (int) lines.stream().filter(l -> l.state != LineState.IDLE && l.state != LineState.DISCONNECTED).count();
        }
        
        public void removeDisconnectedLines() {
            lines.removeIf(line -> line.state == LineState.DISCONNECTED);
        }
    }
    
    // 每個分機的話機狀態
    private final ConcurrentHashMap<String, PhoneState> phoneStates = new ConcurrentHashMap<>();
    
    // 在服務啟動時開始狀態監控
    public UnifiedPhoneService() {
        // 每3秒檢查一次狀態變化（作為 CallCtl 事件的備用）
        stateMonitor.scheduleWithFixedDelay(this::monitorStateChanges, 5, 3, TimeUnit.SECONDS);
        System.out.println("[STATE_MONITOR] 狀態監控備用機制已啟動");
    }
    
    // ========================================
    // 基本通話功能（像話機上的接聽/掛斷鍵）
    // ========================================
    
    /**
     * 接聽來電（綠色接聽鍵）
     */
    public String answerCall(String extension) {
        try {
            PhoneState phone = getOrCreatePhone(extension);
            
            // 找響鈴的線路
            PhoneLine ringingLine = phone.lines.stream()
                .filter(l -> l.state == LineState.RINGING)
                .findFirst().orElse(null);
                
            if (ringingLine == null) {
                // 檢查是否有新來電
                ringingLine = detectIncomingCall(extension, phone);
            }
            
            if (ringingLine == null) {
                return "沒有來電可接聽";
            }
            
            // 只Hold當前TALKING的線路，不影響已經HELD的線路
            holdActiveTalkingLines(phone, ringingLine.lineId);
            
            // 接聽
            answerLine(extension, ringingLine);
            ringingLine.state = LineState.TALKING;
            phone.activeLine = ringingLine.lineId;
            
            // *** SSE通知 ***: 接聽成功後立即通知前端刷新狀態
            sendPhoneStateChangeEvent(extension, "answer", "線路 " + ringingLine.lineId + " 已接聽");
            
            return "線路 " + ringingLine.lineId + " 接聽：" + ringingLine.getDisplayName();
            
        } catch (Exception e) {
            return "接聽失敗: " + e.getMessage();
        }
    }
    
    /**
     * 撥打電話（輸入號碼後按撥號鍵）
     */
    public String makeCall(String extension, String target) {
        try {
            // 檢查目標分機Agent狀態
            if (!isAgentAvailable(target)) {
                return "撥打失敗: 目標分機 " + target + " 的Agent目前不接受來電";
            }
            
            PhoneState phone = getOrCreatePhone(extension);
            
            // 清理斷開的線路，防止累積無效資料
            cleanupDisconnectedLines(phone);
            
            if (phone.getActiveLineCount() >= phone.maxLines) {
                return "已達線路上限";
            }
            
            // Hold當前活躍線路
            PhoneLine currentActive = phone.getActiveLine();
            if (currentActive != null) {
                holdLine(extension, currentActive);
            }
            
            // 建立新線路
            String lineId = phone.generateLineId();
            Call newCall = createCall(extension, target);
            
            PhoneLine newLine = new PhoneLine(lineId, newCall, target, false);
            newLine.state = LineState.TALKING;
            phone.lines.add(newLine);
            phone.activeLine = lineId;
            
            return "線路 " + lineId + " 撥打：" + newLine.getDisplayName();
            
        } catch (Exception e) {
            return "撥打失敗: " + e.getMessage();
        }
    }
    
    /**
     * 掛斷當前線路（紅色掛斷鍵）- 增強版，支援話機操作同步
     */
    public String hangupCurrentLine(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            // *** 關鍵修改 ***: 如果沒有活躍線路，先嘗試導入話機操作的通話
            PhoneLine activeLine = phone.getActiveLine();
            if (activeLine == null) {
                System.out.println("[UNIFIED_PHONE] 沒有活躍線路，嘗試導入話機操作的通話...");
                detectAndImportExistingCalls(extension, phone);
                activeLine = phone.getActiveLine();
                
                if (activeLine == null) {
                    // 導入後仍然沒有活躍線路，嘗試掛斷任何找到的通話
                    if (!phone.lines.isEmpty()) {
                        // 有通話但沒有活躍線路，掛斷第一個通話
                        PhoneLine firstLine = phone.lines.get(0);
                        System.out.println("[UNIFIED_PHONE] 嘗試掛斷第一個通話: " + firstLine.lineId);
                        return hangupSpecificLine(extension, firstLine.lineId);
                    } else {
                        return "沒有找到任何通話可掛斷";
                    }
                }
                
                System.out.println("[UNIFIED_PHONE] 成功導入話機通話，現在活躍線路: " + activeLine.lineId);
            }
            
            // 掛斷
            disconnectLine(extension, activeLine);
            activeLine.state = LineState.DISCONNECTED;
            phone.lines.remove(activeLine);
            
            // *** SSE通知 ***: 掛斷成功後通知前端刷新狀態
            sendPhoneStateChangeEvent(extension, "hangup", "線路 " + activeLine.lineId + " 已掛斷");
            
            // 自動切換到下一條線路
            PhoneLine nextLine = phone.getHeldLines().stream().findFirst().orElse(null);
            if (nextLine != null) {
                unholdLine(extension, nextLine);
                phone.activeLine = nextLine.lineId;
                
                // *** SSE通知 ***: 線路切換
                sendPhoneStateChangeEvent(extension, "line_switch", "切換到線路 " + nextLine.lineId);
                
                return "線路 " + activeLine.lineId + " 已掛斷，切換到 " + nextLine.lineId;
            } else {
                phone.activeLine = null;
                
                // 檢查 Agent 模式，如果是 Manual-in 則自動切換到 AUX
                String result = "線路 " + activeLine.lineId + " 已掛斷";
                String auxResult = checkAndSwitchToAuxIfManualIn(extension);
                if (auxResult != null) {
                    result += "\n" + auxResult;
                }
                
                return result;
            }
            
        } catch (Exception e) {
            return "掛斷失敗: " + e.getMessage();
        }
    }

    /**
     * 掛斷指定線路 - 增強版，支援話機操作同步
     */
    public String hangupSpecificLine(String extension, String lineId) {
    try {
        // 先檢查是否是會議通話
        String sessionId = conferenceService.extensionToSessionMap.get(extension);
        if (sessionId != null) {
            ConferenceService.ConferenceSession session = conferenceService.activeSessions.get(sessionId);
            if (session != null && session.isActive) {
                // 使用會議服務掛斷
                String result = conferenceService.leaveConference(extension);
                return "會議掛斷結果: " + result;
            }
        }
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            if (lineId == null || lineId.isEmpty()) {
                return "請指定要掛斷的線路ID";
            }
            
            PhoneLine targetLine = phone.findLine(lineId);
            if (targetLine == null) {
                // *** 關鍵修改 ***: 如果找不到指定線路，先嘗試導入話機操作的通話
                System.out.println("[UNIFIED_PHONE] 找不到線路 " + lineId + "，嘗試導入話機操作的通話...");
                detectAndImportExistingCalls(extension, phone);
                targetLine = phone.findLine(lineId);
                
                if (targetLine == null) {
                    // 嘗試模糊匹配線路ID
                    targetLine = findLineByFuzzyMatch(phone, lineId);
                    if (targetLine == null) {
                        return "找不到指定線路 " + lineId + "，請檢查線路ID是否正確";
                    }
                }
                
                System.out.println("[UNIFIED_PHONE] 成功導入話機通話，找到目標線路: " + targetLine.lineId);
            }
            
            if (targetLine.state == LineState.DISCONNECTED) {
                return "線路 " + lineId + " 已經斷線";
            }
            
            // 如果線路是 Hold 狀態，先恢復再掛斷
            if (targetLine.state == LineState.HELD) {
                try {
                    unholdLine(extension, targetLine);
                    Thread.sleep(500); // 等待 unhold 完成
                } catch (Exception e) {
                    System.err.println("[UNIFIED_PHONE] 恢復 Hold 線路失敗，嘗試直接掛斷: " + e.getMessage());
                }
            }
            
            // 掛斷指定線路
            disconnectLine(extension, targetLine);
            targetLine.state = LineState.DISCONNECTED;
            phone.lines.remove(targetLine);
            
            // *** SSE通知 ***: 掛斷成功後通知前端刷新狀態
            sendPhoneStateChangeEvent(extension, "hangup", "線路 " + lineId + " 已掛斷");
            
            // 如果掛斷的是當前活躍線路，需要處理活躍線路切換
            if (lineId.equals(phone.activeLine)) {
                // 自動切換到下一條線路
                PhoneLine nextLine = phone.getHeldLines().stream().findFirst().orElse(null);
                if (nextLine != null) {
                    unholdLine(extension, nextLine);
                    phone.activeLine = nextLine.lineId;
                    
                    // *** SSE通知 ***: 線路切換
                    sendPhoneStateChangeEvent(extension, "line_switch", "切換到線路 " + nextLine.lineId);
                    
                    return "線路 " + lineId + " 已掛斷，切換到 " + nextLine.lineId;
                } else {
                    phone.activeLine = null;
                    
                    // 檢查 Agent 模式，如果是 Manual-in 則自動切換到 AUX
                    String result = "線路 " + lineId + " 已掛斷";
                    String auxResult = checkAndSwitchToAuxIfManualIn(extension);
                    if (auxResult != null) {
                        result += "\n" + auxResult;
                    }
                    
                    return result;
                }
            } else {
                // 掛斷的不是活躍線路，只需要移除該線路
                return "線路 " + lineId + " 已掛斷（非活躍線路）";
            }
            
        } catch (Exception e) {
            return "掛斷指定線路失敗: " + e.getMessage();
        }
    }
    
    // ========================================
    // 多線功能（像話機上的線路切換鍵）- 修正版
    // ========================================
    
    /**
     * Hold當前線路（Hold鍵）
     */
    public String holdCurrentLine(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            // *** 關鍵修改 ***: 如果沒有活躍線路，先嘗試導入話機操作的通話
            PhoneLine activeLine = phone.getActiveLine();
            if (activeLine == null) {
                System.out.println("[UNIFIED_PHONE] 沒有活躍線路，嘗試導入話機操作的通話...");
                detectAndImportExistingCalls(extension, phone);
                activeLine = phone.getActiveLine();
                
                if (activeLine == null) {
                    // 導入後仍然沒有活躍線路，嘗試Hold任何找到的通話
                    if (!phone.lines.isEmpty()) {
                        // 有通話但沒有活躍線路，Hold第一個通話
                        PhoneLine firstLine = phone.lines.get(0);
                        System.out.println("[UNIFIED_PHONE] 嘗試Hold第一個通話: " + firstLine.lineId);
                        
                        holdLine(extension, firstLine);
                        firstLine.state = LineState.HELD;
                        phone.activeLine = null;
                        
                        // *** SSE通知 ***: Hold成功後通知前端刷新狀態
                        sendPhoneStateChangeEvent(extension, "hold", "線路 " + firstLine.lineId + " 已保持");
                        
                        return "線路 " + firstLine.lineId + " 已保持";
                    } else {
                        return "沒有找到任何通話可保持";
                    }
                }
                
                System.out.println("[UNIFIED_PHONE] 成功導入話機通話，現在活躍線路: " + activeLine.lineId);
            }
            
            holdLine(extension, activeLine);
            activeLine.state = LineState.HELD;
            phone.activeLine = null;
            
            // *** SSE通知 ***: Hold成功後通知前端刷新狀態
            sendPhoneStateChangeEvent(extension, "hold", "線路 " + activeLine.lineId + " 已保持");
            
            return "線路 " + activeLine.lineId + " 已保持";
            
        } catch (Exception e) {
            return "Hold失敗: " + e.getMessage();
        }
    }
    
    /**
     * 一般的 Unhold 功能（恢復被 Hold 的通話）
     */
    public String unholdCall(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            // 找到被 Hold 的線路
            List<PhoneLine> heldLines = phone.getHeldLines();
            if (heldLines.isEmpty()) {
                return "沒有保持中的線路可以恢復";
            }
            
            // 恢復第一條被 Hold 的線路
            PhoneLine heldLine = heldLines.get(0);
            
            // 先 Hold 當前活躍線路（如果有的話）
            PhoneLine currentActive = phone.getActiveLine();
            if (currentActive != null && !currentActive.lineId.equals(heldLine.lineId)) {
                holdLine(extension, currentActive);
                currentActive.state = LineState.HELD;
            }
            
            // 恢復被 Hold 的線路
            unholdLine(extension, heldLine);
            heldLine.state = LineState.TALKING;
            phone.activeLine = heldLine.lineId;
            
            // *** SSE通知 ***: Unhold成功後通知前端刷新狀態
            sendPhoneStateChangeEvent(extension, "unhold", "線路 " + heldLine.lineId + " 已恢復");
            
            return "線路 " + heldLine.lineId + " 已恢復：" + heldLine.getDisplayName();
            
        } catch (Exception e) {
            return "恢復通話失敗: " + e.getMessage();
        }
    }
    
    /**
     * 指定線路 Hold
     */
    public String holdSpecificLine(String extension, String lineId) {
        try {
            PhoneState phone = getOrCreatePhone(extension);
            
            if (lineId == null || lineId.isEmpty()) {
                return "請指定要Hold的線路ID";
            }
            
            PhoneLine targetLine = phone.findLine(lineId);
            if (targetLine == null) {
                // *** 關鍵修改 ***: 如果找不到指定線路，先嘗試導入話機操作的通話
                System.out.println("[UNIFIED_PHONE] 找不到線路 " + lineId + "，嘗試導入話機操作的通話...");
                detectAndImportExistingCalls(extension, phone);
                targetLine = phone.findLine(lineId);
                
                if (targetLine == null) {
                    // 嘗試模糊匹配線路ID
                    targetLine = findLineByFuzzyMatch(phone, lineId);
                    if (targetLine == null) {
                        return "找不到指定線路 " + lineId + "，請檢查線路ID是否正確";
                    }
                }
                
                System.out.println("[UNIFIED_PHONE] 成功導入話機通話，找到目標線路: " + targetLine.lineId);
            }
            
            // 檢查線路狀態，但允許更多彈性
            if (targetLine.state == LineState.IDLE) {
                return "線路 " + lineId + " 沒有通話，無法Hold";
            }
            if (targetLine.state == LineState.HELD) {
                return "線路 " + lineId + " 已經是Hold狀態";
            }
            
            // 執行 Hold
            holdLine(extension, targetLine);
            targetLine.state = LineState.HELD;
            
            // 如果是當前活躍線路，清除活躍線路標記
            if (lineId.equals(phone.activeLine)) {
                phone.activeLine = null;
            }
            
            return "線路 " + lineId + " 已Hold：" + targetLine.getDisplayName();
            
        } catch (Exception e) {
            return "指定線路Hold失敗: " + e.getMessage();
        }
    }
    
    /**
     * 指定線路 Unhold
     */
    public String unholdSpecificLine(String extension, String lineId) {
        try {
            PhoneState phone = getOrCreatePhone(extension);
            
            if (lineId == null || lineId.isEmpty()) {
                return "請指定要Unhold的線路ID";
            }
            
            PhoneLine targetLine = phone.findLine(lineId);
            if (targetLine == null) {
                // *** 關鍵修改 ***: 如果找不到指定線路，先嘗試導入話機操作的通話
                System.out.println("[UNIFIED_PHONE] 找不到線路 " + lineId + "，嘗試導入話機操作的通話...");
                detectAndImportExistingCalls(extension, phone);
                targetLine = phone.findLine(lineId);
                
                if (targetLine == null) {
                    // 嘗試模糊匹配線路ID
                    targetLine = findLineByFuzzyMatch(phone, lineId);
                    if (targetLine == null) {
                        return "找不到指定線路 " + lineId + "，請檢查線路ID是否正確";
                    }
                }
                
                System.out.println("[UNIFIED_PHONE] 成功導入話機通話，找到目標線路: " + targetLine.lineId);
            }
            
            // 檢查線路狀態，但允許更多彈性
            if (targetLine.state == LineState.IDLE) {
                return "線路 " + lineId + " 沒有通話，無法Unhold";
            }
            if (targetLine.state == LineState.TALKING) {
                // 實體話機可能已經 hold，但系統狀態還沒更新
                // 嘗試執行 unhold 操作來同步狀態
                System.out.println("[UNIFIED_PHONE] 線路顯示 TALKING 但可能實際是 HELD，嘗試執行 unhold...");
                try {
                    // 先 Hold 當前活躍線路（如果有的話）
                    PhoneLine currentActive = phone.getActiveLine();
                    if (currentActive != null && !currentActive.lineId.equals(lineId)) {
                        holdLine(extension, currentActive);
                        currentActive.state = LineState.HELD;
                    }
                    
                    // 執行 unhold 操作
                    unholdLine(extension, targetLine);
                    phone.activeLine = lineId;
                    
                    sendPhoneStateChangeEvent(extension, "unhold", "線路 " + lineId + " 已恢復");
                    return "線路 " + lineId + " 已Unhold：" + targetLine.getDisplayName();
                } catch (Exception e) {
                    System.out.println("[UNIFIED_PHONE] Unhold 操作失敗: " + e.getMessage());
                    // 如果 unhold 失敗，但線路確實是通話中，則認為操作成功
                    phone.activeLine = lineId;
                    return "線路 " + lineId + " 已是通話中狀態";
                }
            }
            
            // 先 Hold 當前活躍線路（如果有的話）
            PhoneLine currentActive = phone.getActiveLine();
            if (currentActive != null && !currentActive.lineId.equals(lineId)) {
                holdLine(extension, currentActive);
                currentActive.state = LineState.HELD;
            }
            
            // 恢復指定線路
            unholdLine(extension, targetLine);
            targetLine.state = LineState.TALKING;
            phone.activeLine = lineId;
            
            // *** SSE通知 ***: Unhold成功後通知前端刷新狀態
            sendPhoneStateChangeEvent(extension, "unhold", "線路 " + lineId + " 已恢復");
            
            return "線路 " + lineId + " 已Unhold：" + targetLine.getDisplayName();
            
        } catch (Exception e) {
            return "指定線路Unhold失敗: " + e.getMessage();
        }
    }

    /**
     * 一般的 Hold 功能（保持當前活躍通話）
     */
    public String holdActiveCall(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            PhoneLine activeLine = phone.getActiveLine();
            if (activeLine == null) return "沒有活躍線路可以保持";
            
            if (activeLine.state != LineState.TALKING) {
                return "線路 " + activeLine.lineId + " 不是通話狀態，無法保持";
            }
            
            // 執行 Hold
            holdLine(extension, activeLine);
            activeLine.state = LineState.HELD;
            phone.activeLine = null;
            
            return "線路 " + activeLine.lineId + " 已保持：" + activeLine.getDisplayName();
            
        } catch (Exception e) {
            return "保持通話失敗: " + e.getMessage();
        }
    }

    /**
     * 智能 Hold/Unhold 切換
     */
    public String toggleHoldCall(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            PhoneLine activeLine = phone.getActiveLine();
            List<PhoneLine> heldLines = phone.getHeldLines();
            
            if (activeLine != null && activeLine.state == LineState.TALKING) {
                // 有活躍通話，執行 Hold
                return holdActiveCall(extension);
            } else if (!heldLines.isEmpty()) {
                // 沒有活躍通話但有保持的通話，執行 Unhold
                return unholdCall(extension);
            } else {
                return "沒有可操作的通話";
            }
            
        } catch (Exception e) {
            return "Hold/Unhold 切換失敗: " + e.getMessage();
        }
    }
    
    /**
     * 切換到指定線路（線路選擇鍵）
     */
    public String switchToLine(String extension, String lineId) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            PhoneLine targetLine = phone.findLine(lineId);
            if (targetLine == null) return "線路不存在";
            
            // Hold當前活躍線路
            PhoneLine currentActive = phone.getActiveLine();
            if (currentActive != null && !currentActive.lineId.equals(lineId)) {
                holdLine(extension, currentActive);
                currentActive.state = LineState.HELD;
            }
            
            // 激活目標線路
            if (targetLine.state == LineState.HELD) {
                unholdLine(extension, targetLine);
            }
            targetLine.state = LineState.TALKING;
            phone.activeLine = lineId;
            
            return "已切換到線路 " + lineId + ": " + targetLine.getDisplayName();
            
        } catch (Exception e) {
            return "切換失敗: " + e.getMessage();
        }
    }
    
    /**
     * 快速切換（像話機的Flash鍵，在兩條線路間切換）
     */
    public String flashSwitch(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            List<PhoneLine> availableLines = phone.lines.stream()
                .filter(l -> l.state == LineState.TALKING || l.state == LineState.HELD)
                .collect(java.util.stream.Collectors.toList());
                
            if (availableLines.size() < 2) {
                return "需要至少兩條線路才能切換";
            }
            
            // 找到非當前活躍的線路
            PhoneLine targetLine = availableLines.stream()
                .filter(l -> !l.lineId.equals(phone.activeLine))
                .findFirst().orElse(null);
                
            if (targetLine != null) {
                return switchToLine(extension, targetLine.lineId);
            }
            
            return "無法切換";
            
        } catch (Exception e) {
            return "Flash切換失敗: " + e.getMessage();
        }
    }
    
    // ========================================
    // 指定線路撥號功能（新增）
    // ========================================
    
    /**
     * 指定線路撥打電話（新增線路選擇功能）
     */
    public String makeCallOnSpecificLine(String extension, String target, String preferredLineId) {
        try {
            // 檢查目標分機Agent狀態
            if (!isAgentAvailable(target)) {
                return "撥打失敗: 目標分機 " + target + " 的Agent目前不接受來電";
            }
            
            PhoneState phone = getOrCreatePhone(extension);
            
            // 清理斷開的線路，防止累積無效資料
            cleanupDisconnectedLines(phone);
            
            // 檢查指定線路是否真的可用
            if (preferredLineId != null) {
                PhoneLine existingLine = phone.findLine(preferredLineId);
                if (existingLine != null && existingLine.state != LineState.IDLE) {
                    return "線路 " + preferredLineId + " 正在使用中，無法撥號";
                }
            }
            
            if (phone.getActiveLineCount() >= phone.maxLines) {
                return "已達線路上限";
            }
            
            // 檢查指定線路是否可用
            if (preferredLineId != null && !preferredLineId.isEmpty()) {
                PhoneLine existingLine = phone.findLine(preferredLineId);
                if (existingLine != null) {
                    return "指定線路 " + preferredLineId + " 已被使用";
                }
            }
            
            // Hold當前活躍線路
            PhoneLine currentActive = phone.getActiveLine();
            if (currentActive != null) {
                holdLine(extension, currentActive);
                currentActive.state = LineState.HELD;
            }
            
            // 建立新線路（使用指定的線路ID或自動生成）
            String lineId = (preferredLineId != null && !preferredLineId.isEmpty()) 
                           ? preferredLineId 
                           : phone.generateLineId();
            
            Call newCall = createCall(extension, target);
            
            PhoneLine newLine = new PhoneLine(lineId, newCall, target, false);
            newLine.state = LineState.TALKING;
            phone.lines.add(newLine);
            phone.activeLine = lineId;
            
            return "線路 " + lineId + " 撥打成功：" + newLine.getDisplayName();
            
        } catch (Exception e) {
            return "指定線路撥打失敗: " + e.getMessage();
        }
    }

    /**
     * 取得可用線路列表 (本地狀態)
     */
    public String getAvailableLines(String extension) {
        PhoneState phone = getOrCreatePhone(extension);
        
        StringBuilder result = new StringBuilder();
        result.append("=== 可用線路狀態 (本地) ===\n");
        result.append("最大線路數：").append(phone.maxLines).append("\n");
        result.append("已使用線路：").append(phone.getActiveLineCount()).append("\n");
        result.append("可用線路數：").append(phone.maxLines - phone.getActiveLineCount()).append("\n\n");
        
        // 顯示建議的線路ID
        if (phone.getActiveLineCount() < phone.maxLines) {
            String nextLineId = phone.generateLineId();
            result.append("建議使用線路ID：").append(nextLineId).append("\n");
        }
        
        return result.toString();
    }
    
    /**
     * 從Server查詢實際可用線路數量
     */
    public String getServerAvailableLines(String extension) {
        StringBuilder result = new StringBuilder();
        result.append("=== Server端實際線路狀態 ===\n");
        result.append("分機：").append(extension).append("\n");
        result.append("查詢時間：").append(new java.util.Date()).append("\n\n");
        
        try {
            // 從Server獲取實際連線狀態
            var conn = phoneCallService.getExtensionConnection(extension);
            if (conn == null) {
                result.append("❌ 分機未連線到CTI系統\n");
                return result.toString();
            }
            
            var extensionConn = (PhoneCallService.ExtensionConnection) conn;
            if (extensionConn.terminal == null) {
                result.append("❌ 分機終端不可用\n");
                return result.toString();
            }
            
            // 查詢Server端的終端連線
            TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
            int activeConnections = 0;
            int ringingConnections = 0;
            int heldConnections = 0;
            int totalConnections = 0;
            
            if (termConnections != null) {
                totalConnections = termConnections.length;
                result.append("Server回報終端連線數：").append(totalConnections).append("\n\n");
                
                for (int i = 0; i < termConnections.length; i++) {
                    TerminalConnection termConn = termConnections[i];
                    int state = termConn.getState();
                    
                    // 嘗試找到對應的線路ID
                    String lineId = null;
                    PhoneState phone = phoneStates.get(extension);
                    if (phone != null) {
                        for (PhoneLine line : phone.lines) {
                            if (line.call != null && line.call.equals(termConn.getConnection().getCall())) {
                                lineId = line.lineId;
                                break;
                            }
                        }
                    }
                    
                    result.append("連線 ").append(i + 1);
                    if (lineId != null) {
                        result.append(" [LineID: ").append(lineId).append("]");
                    }
                    result.append(": ");
                    
                    switch (state) {
                        case TerminalConnection.ACTIVE:
                            result.append("🟢 通話中 (ACTIVE)");
                            activeConnections++;
                            break;
                        case TerminalConnection.RINGING:
                            result.append("🔔 響鈴中 (RINGING)");
                            ringingConnections++;
                            break;
                        case TerminalConnection.PASSIVE:
                            result.append("🟡 被動狀態 (PASSIVE)");
                            break;
                        case TerminalConnection.DROPPED:
                            result.append("❌ 已斷開 (DROPPED)");
                            break;
                        case TerminalConnection.IDLE:
                            result.append("⚪ 空閒 (IDLE)");
                            break;
                        case TerminalConnection.UNKNOWN:
                            result.append("❓ 未知 (UNKNOWN)");
                            break;
                        default:
                            result.append("❓ 狀態碼: " + state);
                    }
                    
                    try {
                        // 獲取通話資訊
                        Call call = termConn.getConnection().getCall();
                        if (call != null) {
                            Connection[] callConnections = call.getConnections();
                            if (callConnections != null) {
                                result.append(" [通話方數: ").append(callConnections.length).append("]");
                            } else {
                                result.append(" [通話方數: 0]");
                            }
                            
                            // 檢查是否為Hold狀態 (根據JTAPI標準)
                            if (termConn instanceof javax.telephony.callcontrol.CallControlTerminalConnection) {
                                javax.telephony.callcontrol.CallControlTerminalConnection cctc = 
                                    (javax.telephony.callcontrol.CallControlTerminalConnection) termConn;
                                int callControlState = cctc.getCallControlState();
                                
                                // 詳細狀態檢查
                                switch (callControlState) {
                                    case javax.telephony.callcontrol.CallControlTerminalConnection.HELD:
                                        result.append(" 🟠 [HELD]");
                                        heldConnections++;
                                        // 如果是Hold狀態，修改主要狀態顯示
                                        if (state == TerminalConnection.ACTIVE) {
                                            result.setLength(result.length() - "🟢 通話中 (ACTIVE)".length());
                                            result.append("🟠 Hold中 [HELD]");
                                        }
                                        break;
                                    case javax.telephony.callcontrol.CallControlTerminalConnection.TALKING:
                                        result.append(" 💬 [TALKING]");
                                        break;
                                    case javax.telephony.callcontrol.CallControlTerminalConnection.RINGING:
                                        result.append(" 📞 [CC_RINGING]");
                                        break;
                                    case javax.telephony.callcontrol.CallControlTerminalConnection.BRIDGED:
                                        result.append(" 🌉 [BRIDGED]");
                                        break;
                                    case javax.telephony.callcontrol.CallControlTerminalConnection.INUSE:
                                        result.append(" 📱 [INUSE]");
                                        break;
                                }
                            }
                            
                            // 找到對方號碼 - 使用修正後的邏輯過濾 Connection ID
                            String remoteParty = findRemoteParty(call, extension);
                            
                            // *** 修改：處理 null 值（幽靈通話） ***
                            if (remoteParty == null) {
                                result.append(" ⚠️ [監聽殘留]");
                            } else if (!"未知".equals(remoteParty)) {
                                result.append(" ↔ ").append(remoteParty);
                            } else {
                                // 如果 findRemoteParty 找不到，使用原來的邏輯作為備選
                                for (Connection callConn : callConnections) {
                                    String addr = callConn.getAddress().getName();
                                    if (!addr.equals(extension) && !addr.matches("49\\d{4}")) {
                                        result.append(" ↔ ").append(addr);
                                        break;
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        result.append(" [查詢通話資訊失敗: ").append(e.getMessage()).append("]");
                    }
                    
                    result.append("\n");
                }
            } else {
                result.append("Server回報：無終端連線\n");
            }
            
            // 統計摘要
            result.append("\n=== 統計摘要 ===\n");
            result.append("總連線數：").append(totalConnections).append("\n");
            result.append("通話中：").append(activeConnections).append("\n");
            result.append("響鈴中：").append(ringingConnections).append("\n");
            result.append("Hold中：").append(heldConnections).append("\n");
            
            // 計算可用線路數（基於Avaya系統通常的限制）
            int busyLines = activeConnections + ringingConnections + heldConnections;
            int maxLines = 3; // 1420分機實際支援3條線路
            int availableLines = maxLines - busyLines;
            
            result.append("忙線數：").append(busyLines).append("\n");
            result.append("預估可用線路：").append(Math.max(0, availableLines)).append("/").append(maxLines).append("\n");
            
            if (availableLines > 0) {
                result.append("✅ 可以建立新通話\n");
            } else {
                result.append("❌ 已達線路上限，無法建立新通話\n");
            }
            
        } catch (Exception e) {
            result.append("❌ 查詢Server狀態失敗：").append(e.getMessage()).append("\n");
            e.printStackTrace();
        }
        
        return result.toString();
    }
    
    // ========================================
    // 轉接功能（像話機的Transfer鍵）
    // ========================================
    
    /**
     * 一段轉接（盲轉）- 直接轉接不諮詢
     */
    public String blindTransfer(String extension, String target) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            PhoneLine activeLine = phone.getActiveLine();
            if (activeLine == null) return "沒有活躍線路可轉接";
            
            String originalParty = activeLine.remoteParty;
            
            // 執行一段轉接 - 直接重新連接
            try {
                if (activeLine.call instanceof CallControlCall) {
                    CallControlCall controlCall = (CallControlCall) activeLine.call;
                    
                    // 找到原通話的另一方連線
                    Connection[] connections = controlCall.getConnections();
                    for (Connection connection : connections) {
                        if (connection.getAddress().getName().equals(extension)) {
                            // 使用 redirect 方法進行一段轉接
                            if (connection instanceof CallControlConnection) {
                                CallControlConnection ccConn = (CallControlConnection) connection;
                                ccConn.redirect(target);
                                
                                // 移除線路
                                phone.lines.remove(activeLine);
                                phone.activeLine = null;
                                
                                return "一段轉接成功：" + originalParty + " → " + target;
                            }
                        }
                    }
                }
                
                // 如果 redirect 不支援，使用替代方法
                return blindTransferAlternative(extension, target, activeLine, phone);
                
            } catch (Exception e) {
                System.err.println("[BLIND_TRANSFER] Redirect 失敗: " + e.getMessage());
                return blindTransferAlternative(extension, target, activeLine, phone);
            }
            
        } catch (Exception e) {
            return "一段轉接失敗: " + e.getMessage();
        }
    }
    
    /**
     * 一段轉接的替代方法
     */
    private String blindTransferAlternative(String extension, String target, PhoneLine activeLine, PhoneState phone) {
        try {
            String originalParty = activeLine.remoteParty;
            
            // 先掛斷現有通話
            disconnectLine(extension, activeLine);
            phone.lines.remove(activeLine);
            phone.activeLine = null;
            
            // 等待一下
            Thread.sleep(1000);
            
            // 建立新通話：目標 → 原通話方
            var conn = phoneCallService.getExtensionConnection(extension);
            var extensionConn = (PhoneCallService.ExtensionConnection) conn;
            
            // 嘗試讓目標分機撥打給原通話方
            // 注意：這個方法可能需要系統支援第三方通話控制
            Call bridgeCall = extensionConn.provider.createCall();
            
            // 使用分機作為橋接，快速掛斷讓兩方直接連線
            // 這是一個簡化的實現，實際效果可能因系統而異
            
            return "一段轉接完成（簡化模式）：已斷開 " + extension + "，請手動聯繫 " + target + " 接聽來自 " + originalParty + " 的通話";
            
        } catch (Exception e) {
            return "一段轉接替代方法失敗: " + e.getMessage();
        }
    }
    
    /**
     * 開始轉接（Transfer鍵 + 撥號）- 二段轉接
     */
    public String startTransfer(String extension, String target) {
        try {
            // 檢查轉接目標Agent狀態
            if (!isAgentAvailable(target)) {
                return "轉接失敗: 目標分機 " + target + " 的Agent目前不接受來電";
            }
            
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            PhoneLine activeLine = phone.getActiveLine();
            if (activeLine == null) return "沒有活躍線路可轉接";
            
            // 標記為轉接狀態
            activeLine.isTransferring = true;
            activeLine.transferTarget = target;
            
            // Hold當前線路
            holdLine(extension, activeLine);
            activeLine.state = LineState.HELD;
            
            // 撥打給轉接目標
            String lineId = phone.generateLineId();
            Call consultCall = createCall(extension, target);
            
            PhoneLine consultLine = new PhoneLine(lineId, consultCall, target, false);
            consultLine.state = LineState.TALKING;
            phone.lines.add(consultLine);
            phone.activeLine = lineId;
            
            return "二段轉接諮詢開始：正在連接 " + target + "，確認後按【完成轉接】或按【取消轉接】";
            
        } catch (Exception e) {
            return "二段轉接開始失敗: " + e.getMessage();
        }
    }
    
    /**
     * 完成轉接（再按一次Transfer鍵）
     */
    public String completeTransfer(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            // 找轉接中的線路
            PhoneLine transferringLine = phone.lines.stream()
                .filter(l -> l.isTransferring)
                .findFirst().orElse(null);
                
            if (transferringLine == null) return "沒有進行中的轉接";
            
            PhoneLine consultLine = phone.getActiveLine();
            if (consultLine == null) return "沒有諮詢線路";
            
            // 執行轉接
            try {
                if (transferringLine.call instanceof CallControlCall && 
                    consultLine.call instanceof CallControlCall) {
                    CallControlCall heldCall = (CallControlCall) transferringLine.call;
                    CallControlCall consultCall = (CallControlCall) consultLine.call;
                    
                    // 嘗試轉接
                    consultCall.transfer(heldCall);
                    
                    // 清理線路
                    phone.lines.remove(transferringLine);
                    phone.lines.remove(consultLine);
                    phone.activeLine = null;
                    
                    return "二段轉接完成：" + transferringLine.remoteParty + " → " + consultLine.remoteParty;
                }
            } catch (Exception e) {
                // 轉接失敗，恢復狀態
                transferringLine.isTransferring = false;
                transferringLine.transferTarget = null;
                return "轉接失敗: " + e.getMessage() + "，可按【取消轉接】恢復通話";
            }
            
            return "轉接失敗";
            
        } catch (Exception e) {
            return "完成轉接失敗: " + e.getMessage();
        }
    }
    
    /**
     * 取消轉接（在諮詢階段取消）
     */
    public String cancelTransfer(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            // 找轉接中的線路
            PhoneLine transferringLine = phone.lines.stream()
                .filter(l -> l.isTransferring)
                .findFirst().orElse(null);
                
            if (transferringLine == null) return "沒有進行中的轉接可取消";
            
            PhoneLine consultLine = phone.getActiveLine();
            
            // 掛斷諮詢通話
            if (consultLine != null) {
                disconnectLine(extension, consultLine);
                phone.lines.remove(consultLine);
            }
            
            // 恢復原始通話
            transferringLine.isTransferring = false;
            transferringLine.transferTarget = null;
            unholdLine(extension, transferringLine);
            transferringLine.state = LineState.TALKING;
            phone.activeLine = transferringLine.lineId;
            
            return "轉接已取消，已恢復與 " + transferringLine.remoteParty + " 的通話";
            
        } catch (Exception e) {
            return "取消轉接失敗: " + e.getMessage();
        }
    }
    
    // ========================================
    // 三方通話功能（像話機的Conference鍵）
    // ========================================
    
    /**
     * 建立三方通話（Conference鍵）
     */
    public String startConference(String extension) {
        try {
            // *** 關鍵修復 ***: 使用 getOrCreatePhone 而不是直接 get，確保話機狀態存在
            PhoneState phone = getOrCreatePhone(extension);
            
            List<PhoneLine> availableLines = phone.lines.stream()
                .filter(l -> l.state == LineState.TALKING || l.state == LineState.HELD)
                .collect(java.util.stream.Collectors.toList());
                
            if (availableLines.size() < 2) {
                return "需要至少兩條線路才能建立會議";
            }
            
            PhoneLine line1 = availableLines.get(0);
            PhoneLine line2 = availableLines.get(1);
            
            try {
                if (line1.call instanceof CallControlCall && 
                    line2.call instanceof CallControlCall) {
                    CallControlCall call1 = (CallControlCall) line1.call;
                    CallControlCall call2 = (CallControlCall) line2.call;
                    
                    // 建立會議
                    call1.conference(call2);
                    
                    // 標記為會議狀態
                    line1.isConference = true;
                    line1.state = LineState.CONFERENCING;
                    line2.isConference = true;
                    line2.state = LineState.CONFERENCING;
                    
                    phone.activeLine = line1.lineId;
                    
                    return "三方會議建立成功：" + extension + " + " + 
                           line1.remoteParty + " + " + line2.remoteParty;
                }
            } catch (Exception e) {
                return "會議建立失敗: " + e.getMessage();
            }
            
            return "會議建立失敗";
            
        } catch (Exception e) {
            return "建立會議失敗: " + e.getMessage();
        }
    }
    
    // ========================================
    // 話機狀態查看
    // ========================================
    
    /**
     * 顯示話機狀態（像話機LCD顯示屏）
     */
    public String getPhoneDisplay(String extension) {
        PhoneState phone = getOrCreatePhone(extension);
        
        // 自動檢測並導入現有通話
        detectAndImportExistingCalls(extension, phone);
        
        StringBuilder display = new StringBuilder();
        display.append("=== 話機 ").append(extension).append(" ===\n");
        
        if (phone.lines.isEmpty()) {
            display.append("所有線路空閒\n");
            return display.toString();
        }
        
        for (int i = 0; i < phone.lines.size(); i++) {
            PhoneLine line = phone.lines.get(i);
            String marker = line.lineId.equals(phone.activeLine) ? ">>> " : "    ";
            
            display.append(marker)
                   .append("L").append(i + 1).append(": ")
                   .append(getStateDisplay(line.state)).append(" ")
                   .append(line.getDisplayName()).append("\n");
        }
        
        return display.toString();
    }
    
    /**
     * 清理並刷新話機狀態
     */
    public String cleanupAndRefresh(String extension) {
        PhoneState phone = getOrCreatePhone(extension);
        
        // 完全清除現有線路
        int beforeCount = phone.lines.size();
        phone.lines.clear();
        phone.activeLine = null;
        
        // 重新檢測並導入
        detectAndImportExistingCalls(extension, phone);
        
        int afterCount = phone.lines.size();
        
        return "清理完成：移除 " + beforeCount + " 條舊線路，重新導入 " + afterCount + " 條線路\n" +
               getPhoneDisplay(extension);
    }
    
    /**
     * 手動導入現有通話
     */
    public String importExistingCalls(String extension) {
        PhoneState phone = getOrCreatePhone(extension);
        int beforeCount = phone.lines.size();
        
        detectAndImportExistingCalls(extension, phone);
        
        int afterCount = phone.lines.size();
        int importedCount = afterCount - beforeCount;
        
        if (importedCount > 0) {
            return "成功導入 " + importedCount + " 條現有通話\n" + getPhoneDisplay(extension);
        } else {
            return "沒有發現新的通話可導入\n" + getPhoneDisplay(extension);
        }
    }
    
    /**
     * 調試現有通話的原始信息
     */
    public String debugExistingCalls(String extension) {
        StringBuilder debug = new StringBuilder();
        debug.append("=== 調試通話信息 ").append(extension).append(" ===\n");
        
        try {
            var conn = phoneCallService.getExtensionConnection(extension);
            if (conn == null) {
                return debug.append("無法取得分機連線").toString();
            }
            
            var extensionConn = (PhoneCallService.ExtensionConnection) conn;
            if (extensionConn.terminal == null) {
                return debug.append("分機沒有Terminal").toString();
            }
            
            TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
            if (termConnections == null || termConnections.length == 0) {
                return debug.append("沒有找到TerminalConnection").toString();
            }
            
            debug.append("找到 ").append(termConnections.length).append(" 個TerminalConnection:\n");
            
            for (int i = 0; i < termConnections.length; i++) {
                TerminalConnection termConn = termConnections[i];
                debug.append("\n--- TerminalConnection ").append(i + 1).append(" ---\n");
                debug.append("狀態: ").append(getTerminalConnectionStateName(termConn.getState())).append("\n");
                
                if (termConn instanceof CallControlTerminalConnection) {
                    CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                    debug.append("CallControl狀態: ").append(getCallControlStateName(ccTermConn.getCallControlState())).append("\n");
                }
                
                Call call = termConn.getConnection().getCall();
                debug.append("Call對象: ").append(call.getClass().getSimpleName()).append("\n");
                debug.append("Call狀態: ").append(call.getState()).append("\n");
                
                Connection[] connections = call.getConnections();
                debug.append("連線數量: ").append(connections.length).append("\n");
                
                for (int j = 0; j < connections.length; j++) {
                    Connection connection = connections[j];
                    debug.append("  連線 ").append(j + 1).append(": ")
                          .append(connection.getAddress().getName())
                          .append(" (").append(getConnectionStateName(connection.getState())).append(")\n");
                }
                
                // 判斷通話方向
                boolean isIncoming = determineCallDirection(call, extension);
                String remoteParty = findRemoteParty(call, extension);
                debug.append("判斷結果: ").append(isIncoming ? "來電" : "撥出")
                      .append(" 對方: ").append(remoteParty != null ? remoteParty : "[幽靈通話]").append("\n");
            }
            
        } catch (Exception e) {
            debug.append("調試過程出錯: ").append(e.getMessage()).append("\n");
        }
        
        return debug.toString();
    }
    
    /**
     * 輔助方法：取得連線狀態名稱
     */
    private String getConnectionStateName(int state) {
        switch (state) {
            case Connection.IDLE: return "IDLE";
            case Connection.INPROGRESS: return "INPROGRESS";
            case Connection.ALERTING: return "ALERTING";
            case Connection.CONNECTED: return "CONNECTED";
            case Connection.DISCONNECTED: return "DISCONNECTED";
            case Connection.FAILED: return "FAILED";
            case Connection.UNKNOWN: return "UNKNOWN";
            default: return "UNKNOWN(" + state + ")";
        }
    }
    
    /**
     * 輔助方法：取得終端連線狀態名稱
     */
    private String getTerminalConnectionStateName(int state) {
        switch (state) {
            case TerminalConnection.IDLE: return "IDLE";
            case TerminalConnection.RINGING: return "RINGING";
            case TerminalConnection.ACTIVE: return "ACTIVE";
            case TerminalConnection.PASSIVE: return "PASSIVE";
            case TerminalConnection.DROPPED: return "DROPPED";
            case TerminalConnection.UNKNOWN: return "UNKNOWN";
            default: return "UNKNOWN(" + state + ")";
        }
    }
    
    /**
     * 輔助方法：取得 CallControl 狀態名稱
     */
    private String getCallControlStateName(int state) {
        switch (state) {
            case CallControlTerminalConnection.IDLE: return "IDLE";
            case CallControlTerminalConnection.RINGING: return "RINGING";
            case CallControlTerminalConnection.TALKING: return "TALKING";
            case CallControlTerminalConnection.HELD: return "HELD";
            case CallControlTerminalConnection.BRIDGED: return "BRIDGED";
            case CallControlTerminalConnection.DROPPED: return "DROPPED";
            case CallControlTerminalConnection.UNKNOWN: return "UNKNOWN";
            case CallControlTerminalConnection.INUSE: return "INUSE";
            default: return "UNKNOWN(" + state + ")";
        }
    }
    
    private String getStateDisplay(LineState state) {
        switch (state) {
            case RINGING: return "響鈴";
            case TALKING: return "通話";
            case HELD: return "保持";
            case CONFERENCING: return "會議";
            case TRANSFERRING: return "轉接";
            case DISCONNECTED: return "已斷線";
            default: return "空閒";
        }
    }
    
    /**
     * 檢查 Agent 是否處於 Manual-in 模式，提供 ACW 狀態資訊
     */
    private String checkAndSwitchToAuxIfManualIn(String extension) {
        try {
            // 獲取 AgentService
            AgentService agentService = applicationContext.getBean(AgentService.class);
            
            // 檢查 Agent 狀態
            String agentStatus = agentService.getAgentStatus(extension);
            
            // 如果Agent處於Manual-in模式，提醒ACW自動轉換
            if (agentStatus.contains("手動接聽")) {
                return "🔄 Manual-in 模式：通話結束後系統將自動切換到 ACW (話後工作) 狀態\n" +
                       "💡 完成話後工作後，請手動點擊 Manual-in 按鈕重新就緒";
            }
            
            return null; // 不是 Manual-in 模式，不需要特殊處理
            
        } catch (Exception e) {
            return "⚠️ 檢查 Agent 模式時發生錯誤: " + e.getMessage();
        }
    }
    
    // ========================================
    // 輔助方法
    // ========================================
    
    private PhoneState getOrCreatePhone(String extension) {
        return phoneStates.computeIfAbsent(extension, PhoneState::new);
    }
    
    private PhoneLine detectIncomingCall(String extension, PhoneState phone) {
        try {
            var conn = phoneCallService.getExtensionConnection(extension);
            if (conn == null) return null;
            
            var extensionConn = (PhoneCallService.ExtensionConnection) conn;
            if (extensionConn.terminal != null) {
                TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
                if (termConnections != null) {
                    for (TerminalConnection termConn : termConnections) {
                        if (termConn.getState() == TerminalConnection.RINGING) {
                            Call incomingCall = termConn.getConnection().getCall();
                            String remoteParty = findRemoteParty(incomingCall, extension);
                            
                            // *** 檢查是否為幽靈通話 ***
                            if (remoteParty == null) {
                                System.out.println("[UNIFIED_PHONE V12] 跳過幽靈來電");
                                continue; // 跳過幽靈通話
                            }
                            
                            String lineId = phone.generateLineId();
                            PhoneLine newLine = new PhoneLine(lineId, incomingCall, remoteParty, true);
                            phone.lines.add(newLine);
                            return newLine;
                        }
                    }
                }
            }
        } catch (Exception e) {
            // 忽略錯誤
        }
        return null;
    }
    
    /**
     * 檢測並導入現有的通話（重要！）- 增強版，支援即時同步
     */
    /**
     * 檢測並導入現有的通話（重要！）
     * *** 最終修正版 V12 - 修正了多線狀態同步的核心邏輯 ***
     */
    private void detectAndImportExistingCalls(String extension, PhoneState phone) {
        try {
            // *** 修改：只處理直接登入的分機 ***
            var directConn = phoneCallService.getDirectExtensionConnection(extension);
            if (directConn == null) {
                System.out.println("[GHOST_CALL] 分機 " + extension + " 未直接登入，跳過幽靈通話清理");
                return;
            }
            
            // 為了向後相容，仍然嘗試取得一般連線作為備援
            var conn = phoneCallService.getExtensionConnection(extension);
            if (conn == null) return;
            var extensionConn = (PhoneCallService.ExtensionConnection) conn;
            if (extensionConn.terminal == null) return;
            TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
            if (termConnections == null) return;
            
            // --- 核心修正邏輯 V3 ---
            java.util.Set<Call> activeAndValidCalls = new java.util.HashSet<>();
            
            // 步驟 1: 遍歷所有 Server 上的連線，找出所有有效的 Call
            for (TerminalConnection termConn : termConnections) {
                if (termConn == null || termConn.getState() == TerminalConnection.DROPPED) {
                    continue;
                }
                Call currentCall = termConn.getConnection().getCall();
                if (currentCall == null) continue;
                
                try {
                    // *** 步驟1：先檢查是否為幽靈通話 ***
                    String remoteParty = findRemoteParty(currentCall, extension);
                    if (remoteParty == null) {
                        // 這是幽靈通話，主動掛斷
                        System.out.println("[GHOST_CALL_AUTO_HANGUP] 檢測到幽靈通話，自動掛斷: " + extension);
                        try {
                            // 創建臨時 PhoneLine 物件用於掛斷
                            PhoneLine tempLine = new PhoneLine("ghost_temp", currentCall, null, false);
                            disconnectLine(extension, tempLine);
                            System.out.println("[GHOST_CALL_AUTO_HANGUP] ✅ 幽靈通話已成功掛斷");
                        } catch (Exception hangupEx) {
                            System.err.println("[GHOST_CALL_AUTO_HANGUP] ❌ 掛斷失敗: " + hangupEx.getMessage());
                        }
                        continue; // 跳過這個幽靈通話，不加入有效通話列表
                    }
                    
                    // *** 步驟2：檢查連線數 ***
                    Connection[] connections = currentCall.getConnections();
                    if (connections == null) continue;
                    
                    int activeConnectionCount = 0;
                    for (Connection c : connections) {
                        if (c.getState() == Connection.CONNECTED || 
                            c.getState() == Connection.INPROGRESS || 
                            c.getState() == Connection.ALERTING) {
                            activeConnectionCount++;
                        }
                    }
                    
                    // 只有活躍連線數大於等於 2 的才是有效通話
                    if (activeConnectionCount >= 2) {
                        activeAndValidCalls.add(currentCall);
                        System.out.println("[GHOST_CALL_FILTER V3] 保留有效 Call (活躍連線: " + activeConnectionCount + ", 對方: " + remoteParty + ")");
                    } else {
                        System.out.println("[GHOST_CALL_FILTER V3] 過濾掉無效 Call (活躍連線: " + activeConnectionCount + ")");
                    }
                } catch (Exception e) {
                    System.err.println("[GHOST_CALL_FILTER V3] 檢查 Call 時出錯: " + e.getMessage());
                }
            }
            
            // 步驟 2: 根據有效的 Call 列表，清理本地 phone.lines 中所有無效或已結束的線路
            phone.lines.removeIf(line -> !activeAndValidCalls.contains(line.call));
            
            // 步驟 3: 遍歷所有有效的 Call，更新現有線路狀態或導入新線路
            for (Call validCall : activeAndValidCalls) {
                PhoneLine existingLine = phone.lines.stream()
                    .filter(line -> validCall.equals(line.call))
                    .findFirst()
                    .orElse(null);
                
                // 找到這個 Call 對應的 TerminalConnection 來確定狀態
                TerminalConnection relevantTermConn = findTerminalConnectionForCall(termConnections, validCall);
                if (relevantTermConn == null) continue;
                
                LineState actualState = mapTerminalConnectionToLineState(relevantTermConn);
                
                if (existingLine == null) {
                    // 這是全新的有效通話，導入它
                    String remoteParty = findRemoteParty(validCall, extension);
                    boolean isIncoming = determineCallDirection(validCall, extension);
                    String lineId = phone.generateLineId();
                    PhoneLine importedLine = new PhoneLine(lineId, validCall, remoteParty, isIncoming);
                    importedLine.state = actualState;
                    phone.lines.add(importedLine);
                    System.out.println("[UNIFIED_PHONE V3] 導入新線路: " + lineId + " 對方: " + remoteParty + " 狀態: " + actualState);
                } else {
                    // 這是已存在的有效通話，更新其狀態
                    if (existingLine.state != actualState) {
                        System.out.println("[UNIFIED_PHONE V3] 狀態更新: 線路 " + existingLine.lineId + " 從 " + existingLine.state + " -> " + actualState);
                        existingLine.state = actualState;
                    }
                }
            }
            
            recalculateActiveLine(phone);
            
            // *** V3 改進：狀態同步後觸發 SSE 事件，通知監聽面板更新 ***
            try {
                Map<String, Object> eventData = new HashMap<>();
                eventData.put("extension", extension);
                eventData.put("eventType", "STATUS_SYNC");
                eventData.put("message", "分機狀態已同步 (V3 幽靈通話過濾)");
                eventData.put("lineCount", phone.lines.size());
                eventData.put("timestamp", System.currentTimeMillis());
                
                // 發送給該分機本身
                sseService.sendEvent(extension, "phone_event", eventData);
                
                // *** 關鍵：同時通知所有監聽者 ***
                notifyMonitoringExtensions(extension, "target_status_change", "分機狀態已同步 (V3 幽靈通話過濾)");
                
                System.out.println("[UNIFIED_PHONE V3] 已觸發 SSE 事件通知監聽面板");
            } catch (Exception sseError) {
                System.err.println("[UNIFIED_PHONE V3] SSE 事件發送失敗: " + sseError.getMessage());
            }

        } catch (Exception e) {
            System.err.println("[UNIFIED_PHONE V12] 檢測現有通話失敗: " + e.getMessage());
        }
    }
    
    /**
     * *** 修正：檢查通話是否有足夠的活躍連線 ***
     * 判斷條件：計算 CONNECTED 或 ACTIVE 狀態的連線數量
     * 如果活躍連線數量小於 2，視為無效的殘留通話或幽靈通話
     */
    private boolean hasInsufficientActiveConnections(Call call) {
        try {
            if (call == null) {
                return true; // null call 視為無效
            }
            
            Connection[] connections = call.getConnections();
            if (connections == null) {
                return true; // 無連線的 call 視為無效
            }
            
            int activeConnectionCount = 0;
            
            for (Connection connection : connections) {
                if (connection == null) {
                    continue;
                }
                
                try {
                    int state = connection.getState();
                    // 計算活躍連線：CONNECTED 或 INPROGRESS (通話進行中)
                    if (state == Connection.CONNECTED || state == Connection.INPROGRESS) {
                        activeConnectionCount++;
                        System.out.println("[UNIFIED_PHONE V12] 活躍連線: " + 
                                         connection.getAddress().getName() + 
                                         " 狀態: " + getConnectionStateName(state));
                    }
                } catch (Exception e) {
                    System.err.println("[UNIFIED_PHONE V12] 檢查連線狀態失敗: " + e.getMessage());
                }
            }
            
            boolean isInsufficient = activeConnectionCount < 2;
            
            if (isInsufficient) {
                System.out.println("[UNIFIED_PHONE V12] 活躍連線不足: " + activeConnectionCount + 
                                 "/2，視為無效通話，Call=" + call);
            } else {
                System.out.println("[UNIFIED_PHONE V12] 活躍連線充足: " + activeConnectionCount + 
                                 "，視為有效通話");
            }
            
            return isInsufficient;
            
        } catch (Exception e) {
            System.err.println("[UNIFIED_PHONE V12] 檢查活躍連線時發生錯誤: " + e.getMessage());
            return false; // 發生錯誤時保守處理，不過濾
        }
    }
    
    /**
     * *** 新增：判斷是否應該通知狀態變化 ***
     */
    private boolean shouldNotifyStateChange(LineState oldState, LineState newState) {
        // 只在重要狀態變化時通知
        if (oldState == LineState.RINGING && newState == LineState.TALKING) return true;  // 接聽
        if (oldState == LineState.TALKING && newState == LineState.HELD) return true;     // Hold
        if (oldState == LineState.HELD && newState == LineState.TALKING) return true;    // Unhold
        if (newState == LineState.DISCONNECTED) return true;                             // 掛斷
        if (oldState == LineState.IDLE && newState == LineState.RINGING) return true;    // 來電
        
        // 其他狀態變化不通知
        return false;
    }
    
    /**
     * *** 新增：根據狀態變化取得動作類型 ***
     */
    private String getActionTypeFromStateChange(LineState oldState, LineState newState) {
        if (oldState == LineState.RINGING && newState == LineState.TALKING) {
            return "answer";
        } else if (oldState == LineState.TALKING && newState == LineState.HELD) {
            return "hold";
        } else if (oldState == LineState.HELD && newState == LineState.TALKING) {
            return "unhold";
        } else if (newState == LineState.DISCONNECTED) {
            return "hangup";
        } else {
            return "state_change";
        }
    }
    
    /**
     * *** 新增：根據線路狀態取得動作類型 ***
     */
    private String getActionTypeFromLineState(LineState state) {
        switch (state) {
            case RINGING: return "incoming_call";
            case TALKING: return "call_active";
            case HELD: return "call_held";
            case CONFERENCING: return "conference";
            case TRANSFERRING: return "transfer";
            default: return "new_line";
        }
    }
    
    /**
     * 生成穩定的線路ID（基於對方號碼）
     */
    private String generateStableLineId(String extension, String remoteParty, PhoneState phone) {
        // 嘗試根據對方號碼生成一致的線路ID
        String baseId = extension + "_" + remoteParty;
        
        // 檢查是否已存在
        boolean exists = phone.lines.stream().anyMatch(line -> line.lineId.equals(baseId));
        if (!exists) {
            return baseId;
        }
        
        // 如果基礎ID已存在，使用標準的L1/L2/L3格式
        return phone.generateLineId();
    }
    
    /**
     * 清理已斷開的線路（增強版）- 支援SSE事件推送
     */
    private void cleanupDisconnectedLines(PhoneState phone) {
        java.util.List<PhoneLine> linesToRemove = new java.util.ArrayList<>();
        
        for (PhoneLine line : phone.lines) {
            try {
                if (line.call != null) {
                    // 檢查通話是否還有效
                    int callState = line.call.getState();
                    if (callState == Call.INVALID) {
                        System.out.println("[UNIFIED_PHONE] 清理無效通話線路: " + line.lineId);
                        linesToRemove.add(line);
                        continue;
                    }
                    
                    Connection[] connections = line.call.getConnections();
                    if (connections == null) {
                        System.out.println("[UNIFIED_PHONE] 清理無連線的線路: " + line.lineId);
                        linesToRemove.add(line);
                        continue;
                    }
                    
                    boolean hasActiveConnection = false;
                    int connectedCount = 0;
                    
                    for (Connection conn : connections) {
                        int connState = conn.getState();
                        if (connState == Connection.CONNECTED) {
                            connectedCount++;
                            hasActiveConnection = true;
                        } else if (connState != Connection.DISCONNECTED && 
                                  connState != Connection.FAILED) {
                            hasActiveConnection = true;
                        }
                    }
                    
                    // 如果沒有活躍連線，或者連線數少於2（正常通話需要至少2個連線）
                    if (!hasActiveConnection || connectedCount < 2) {
                        System.out.println("[UNIFIED_PHONE] 清理斷開的線路: " + line.lineId + 
                                          " (活躍連線: " + hasActiveConnection + ", 連線數: " + connectedCount + ")");
                        // *** 推送線路清理事件 ***
                        sendPhoneStateChangeEvent(phone.extension, "line_cleanup", "線路 " + line.lineId + " 已清理（連線失效）");
                        linesToRemove.add(line);
                    }
                }
            } catch (Exception e) {
                // 如果檢查過程出錯，也移除此線路
                System.out.println("[UNIFIED_PHONE] 清理異常線路: " + line.lineId + " - " + e.getMessage());
                // *** 推送異常線路清理事件 ***
                sendPhoneStateChangeEvent(phone.extension, "line_error", "線路 " + line.lineId + " 異常清理");
                linesToRemove.add(line);
            }
        }
        
        // 移除標記的線路
        phone.lines.removeAll(linesToRemove);
        
        // 如果活躍線路被移除了，清除活躍線路標記
        if (phone.activeLine != null) {
            boolean activeLineExists = phone.lines.stream()
                .anyMatch(line -> line.lineId.equals(phone.activeLine));
            if (!activeLineExists) {
                String oldActiveLine = phone.activeLine;
                phone.activeLine = null;
                // *** 推送活躍線路清除事件 ***
                sendPhoneStateChangeEvent(phone.extension, "active_line_cleared", "活躍線路 " + oldActiveLine + " 已清除");
            }
        }
    }
    
    /**
     * 將 TerminalConnection 狀態映射到線路狀態
     */
    private LineState mapTerminalConnectionToLineState(TerminalConnection termConn) {
        switch (termConn.getState()) {
            case TerminalConnection.RINGING:
                return LineState.RINGING;
            case TerminalConnection.ACTIVE:
                // 檢查是否為 HELD 狀態（即使 TerminalConnection 是 ACTIVE）
                if (termConn instanceof CallControlTerminalConnection) {
                    CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                    if (ccTermConn.getCallControlState() == CallControlTerminalConnection.HELD) {
                        return LineState.HELD;
                    }
                }
                return LineState.TALKING;
            case TerminalConnection.PASSIVE:
                // 檢查是否為 HELD 狀態
                if (termConn instanceof CallControlTerminalConnection) {
                    CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                    if (ccTermConn.getCallControlState() == CallControlTerminalConnection.HELD) {
                        return LineState.HELD;
                    }
                }
                return LineState.TALKING;
            case TerminalConnection.DROPPED:
                return LineState.DISCONNECTED;
            default:
                return LineState.IDLE;
        }
    }
    
    /**
     * 從線路狀態反推 TerminalConnection 狀態（用於比較）
     */
    private int getTerminalConnectionStateFromLineState(LineState lineState) {
        switch (lineState) {
            case RINGING:
                return TerminalConnection.RINGING;
            case TALKING:
            case CONFERENCING:
                return TerminalConnection.ACTIVE;
            case HELD:
                return TerminalConnection.PASSIVE;
            case DISCONNECTED:
                return TerminalConnection.DROPPED;
            default:
                return TerminalConnection.IDLE;
        }
    }
    
    /**
     * 判斷通話方向（修正版）
     */
    private boolean determineCallDirection(Call call, String localExtension) {
        try {
            // 方法1：檢查呼叫發起者
            Connection[] connections = call.getConnections();
            for (Connection connection : connections) {
                String addressName = connection.getAddress().getName();
                
                // 如果連線的發起者是本地分機，通常是撥出
                if (addressName.equals(localExtension)) {
                    // 檢查連線狀態來判斷方向
                    int state = connection.getState();
                    if (state == Connection.INPROGRESS) {
                        return false; // 撥出中
                    }
                }
            }
            
            // 方法2：簡單規則 - 如果對方是4位數分機號，假設為撥出
            String remoteParty = findRemoteParty(call, localExtension);
            if (remoteParty != null && remoteParty.matches("\\d{4}")) {
                // 4位數分機號，假設為撥出
                return false;
            }
            
            // 預設為來電
            return true;
        } catch (Exception e) {
            return true; // 出錯時預設為來電
        }
    }
    
    private void holdOtherLines(PhoneState phone, String exceptLineId) {
        for (PhoneLine line : phone.lines) {
            if (!line.lineId.equals(exceptLineId) && line.state == LineState.TALKING) {
                try {
                    holdLine(phone.extension, line);
                    line.state = LineState.HELD;
                } catch (Exception e) {
                    // 忽略錯誤
                }
            }
        }
    }
    
    /**
     * 只Hold正在通話的線路，不影響已經被Hold的線路
     */
    private void holdActiveTalkingLines(PhoneState phone, String exceptLineId) {
        for (PhoneLine line : phone.lines) {
            if (!line.lineId.equals(exceptLineId) && line.state == LineState.TALKING) {
                try {
                    holdLine(phone.extension, line);
                    line.state = LineState.HELD;
                } catch (Exception e) {
                    // 忽略錯誤，但記錄日誌
                    logger.warn("Hold線路失敗: " + e.getMessage());
                }
            }
        }
    }
    
    private void answerLine(String extension, PhoneLine line) throws Exception {
        // 實現接聽邏輯
        phoneCallService.answerCall(extension);
    }
    
    private Call createCall(String extension, String target) throws Exception {
        // 實現撥打邏輯
        var conn = phoneCallService.getExtensionConnection(extension);
        var extensionConn = (PhoneCallService.ExtensionConnection) conn;
        Call newCall = extensionConn.provider.createCall();
        newCall.connect(extensionConn.terminal, extensionConn.address, target);
        return newCall;
    }
    
    private void holdLine(String extension, PhoneLine line) throws Exception {
        // 實現Hold邏輯
        if (line.call == null) {
            throw new Exception("線路 " + line.lineId + " 沒有關聯的通話對象");
        }
        
        Connection[] connections = line.call.getConnections();
        if (connections == null || connections.length == 0) {
            throw new Exception("通話連線已失效，無法Hold");
        }
        
        boolean foundConnection = false;
        for (Connection connection : connections) {
            if (connection.getAddress().getName().equals(extension)) {
                foundConnection = true;
                TerminalConnection[] termConns = connection.getTerminalConnections();
                if (termConns == null || termConns.length == 0) {
                    throw new Exception("找不到終端連線，無法Hold");
                }
                
                boolean foundTermConn = false;
                for (TerminalConnection termConn : termConns) {
                    if (termConn instanceof CallControlTerminalConnection) {
                        foundTermConn = true;
                        CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                        int currentState = ccTermConn.getCallControlState();
                        
                        // 檢查當前狀態，只有在TALKING狀態才能Hold
                        if (currentState == CallControlTerminalConnection.TALKING) {
                            ccTermConn.hold();
                            System.out.println("Hold成功：線路 " + line.lineId + "，分機 " + extension);
                        } else {
                            System.out.println("警告：線路 " + line.lineId + " 當前狀態不是TALKING (狀態:" + currentState + ")，但仍嘗試Hold");
                            ccTermConn.hold(); // 仍然嘗試hold，有時狀態不準確
                        }
                        break;
                    }
                }
                
                if (!foundTermConn) {
                    throw new Exception("找不到CallControl終端連線，無法Hold");
                }
                break;
            }
        }
        
        if (!foundConnection) {
            throw new Exception("找不到分機 " + extension + " 的連線，無法Hold");
        }
    }
    
    private void unholdLine(String extension, PhoneLine line) throws Exception {
        // 實現Unhold邏輯
        if (line.call == null) {
            throw new Exception("線路 " + line.lineId + " 沒有關聯的通話對象");
        }
        
        Connection[] connections = line.call.getConnections();
        if (connections == null || connections.length == 0) {
            throw new Exception("通話連線已失效，無法Unhold");
        }
        
        boolean foundConnection = false;
        for (Connection connection : connections) {
            if (connection.getAddress().getName().equals(extension)) {
                foundConnection = true;
                TerminalConnection[] termConns = connection.getTerminalConnections();
                if (termConns == null || termConns.length == 0) {
                    throw new Exception("找不到終端連線，無法Unhold");
                }
                
                boolean foundTermConn = false;
                for (TerminalConnection termConn : termConns) {
                    if (termConn instanceof CallControlTerminalConnection) {
                        foundTermConn = true;
                        CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                        int currentState = ccTermConn.getCallControlState();
                        
                        // 檢查當前狀態，只有在HELD狀態才能Unhold
                        if (currentState == CallControlTerminalConnection.HELD) {
                            ccTermConn.unhold();
                            System.out.println("Unhold成功：線路 " + line.lineId + "，分機 " + extension);
                        } else {
                            System.out.println("警告：線路 " + line.lineId + " 當前狀態不是HELD (狀態:" + currentState + ")，但仍嘗試Unhold");
                            ccTermConn.unhold(); // 仍然嘗試unhold，有時狀態不準確
                        }
                        break;
                    }
                }
                
                if (!foundTermConn) {
                    throw new Exception("找不到CallControl終端連線，無法Unhold");
                }
                break;
            }
        }
        
        if (!foundConnection) {
            throw new Exception("找不到分機 " + extension + " 的連線，無法Unhold");
        }
    }
    
   private void disconnectLine(String extension, PhoneLine line) throws Exception {
    // 檢查是否為三方通話
    if (line.isConference || line.state == LineState.CONFERENCING) {
        System.out.println("[UNIFIED_PHONE] 檢測到三方通話，使用會議掛斷方式");
        disconnectConferenceLine(extension, line);
        return;
    }
        
        // 一般通話的掛斷邏輯
        if (line.call != null) {
            Connection[] connections = line.call.getConnections();
            if (connections == null) {
                System.out.println("[UNIFIED_PHONE] 通話連線已失效，跳過掛斷");
                return;
            }
            
            // 尋找並斷開該分機的連線
            boolean foundConnection = false;
            for (Connection connection : connections) {
                if (connection.getAddress().getName().equals(extension)) {
                    try {
                        // 檢查連線狀態
                        if (connection.getState() == Connection.DISCONNECTED) {
                            System.out.println("[UNIFIED_PHONE] 連線已斷開，跳過");
                            foundConnection = true;
                            break;
                        }
                        
                        System.out.println("[UNIFIED_PHONE] 嘗試斷開一般通話連線: " + extension + " 狀態: " + connection.getState());
                        connection.disconnect();
                        foundConnection = true;
                        break;
                    } catch (Exception e) {
                        System.err.println("[UNIFIED_PHONE] 斷開連線失敗: " + e.getMessage());
                        // 拋出簡化的錯誤信息
                        throw new Exception("線路處於保持狀態，無法直接掛斷");
                    }
                }
            }
            
            if (!foundConnection) {
                System.err.println("[UNIFIED_PHONE] 未找到分機 " + extension + " 的連線");
                throw new Exception("未找到分機連線");
            }
        }
    }
    
   /**
    * 專用的三方通話掛斷方法
     */
    private void disconnectConferenceLine(String extension, PhoneLine line) throws Exception {
         System.out.println("[UNIFIED_PHONE] 開始處理三方通話掛斷: " + extension);
    
        if (line.call == null) {
        System.out.println("[UNIFIED_PHONE] 會議通話對象為空");
        return;
         }
    
        try {
        // 方法1：嘗試找到該分機在會議中的連線並斷開
        Connection[] connections = line.call.getConnections();
        System.out.println("[UNIFIED_PHONE] 會議通話連線數: " + connections.length);
        
        boolean foundAndDisconnected = false;
        for (Connection connection : connections) {
            String address = connection.getAddress().getName();
            System.out.println("[UNIFIED_PHONE] 檢查會議參與者: " + address + " 狀態: " + connection.getState());
            
            if (address.equals(extension)) {
                if (connection.getState() != Connection.DISCONNECTED) {
                    System.out.println("[UNIFIED_PHONE] 斷開會議參與者: " + extension);
                    connection.disconnect();
                    foundAndDisconnected = true;
                    
                    // 給其他參與者一些時間處理
                    Thread.sleep(500);
                    break;
                } else {
                    System.out.println("[UNIFIED_PHONE] 參與者已斷線: " + extension);
                    foundAndDisconnected = true;
                    break;
                }
            }
        }
        
        if (foundAndDisconnected) {
            System.out.println("[UNIFIED_PHONE] 三方通話掛斷成功");
            return;
        }
        
        // 方法2：如果找不到特定連線，嘗試使用ConferenceService的方法
        System.out.println("[UNIFIED_PHONE] 未找到特定連線，嘗試備選方法");
        
        // 檢查是否有 ConferenceService 會話
        String sessionId = conferenceService.extensionToSessionMap.get(extension);
        if (sessionId != null) {
            System.out.println("[UNIFIED_PHONE] 找到會議會話，使用 ConferenceService 結束會議");
            String result = conferenceService.endConference(extension);
            System.out.println("[UNIFIED_PHONE] ConferenceService 結果: " + result);
            return;
        }
        
        // 方法3：最後的備選方案 - 直接斷開所有連線
        System.out.println("[UNIFIED_PHONE] 使用最後備選方案：斷開所有會議連線");
        for (Connection connection : connections) {
            if (connection.getState() != Connection.DISCONNECTED) {
                try {
                    connection.disconnect();
                    System.out.println("[UNIFIED_PHONE] 斷開連線: " + connection.getAddress().getName());
                } catch (Exception e) {
                    System.err.println("[UNIFIED_PHONE] 斷開連線失敗: " + connection.getAddress().getName() + " - " + e.getMessage());
                }
            }
        }
        
        } catch (Exception e) {
        System.err.println("[UNIFIED_PHONE] 三方通話掛斷失敗: " + e.getMessage());
        throw new Exception("三方通話掛斷失敗: " + e.getMessage());
        }
    }

    /**
     * 根據通話對象和本地分機號，找到遠端分機號
     * *** 最終偵測版 V12 - 使用 Java 反射機制列出 OriginalCallInfo 的所有可用方法 ***
     */
    public String findRemoteParty(Call call, String localExtension) {
        StringBuilder debugInfo = new StringBuilder();
        String fallbackNumber = "未知(分析中)"; // 設定一個備用號碼

        try {
            if (call == null) { 
                return "未知(Call為空)"; 
            }

            // === DEBUG: 收集所有可能的信息 ===
            debugInfo.append("[DEBUG]");
            
            // 1. Call 基本信息
            debugInfo.append("CallType:").append(call.getClass().getSimpleName()).append("|");
            
            // 2. Call 狀態信息
            try {
                int callState = call.getState();
                String stateName = "";
                switch(callState) {
                    case Call.IDLE: stateName = "IDLE"; break;
                    case Call.ACTIVE: stateName = "ACTIVE"; break;
                    case Call.INVALID: stateName = "INVALID"; break;
                    default: stateName = "UNKNOWN(" + callState + ")"; break;
                }
                debugInfo.append("CallState:").append(stateName).append("|");
            } catch (Exception e) {
                debugInfo.append("CallState:ERROR|");
            }
            
            // 3. Call 的 toString 信息
            try {
                String callStr = call.toString();
                if (callStr != null && !callStr.isEmpty()) {
                    debugInfo.append("CallStr:").append(callStr).append("|");
                }
            } catch (Exception e) {
                debugInfo.append("CallStr:ERROR|");
            }

            // --- 優先邏輯：使用反射來探索 OriginalCallInfo ---
            if (call instanceof com.avaya.jtapi.tsapi.LucentCall) {
                com.avaya.jtapi.tsapi.LucentCall lucentCall = (com.avaya.jtapi.tsapi.LucentCall) call;
                try {
                    com.avaya.jtapi.tsapi.OriginalCallInfo originalCallInfo = lucentCall.getOriginalCallInfo();
                    
                    if (originalCallInfo != null) {
                        debugInfo.append("OrigInfo:").append(originalCallInfo.toString()).append("|");
                        System.out.println("========== [findRemoteParty V12 - REFLECTION START] ==========");
                        System.out.println("成功獲取 OriginalCallInfo 物件，開始分析其可用方法...");
                        
                        // *** 關鍵：使用 Java 反射來獲取所有公開方法 ***
                        Class<?> originalCallInfoClass = originalCallInfo.getClass();
                        java.lang.reflect.Method[] methods = originalCallInfoClass.getMethods();
                        
                        System.out.println("--- OriginalCallInfo 物件上所有可用的 Public 方法列表 ---");
                        for (java.lang.reflect.Method method : methods) {
                            System.out.println("  -> " + method.getName());
                        }
                        System.out.println("---------------------------------------------------------");
                        System.out.println("請從以上列表中，找出看起來像獲取主叫號碼的方法 (例如 getCallingDevice, getANI, 等)。");
                        System.out.println("========== [findRemoteParty V12 - REFLECTION END] ==========");
                    } else {
                        debugInfo.append("OrigInfo:NULL|");
                    }
                } catch (Exception e) {
                    debugInfo.append("OrigInfo:ERROR(").append(e.getMessage()).append(")|");
                    System.out.println("[findRemoteParty V12] 探索 OriginalCallInfo 失敗: " + e.getMessage());
                }
            }

            // --- 標準備援邏輯：正確判斷撥出/來電並返回對方號碼 ---
            if (call instanceof CallControlCall) {
                CallControlCall controlCall = (CallControlCall) call;
                Address callingAddress = controlCall.getCallingAddress();
                Address calledAddress = controlCall.getCalledAddress();

                // 3. 地址信息和連接狀態
                String callingStr = (callingAddress != null) ? callingAddress.toString() : "NULL";
                String calledStr = (calledAddress != null) ? calledAddress.toString() : "NULL";
                debugInfo.append("CallingAddr:").append(callingStr).append("|");
                debugInfo.append("CalledAddr:").append(calledStr).append("|");
                
                // 4. 獲取所有 Connection 的狀態信息 (即使能解析到號碼也要看狀態)
                try {
                    Connection[] connections = call.getConnections();
                    if (connections != null && connections.length > 0) {
                        debugInfo.append("AllConns:");
                        for (int i = 0; i < connections.length; i++) {
                            Connection conn = connections[i];
                            if (conn != null && conn.getAddress() != null) {
                                String addr = conn.getAddress().getName();
                                String connState = "";
                                try {
                                    int state = conn.getState();
                                    switch(state) {
                                        case Connection.IDLE: connState = "IDLE"; break;
                                        case Connection.INPROGRESS: connState = "INPROGRESS"; break;
                                        case Connection.ALERTING: connState = "ALERTING"; break;
                                        case Connection.CONNECTED: connState = "CONNECTED"; break;
                                        case Connection.DISCONNECTED: connState = "DISCONNECTED"; break;
                                        case Connection.FAILED: connState = "FAILED"; break;
                                        case Connection.UNKNOWN: connState = "UNKNOWN"; break;
                                        default: connState = "STATE(" + state + ")"; break;
                                    }
                                } catch (Exception se) {
                                    connState = "ERROR";
                                }
                                debugInfo.append(addr).append("[").append(connState).append("],");
                            }
                        }
                        debugInfo.append("|");
                    }
                } catch (Exception e) {
                    debugInfo.append("AllConns:ERROR|");
                }

                if (callingAddress != null && calledAddress != null) {
                    String callingNumber = callingAddress.getName();
                    String calledNumber = calledAddress.getName();
                    
                    debugInfo.append("CallingNum:").append(callingNumber).append("|");
                    debugInfo.append("CalledNum:").append(calledNumber).append("|");

                    // 如果主叫號碼是本地分機，說明這是撥出電話，應該顯示被叫號碼
                    if (callingNumber != null && callingNumber.equals(localExtension)) {
                        fallbackNumber = calledNumber != null ? calledNumber : "未知被叫方";
                        debugInfo.append("Direction:OUT|Result:").append(fallbackNumber);
                        System.out.println("[findRemoteParty V12] 撥出電話，對方: " + fallbackNumber);
                    } else {
                        // 否則這是來電，顯示主叫號碼
                        fallbackNumber = callingNumber != null ? callingNumber : "未知主叫方";
                        debugInfo.append("Direction:IN|Result:").append(fallbackNumber);
                        System.out.println("[findRemoteParty V12] 來電，對方: " + fallbackNumber);
                    }
                } else if (callingAddress != null) {
                    // 只有主叫地址可用時，使用它作為備援
                    fallbackNumber = callingAddress.getName();
                    debugInfo.append("OnlyCalling:").append(fallbackNumber);
                    System.out.println("[findRemoteParty V12] 僅主叫地址可用: " + fallbackNumber);
                } else {
                    debugInfo.append("NoValidAddr");
                }
            } else {
                debugInfo.append("NotCallControlCall");
            }
            
            // 5. 如果還是沒找到號碼，嘗試從 Connections 獲取更多信息
            if ("未知(分析中)".equals(fallbackNumber)) {
                try {
                    Connection[] connections = call.getConnections();
                    if (connections != null && connections.length > 0) {
                        debugInfo.append("|Conns:");
                        for (int i = 0; i < connections.length; i++) {
                            Connection conn = connections[i];
                            if (conn != null && conn.getAddress() != null) {
                                String addr = conn.getAddress().getName();
                                String connState = "";
                                try {
                                    int state = conn.getState();
                                    switch(state) {
                                        case Connection.IDLE: connState = "IDLE"; break;
                                        case Connection.INPROGRESS: connState = "INPROGRESS"; break;
                                        case Connection.ALERTING: connState = "ALERTING"; break;
                                        case Connection.CONNECTED: connState = "CONNECTED"; break;
                                        case Connection.DISCONNECTED: connState = "DISCONNECTED"; break;
                                        case Connection.FAILED: connState = "FAILED"; break;
                                        case Connection.UNKNOWN: connState = "UNKNOWN"; break;
                                        default: connState = "STATE(" + state + ")"; break;
                                    }
                                } catch (Exception se) {
                                    connState = "ERROR";
                                }
                                debugInfo.append(addr).append("[").append(connState).append("],");
                                if (!addr.equals(localExtension)) {
                                    fallbackNumber = addr; // 使用第一個非本地的地址
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    debugInfo.append("|Conns:ERROR");
                }
            }
            
            // 檢查是否為幽靈通話 (在 debug 模式也要檢查)
            boolean isGhostCall = false;
            try {
                Connection[] connections = call.getConnections();
                if (connections != null && connections.length == 1) {
                    Connection conn = connections[0];
                    if (conn != null && conn.getAddress() != null) {
                        String addr = conn.getAddress().getName();
                        if (addr.equals(localExtension)) {
                            isGhostCall = true;
                            debugInfo.append("|⚠️GHOST_CALL_DETECTED!");
                        }
                    }
                }
            } catch (Exception e) {
                debugInfo.append("|GhostCheck:ERROR");
            }
            
            // *** 修改：對於幽靈通話直接返回 null ***
            if (isGhostCall) {
                System.out.println("[findRemoteParty V12] 檢測到幽靈通話，返回 null: " + localExtension);
                return null; // 幽靈通話返回 null，讓上層邏輯處理
            }
            
            // 如果還是找不到，就返回 debug 信息
            if ("未知(分析中)".equals(fallbackNumber)) {
                return debugInfo.toString();
            } else {
                // 即使找到號碼，也可以選擇顯示部分狀態信息 (可根據需要調整)
                String callStateStr = "";
                try {
                    int callState = call.getState();
                    switch(callState) {
                        case Call.IDLE: callStateStr = "IDLE"; break;
                        case Call.ACTIVE: callStateStr = "ACTIVE"; break;
                        case Call.INVALID: callStateStr = "INVALID"; break;
                        default: callStateStr = "STATE(" + callState + ")"; break;
                    }
                } catch (Exception e) {
                    callStateStr = "ERROR";
                }
                
                // 選項1: 只返回號碼 (原本行為)
                // return fallbackNumber;
                
                // 選項2: 返回號碼+狀態 (調試用)
                return fallbackNumber + "[CallState:" + callStateStr + "]";
            }

        } catch (Exception e) {
            System.err.println("[findRemoteParty V12] 發生嚴重錯誤: " + e.getMessage());
            return "查詢錯誤:" + e.getMessage();
        }
    }
    
    /**
     * 模糊匹配線路ID（處理auto_1等情況）
     */
    private PhoneLine findLineByFuzzyMatch(PhoneState phone, String targetLineId) {
        // 如果目標是標準格式（如1420_L1），嘗試找到對應的auto線路
        if (targetLineId.matches("\\d+_L\\d+")) {
            String lineNumber = targetLineId.substring(targetLineId.lastIndexOf('L') + 1);
            
            // 嘗試找到auto格式的線路
            for (PhoneLine line : phone.lines) {
                if (line.lineId.contains("auto_" + lineNumber)) {
                    System.out.println("[UNIFIED_PHONE] 模糊匹配成功: " + targetLineId + " -> " + line.lineId);
                    return line;
                }
            }
        }
        
        // 如果目標是auto格式，嘗試找到標準格式
        if (targetLineId.contains("auto_")) {
            String autoNumber = targetLineId.substring(targetLineId.lastIndexOf('_') + 1);
            String standardId = phone.extension + "_L" + autoNumber;
            
            for (PhoneLine line : phone.lines) {
                if (line.lineId.equals(standardId)) {
                    System.out.println("[UNIFIED_PHONE] 模糊匹配成功: " + targetLineId + " -> " + line.lineId);
                    return line;
                }
            }
        }
        
        return null;
    }
    
    // ========================================
    // Agent狀態檢查功能
    // ========================================
    
    /**
     * 檢查Agent是否可接受來電
     */
    private boolean isAgentAvailable(String extension) {
        try {
            // 使用ApplicationContext來避免循環依賴
            AgentService agentService = applicationContext.getBean(AgentService.class);
            
            // 先檢查Agent是否登入
            String agentStatus = agentService.getAgentStatus(extension);
            
            // 如果沒有Agent登入，則允許通話（普通分機模式）
            if (agentStatus.contains("沒有 Agent 登入")) {
                System.out.println("[UNIFIED_AGENT_CHECK] 分機 " + extension + " 沒有Agent登入，允許通話");
                return true;
            }
            
            // 有Agent登入，檢查狀態
            if (agentStatus.contains("待機中")) {
                System.out.println("[UNIFIED_AGENT_CHECK] 分機 " + extension + " Agent處於待機狀態，允許通話");
                return true;
            } else if (agentStatus.contains("忙碌中") || agentStatus.contains("休息中")) {
                System.out.println("[UNIFIED_AGENT_CHECK] 分機 " + extension + " Agent處於" + 
                                 (agentStatus.contains("忙碌中") ? "忙碌" : "休息") + "狀態，拒絕通話");
                return false;
            }
            
            // 其他狀態預設允許
            return true;
            
        } catch (Exception e) {
            System.err.println("[UNIFIED_AGENT_CHECK] 檢查Agent狀態失敗: " + e.getMessage());
            // 發生錯誤時預設允許通話
            return true;
        }
    }
    
    /**
     * 檢查並顯示分機Agent狀態
     */
    public String checkAgentStatus(String extension) {
        try {
            AgentService agentService = applicationContext.getBean(AgentService.class);
            String agentStatus = agentService.getAgentStatus(extension);
            
            if (agentStatus.contains("沒有 Agent 登入")) {
                return "分機 " + extension + " - 普通分機模式（未登入Agent）- 可接受來電";
            } else if (agentStatus.contains("待機中")) {
                return "分機 " + extension + " - Agent待機中 - 可接受來電";
            } else if (agentStatus.contains("忙碌中")) {
                return "分機 " + extension + " - Agent忙碌中 - 拒絕來電";
            } else if (agentStatus.contains("休息中")) {
                return "分機 " + extension + " - Agent休息中 - 拒絕來電";
            } else {
                return "分機 " + extension + " - Agent狀態未知 - " + agentStatus;
            }
        } catch (Exception e) {
            return "檢查Agent狀態失敗: " + e.getMessage();
        }
    }
    
    /**
     * 獲取所有話機的通話狀態總覽
     */
    public String getAllPhoneStatus() {
        StringBuilder status = new StringBuilder();
        status.append("=== 所有話機通話狀態總覽 ===\n");
        status.append("查詢時間: ").append(new java.util.Date()).append("\n\n");
        
        // 定義要檢查的分機列表
        String[] extensions = {"1411", "1420", "1424", "1425", "1001", "1002", "1003"};
        
        for (String ext : extensions) {
            status.append("📞 分機 ").append(ext).append(":\n");
            
            try {
                // 檢查是否有線路狀態
                PhoneState phoneState = phoneStates.get(ext);
                if (phoneState == null || phoneState.lines.isEmpty()) {
                    status.append("   狀態: 空閒 (無活動線路)\n");
                    
                    // 檢查Agent狀態
                    String agentStatus = checkAgentStatus(ext);
                    if (!agentStatus.contains("普通分機模式")) {
                        status.append("   Agent: ").append(agentStatus.substring(agentStatus.indexOf("Agent") + 5)).append("\n");
                    }
                } else {
                    status.append("   線路數: ").append(phoneState.lines.size()).append("\n");
                    
                    for (PhoneLine line : phoneState.lines) {
                        status.append("   └─ 線路 ").append(line.lineId).append(": ");
                        status.append(getLineStateDisplay(line.state)).append(" ");
                        
                        if (line.remoteParty != null && !line.remoteParty.trim().isEmpty()) {
                            status.append("對方: ").append(line.remoteParty).append(" ");
                        }
                        
                        if (line.state == LineState.TALKING || line.state == LineState.CONFERENCING) {
                            long duration = (System.currentTimeMillis() - line.startTime) / 1000;
                            status.append("(通話時長: ").append(duration).append("秒)");
                        }
                        
                        if (line.isConference) {
                            status.append(" [會議]");
                        }
                        
                        if (line.isTransferring) {
                            status.append(" [轉接中]");
                        }
                        
                        status.append("\n");
                    }
                    
                    // 檢查Agent狀態
                    String agentStatus = checkAgentStatus(ext);
                    if (!agentStatus.contains("普通分機模式")) {
                        status.append("   Agent: ").append(agentStatus.substring(agentStatus.indexOf("Agent") + 5)).append("\n");
                    }
                }
            } catch (Exception e) {
                status.append("   錯誤: ").append(e.getMessage()).append("\n");
            }
            
            status.append("\n");
        }
        
        // 統計資訊
        status.append("=== 系統統計 ===\n");
        int totalActiveLines = 0;
        int busyExtensions = 0;
        
        for (String ext : extensions) {
            PhoneState phoneState = phoneStates.get(ext);
            if (phoneState != null && !phoneState.lines.isEmpty()) {
                totalActiveLines += phoneState.lines.size();
                busyExtensions++;
            }
        }
        
        status.append("活躍線路總數: ").append(totalActiveLines).append("\n");
        status.append("忙碌分機數: ").append(busyExtensions).append("/").append(extensions.length).append("\n");
        status.append("空閒分機數: ").append(extensions.length - busyExtensions).append("/").append(extensions.length).append("\n");
        
        return status.toString();
    }
    
    /**
     * 獲取線路狀態的顯示文字
     */
    private String getLineStateDisplay(LineState state) {
        switch (state) {
            case IDLE: return "空閒";
            case RINGING: return "響鈴中";
            case TALKING: return "通話中";
            case HELD: return "保持中";
            case CONFERENCING: return "會議中";
            case TRANSFERRING: return "轉接中";
            case DISCONNECTED: return "已斷線";
            default: return "未知狀態";
        }
    }
    
    // ========================================
    // SSE 事件通知方法
    // ========================================
    
    /**
     * *** 新增：從JTAPI同步話機狀態 ***
     * 當話機直接操作時，立即同步狀態到UnifiedPhoneService
     */
    public void syncPhoneStateFromJTAPI(String extension) {
        try {
            System.out.println("[UNIFIED_PHONE_SYNC] 開始同步分機 " + extension + " 的JTAPI狀態");
            
            PhoneState phone = getOrCreatePhone(extension);
            
            // 強制重新檢測並導入現有通話
            detectAndImportExistingCalls(extension, phone);
            
            // 發送狀態更新事件到前端
            sendPhoneStateChangeEvent(extension, "jtapi_sync", "話機狀態已同步");
            
            System.out.println("[UNIFIED_PHONE_SYNC] 分機 " + extension + " 狀態同步完成，線路數: " + phone.lines.size());
            
        } catch (Exception e) {
            System.err.println("[UNIFIED_PHONE_SYNC] 同步分機 " + extension + " 狀態失敗: " + e.getMessage());
        }
    }
    
    /**
     * 發送話機狀態變化事件到前端 - 優化版本，減少重複推送
     */
    private void sendPhoneStateChangeEvent(String extension, String action, String message) {
        try {
            // 擴展重要狀態變化的SSE事件發送條件
            boolean shouldSendSSE = action.equals("line_cleared") || 
                                  action.equals("active_line_cleared") || 
                                  action.equals("line_status_change") ||
                                  action.equals("call_state_change") ||
                                  action.equals("hold") ||           // 🔇 Hold操作
                                  action.equals("unhold") ||         // 🔊 Unhold操作  
                                  action.equals("answer") ||         // 📞 接聽操作
                                  action.equals("hangup") ||         // 📴 掛斷操作
                                  action.equals("state_change");     // 🔄 一般狀態變化
            
            if (shouldSendSSE) {
                Map<String, String> eventData = new HashMap<>();
                eventData.put("action", action);
                eventData.put("extension", extension);
                eventData.put("message", message);
                eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));
                
                // 發送 phone_event 事件，讓前端刷新線路狀態
                sseService.sendEvent(extension, "phone_event", eventData);
                
                System.out.println("🚀 [UNIFIED_PHONE_SSE] 發送重要事件到分機 " + extension + ": " + action + " - " + message);
            } else {
                System.out.println("⏭️ [UNIFIED_PHONE_SSE] 跳過非重要事件 " + extension + ": " + action + " - " + message);
            }
            
            // *** 監聽列表更新 ***: 如果是監聽目標分機，通知監聽者
            if (isMonitorTarget(extension)) {
                notifyMonitoringExtensions(extension, action, message);
            }
            
        } catch (Exception e) {
            System.err.println("[UNIFIED_PHONE_SSE] 發送SSE事件失敗: " + e.getMessage());
        }
    }
    
    /**
     * 檢查是否為監聽目標分機
     */
    private boolean isMonitorTarget(String extension) {
        String[] monitorTargets = {"1411", "1424", "1422"};
        for (String target : monitorTargets) {
            if (target.equals(extension)) {
                return true;
            }
        }
        return false;
    }
    
    /**
     * 新增的輔助方法：重新計算並設定活躍線路
     */
    private void recalculateActiveLine(PhoneState phone) {
        // 規則：TALKING 狀態的線路優先級最高
        PhoneLine talkingLine = phone.lines.stream()
            .filter(line -> line.state == LineState.TALKING)
            .findFirst()
            .orElse(null);

        if (talkingLine != null) {
            phone.activeLine = talkingLine.lineId;
        } else {
            // 如果沒有通話中的，就沒有活躍線路
            phone.activeLine = null;
        }
    }

    /**
     * 狀態監控備用機制 - 定期檢查所有分機的狀態變化
     */
    private void monitorStateChanges() {
        try {
            for (String extension : phoneStates.keySet()) {
                checkExtensionStateChanges(extension);
            }
        } catch (Exception e) {
            System.err.println("[STATE_MONITOR] 監控狀態變化時發生錯誤: " + e.getMessage());
        }
    }
    
    /**
     * 檢查單一分機的狀態變化
     */
    private void checkExtensionStateChanges(String extension) {
        try {
            PhoneState phone = phoneStates.get(extension);
            if (phone == null || phone.lines.isEmpty()) return;
            
            // 獲取當前的線路狀態快照
            Map<String, LineState> currentStates = new HashMap<>();
            for (PhoneLine line : phone.lines) {
                // 從 JTAPI 獲取真實狀態
                LineState realState = getRealLineStateFromJTAPI(line);
                if (realState != null) {
                    currentStates.put(line.lineId, realState);
                }
            }
            
            // 與上次記錄的狀態比較
            Map<String, LineState> lastStates = lastKnownStates.get(extension);
            if (lastStates == null) {
                lastKnownStates.put(extension, currentStates);
                return;
            }
            
            // 檢查變化
            for (Map.Entry<String, LineState> entry : currentStates.entrySet()) {
                String lineId = entry.getKey();
                LineState currentState = entry.getValue();
                LineState lastState = lastStates.get(lineId);
                
                if (lastState != null && lastState != currentState) {
                    // 狀態有變化，發送 SSE
                    String actionType = getActionTypeFromStateChange(lastState, currentState);
                    String message = "線路 " + lineId + " 狀態: " + getLineStateDisplay(lastState) + " → " + getLineStateDisplay(currentState);
                    sendPhoneStateChangeEvent(extension, actionType, message);
                    System.out.println("[STATE_MONITOR] 偵測到狀態變化: " + extension + " - " + message);
                }
            }
            
            // 更新記錄的狀態
            lastKnownStates.put(extension, currentStates);
            
        } catch (Exception e) {
            System.err.println("[STATE_MONITOR] 檢查分機 " + extension + " 狀態變化失敗: " + e.getMessage());
        }
    }
    
    /**
     * 從 JTAPI 獲取線路的真實狀態
     */
    private LineState getRealLineStateFromJTAPI(PhoneLine line) {
        try {
            if (line.call == null) return null;
            
            Connection[] connections = line.call.getConnections();
            if (connections == null || connections.length == 0) return null;
            
            for (Connection connection : connections) {
                TerminalConnection[] termConns = connection.getTerminalConnections();
                if (termConns != null) {
                    for (TerminalConnection termConn : termConns) {
                        if (termConn instanceof CallControlTerminalConnection) {
                            CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                            return mapTerminalConnectionToLineState(ccTermConn);
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[STATE_MONITOR] 獲取線路 " + line.lineId + " 真實狀態失敗: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * 通知所有監聽者目標分機狀態變化
     */
    private void notifyMonitoringExtensions(String targetExtension, String action, String message) {
        // 通知所有活躍的SSE連接者
        String[] monitoringExtensions = sseService.getActiveExtensions();
        
        Map<String, String> monitorEventData = new HashMap<>();
        monitorEventData.put("action", "target_status_change");
        monitorEventData.put("target", targetExtension);
        monitorEventData.put("target_action", action);
        monitorEventData.put("target_message", message);
        monitorEventData.put("timestamp", String.valueOf(System.currentTimeMillis()));
        
        for (String monitoringExt : monitoringExtensions) {
            try {
                sseService.sendEvent(monitoringExt, "monitor_event", monitorEventData);
                System.out.println("[MONITOR_LIST_UPDATE] 通知監聽者 " + monitoringExt + 
                                 " 目標分機 " + targetExtension + " 狀態變化: " + action);
            } catch (Exception e) {
                System.err.println("[MONITOR_LIST_UPDATE] 通知監聽者失敗: " + e.getMessage());
            }
        }
    }
    
    /**
     * 在 UnifiedPhoneService.java 類別的底部新增此方法
     */
    private TerminalConnection findTerminalConnectionForCall(TerminalConnection[] termConnections, Call call) {
        if (termConnections == null || call == null) {
            return null;
        }
        for (TerminalConnection tc : termConnections) {
            if (tc != null && call.equals(tc.getConnection().getCall())) {
                return tc;
            }
        }
        return null;
    }
}