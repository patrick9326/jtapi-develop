package com.example.jtapi_develop;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import javax.telephony.*;
import javax.telephony.callcontrol.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.HashMap;
import javax.telephony.Address;
import javax.telephony.callcontrol.CallControlCall;
import java.lang.reflect.Method;

@Service
public class MultiLineService {

    @Autowired
    private PhoneCallService phoneCallService;

    @Autowired
    private SseService sseService;

    /**
     * 通話線路狀態枚舉
     */
    public enum LineState {
        IDLE,           // 空閒
        RINGING,        // 響鈴中
        ACTIVE,         // 活躍通話中
        HELD,           // 保持中
        DISCONNECTED,   // 已斷線
        DIALING         // 撥號中
    }

    /**
     * 單條通話線路類
     */
    public static class CallLine {
        public String lineId;                    // 線路ID
        public Call call;                        // 通話對象
        public String remoteParty;              // 對方號碼
        public LineState state;                 // 線路狀態
        public long startTime;                  // 開始時間
        public boolean isIncoming;              // 是否為來電
        public String callDirection;            // 通話方向描述
        public StringBuilder conversationLog;   // 對話紀錄

        public CallLine(String lineId, Call call, String remoteParty, boolean isIncoming) {
            this.lineId = lineId;
            this.call = call;
            this.remoteParty = remoteParty;
            this.isIncoming = isIncoming;
            this.startTime = System.currentTimeMillis();
            this.state = LineState.RINGING;
            this.callDirection = isIncoming ? "來電從 " + remoteParty : "撥出到 " + remoteParty;
            this.conversationLog = new StringBuilder();
        }

        public long getDurationSeconds() {
            return (System.currentTimeMillis() - startTime) / 1000;
        }

        public String getStateDescription() {
            switch (state) {
                case IDLE: return "空閒";
                case RINGING: return isIncoming ? "來電響鈴" : "撥出響鈴";
                case ACTIVE: return "通話中";
                case HELD: return "保持中";
                case DISCONNECTED: return "已斷線";
                case DIALING: return "撥號中";
                default: return "未知狀態";
            }
        }
    }

    /**
     * 多線管理會話類
     */
    public static class MultiLineSession {
        public String extension;                             // 分機號
        public List<CallLine> lines;                        // 線路列表
        public String activeLineId;                         // 當前活躍線路ID
        public boolean autoAnswerEnabled;                   // 自動接聽模式
        public int maxLines;                                // 最大線路數
        private int nextLineNumber = 1;                     // 下一個線路編號

        public MultiLineSession(String extension) {
            this.extension = extension;
            this.lines = new ArrayList<>();
            this.autoAnswerEnabled = false;
            this.maxLines = 3; // 預設最多6線
        }

        public String generateNextLineId() {
            return extension + "_line_" + (nextLineNumber++);
        }

        public CallLine findLineById(String lineId) {
            return lines.stream()
                    .filter(line -> line.lineId.equals(lineId))
                    .findFirst()
                    .orElse(null);
        }

        public CallLine findActiveeLine() {
            return lines.stream()
                    .filter(line -> line.state == LineState.ACTIVE)
                    .findFirst()
                    .orElse(null);
        }

        public List<CallLine> getHeldLines() {
            return lines.stream()
                    .filter(line -> line.state == LineState.HELD)
                    .collect(java.util.stream.Collectors.toList());
        }

        public List<CallLine> getRingingLines() {
            return lines.stream()
                    .filter(line -> line.state == LineState.RINGING)
                    .collect(java.util.stream.Collectors.toList());
        }

        public int getActiveLineCount() {
            return (int) lines.stream()
                    .filter(line -> line.state != LineState.DISCONNECTED)
                    .count();
        }

        public void removeDisconnectedLines() {
            lines.removeIf(line -> {
                if (line.state == LineState.DISCONNECTED) {
                    System.out.println("[MULTILINE] 清理已掛斷的線路 " + line.lineId + " 的對話紀錄。");
                    // 在此可以選擇性地保存對話紀錄到檔案或資料庫
                    return true;
                }
                return false;
            });
        }
    }

    // 存儲每個分機的多線會話
    private final ConcurrentHashMap<String, MultiLineSession> extensionSessions = new ConcurrentHashMap<>();

    /**
     * 接聽來電
     */
    public String answerIncomingCall(String extension) {
        try {
            System.out.println("[MULTILINE] 分機 " + extension + " 嘗試接聽來電");

            MultiLineSession session = getOrCreateSession(extension);

            // 查找響鈴的來電
            List<CallLine> ringingLines = session.getRingingLines();
            if (ringingLines.isEmpty()) {
                // 如果沒有響鈴的線路，檢查是否有新來電
                var conn = phoneCallService.getExtensionConnection(extension);
                if (conn == null) {
                    return "錯誤：分機 " + extension + " 未登入";
                }

                // 檢查終端是否有響鈴的連線
                var extensionConn = (PhoneCallService.ExtensionConnection) conn;
                if (extensionConn.terminal != null) {
                    TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
                    if (termConnections != null) {
                        for (TerminalConnection termConn : termConnections) {
                            if (termConn.getState() == TerminalConnection.RINGING) {
                                // 找到響鈴的通話，創建新線路
                                Call incomingCall = termConn.getConnection().getCall();
                                String remoteParty = findRemoteParty(incomingCall, extension);

                                String lineId = session.generateNextLineId();
                                CallLine newLine = new CallLine(lineId, incomingCall, remoteParty, true);
                                session.lines.add(newLine);

                                // *** 修復：先Hold其他線路，再接聽 ***
                                // 如果有其他活躍線路，先Hold它們
                                try {
                                    holdOtherActiveLines(session, lineId);
                                } catch (Exception holdEx) {
                                    System.err.println("[MULTILINE] 接聽前Hold失敗，繼續接聽: " + holdEx.getMessage());
                                }

                                // 接聽電話
                                if (termConn instanceof CallControlTerminalConnection) {
                                    ((CallControlTerminalConnection) termConn).answer();
                                }

                                newLine.state = LineState.ACTIVE;
                                session.activeLineId = lineId;

                                System.out.println("[MULTILINE] 線路 " + lineId + " 接聽成功");
                                return "線路 " + lineId + " 接聽成功：來電從 " + remoteParty +
                                       "\n當前活躍線路數：" + session.getActiveLineCount();
                            }
                        }
                    }
                }

                return "沒有找到響鈴的來電";
            }

            // 接聽第一個響鈴的來電
            CallLine ringingLine = ringingLines.get(0);

            // 先Hold其他活躍線路
            holdOtherActiveLines(session, ringingLine.lineId);

            // 接聽這條線路
            if (ringingLine.call != null) {
                Connection[] connections = ringingLine.call.getConnections();
                for (Connection connection : connections) {
                    if (connection.getAddress().getName().equals(extension)) {
                        TerminalConnection[] termConns = connection.getTerminalConnections();
                        for (TerminalConnection termConn : termConns) {
                            if (termConn instanceof CallControlTerminalConnection) {
                                ((CallControlTerminalConnection) termConn).answer();
                                break;
                            }
                        }
                        break;
                    }
                }
            }

            ringingLine.state = LineState.ACTIVE;
            session.activeLineId = ringingLine.lineId;

            System.out.println("[MULTILINE] 線路 " + ringingLine.lineId + " 接聽成功");
            return "線路 " + ringingLine.lineId + " 接聽成功：" + ringingLine.callDirection +
                   "\n當前活躍線路數：" + session.getActiveLineCount();

        } catch (Exception e) {
            System.err.println("[MULTILINE] 接聽來電失敗: " + e.getMessage());
            e.printStackTrace();
            return "接聽來電失敗: " + e.getMessage();
        }
    }

    /**
     * 撥打新電話
     */
    public String makeNewCall(String extension, String target) {
        try {
            System.out.println("[MULTILINE] 分機 " + extension + " 撥打新電話給 " + target);

            MultiLineSession session = getOrCreateSession(extension);

            // 檢查線路數量限制
            if (session.getActiveLineCount() >= session.maxLines) {
                return "錯誤：已達到最大線路數限制 (" + session.maxLines + ")";
            }

            var conn = phoneCallService.getExtensionConnection(extension);
            if (conn == null) {
                return "錯誤：分機 " + extension + " 未登入";
            }
            var extensionConn = (PhoneCallService.ExtensionConnection) conn;

            // 先Hold當前活躍的線路
            CallLine activeLine = session.findActiveeLine();
            if (activeLine != null) {
                holdLine(session, activeLine);
            }

            // 創建新通話
            String lineId = session.generateNextLineId();
            Call newCall = extensionConn.provider.createCall();
            newCall.connect(extensionConn.terminal, extensionConn.address, target);

            // 創建新線路
            CallLine newLine = new CallLine(lineId, newCall, target, false);
            newLine.state = LineState.DIALING;
            session.lines.add(newLine);
            session.activeLineId = lineId;

            System.out.println("[MULTILINE] 新線路 " + lineId + " 撥打中");

            // 等待一下確定撥打狀態
            Thread.sleep(1000);

            // 檢查通話狀態
            Connection[] connections = newCall.getConnections();
            boolean isConnected = false;
            for (Connection connection : connections) {
                if (connection.getState() == Connection.CONNECTED) {
                    isConnected = true;
                    break;
                }
            }

            if (isConnected) {
                newLine.state = LineState.ACTIVE;
                return "線路 " + lineId + " 撥打成功：撥出到 " + target +
                       "\n當前活躍線路數：" + session.getActiveLineCount();
            } else {
                newLine.state = LineState.DIALING;
                return "線路 " + lineId + " 撥打中：撥出到 " + target +
                       "\n當前活躍線路數：" + session.getActiveLineCount();
            }

        } catch (Exception e) {
            System.err.println("[MULTILINE] 撥打新電話失敗: " + e.getMessage());
            e.printStackTrace();
            return "撥打新電話失敗: " + e.getMessage();
        }
    }

    /**
     * Hold 指定通話
     */
    public String holdCall(String extension, String lineId) {
        try {
            MultiLineSession session = extensionSessions.get(extension);
            if (session == null) {
                return "錯誤：分機 " + extension + " 沒有活躍的線路";
            }

            CallLine targetLine;
            if (lineId == null || lineId.isEmpty()) {
                // 如果沒有指定線路ID，Hold當前活躍的線路
                targetLine = session.findActiveeLine();
                if (targetLine == null) {
                    return "沒有找到活躍的線路可以Hold";
                }
            } else {
                targetLine = session.findLineById(lineId);
                if (targetLine == null) {
                    return "錯誤：找不到線路 " + lineId;
                }
            }

            if (targetLine.state != LineState.ACTIVE) {
                return "錯誤：線路 " + targetLine.lineId + " 不是活躍狀態，無法Hold";
            }

            // 執行Hold操作
            holdLine(session, targetLine);

            return "線路 " + targetLine.lineId + " 已Hold：" + targetLine.callDirection;

        } catch (Exception e) {
            System.err.println("[MULTILINE] Hold通話失敗: " + e.getMessage());
            e.printStackTrace();
            return "Hold通話失敗: " + e.getMessage();
        }
    }

    /**
     * 恢復被Hold的通話
     */
    public String unholdCall(String extension, String lineId) {
        try {
            MultiLineSession session = extensionSessions.get(extension);
            if (session == null) {
                return "錯誤：分機 " + extension + " 沒有線路會話";
            }

            CallLine targetLine = session.findLineById(lineId);
            if (targetLine == null) {
                return "錯誤：找不到線路 " + lineId;
            }

            if (targetLine.state != LineState.HELD) {
                return "錯誤：線路 " + lineId + " 不是Hold狀態";
            }

            // 先Hold其他活躍線路
            holdOtherActiveLines(session, lineId);

            // 恢復指定線路
            if (targetLine.call != null) {
                Connection[] connections = targetLine.call.getConnections();
                for (Connection connection : connections) {
                    if (connection.getAddress().getName().equals(extension)) {
                        TerminalConnection[] termConns = connection.getTerminalConnections();
                        for (TerminalConnection termConn : termConns) {
                            if (termConn instanceof CallControlTerminalConnection) {
                                CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                                if (ccTermConn.getCallControlState() == CallControlTerminalConnection.HELD) {
                                    ccTermConn.unhold();
                                    System.out.println("[MULTILINE] 線路 " + targetLine.lineId + " 已Unhold");

                                    // *** 重要修復 ***: 發送 SSE 事件
                                    sendHoldUnholdEvent(extension, "unhold", "線路 " + targetLine.lineId + " 已恢復");
                                    System.out.println("[MULTILINE_SSE] 已發送 Unhold SSE 事件到分機 " + extension);
                                    break;
                                }
                            }
                        }
                        break;
                    }
                }
            }

            targetLine.state = LineState.ACTIVE;
            session.activeLineId = lineId;

            System.out.println("[MULTILINE] 線路 " + lineId + " 已恢復");
            return "線路 " + lineId + " 已恢復：" + targetLine.callDirection;

        } catch (Exception e) {
            System.err.println("[MULTILINE] 恢復通話失敗: " + e.getMessage());
            e.printStackTrace();
            return "恢復通話失敗: " + e.getMessage();
        }
    }

    /**
     * 切換到指定線路
     */
    public String switchToLine(String extension, String lineId) {
        try {
            MultiLineSession session = extensionSessions.get(extension);
            if (session == null) {
                return "錯誤：分機 " + extension + " 沒有線路會話";
            }

            CallLine targetLine = session.findLineById(lineId);
            if (targetLine == null) {
                return "錯誤：找不到線路 " + lineId;
            }

            if (targetLine.state == LineState.ACTIVE) {
                return "線路 " + lineId + " 已經是活躍狀態";
            }

            if (targetLine.state == LineState.DISCONNECTED) {
                return "錯誤：線路 " + lineId + " 已斷線";
            }

            // 先Hold當前活躍線路
            CallLine currentActive = session.findActiveeLine();
            if (currentActive != null && !currentActive.lineId.equals(lineId)) {
                holdLine(session, currentActive);
            }

            // 如果目標線路是HELD狀態，恢復它
            if (targetLine.state == LineState.HELD) {
                return unholdCall(extension, lineId);
            }

            // 如果是響鈴狀態，接聽它
            if (targetLine.state == LineState.RINGING) {
                return answerIncomingCall(extension);
            }

            return "無法切換到線路 " + lineId + "，狀態：" + targetLine.getStateDescription();

        } catch (Exception e) {
            System.err.println("[MULTILINE] 切換線路失敗: " + e.getMessage());
            e.printStackTrace();
            return "切換線路失敗: " + e.getMessage();
        }
    }

    /**
     * 掛斷指定通話
     */
    public String hangupCall(String extension, String lineId) {
        try {
            MultiLineSession session = extensionSessions.get(extension);
            if (session == null) {
                return "錯誤：分機 " + extension + " 沒有線路會話";
            }

            CallLine targetLine;
            if (lineId == null || lineId.isEmpty()) {
                // 如果沒有指定線路，掛斷當前活躍的線路
                targetLine = session.findActiveeLine();
                if (targetLine == null) {
                    return "沒有找到活躍的線路可以掛斷";
                }
            } else {
                targetLine = session.findLineById(lineId);
                if (targetLine == null) {
                    return "錯誤：找不到線路 " + lineId;
                }
            }

            if (targetLine.state == LineState.DISCONNECTED) {
                return "線路 " + targetLine.lineId + " 已經斷線";
            }

            // 掛斷通話
            if (targetLine.call != null) {
                Connection[] connections = targetLine.call.getConnections();
                for (Connection connection : connections) {
                    if (connection.getAddress().getName().equals(extension)) {
                        connection.disconnect();
                        break;
                    }
                }
            }

            targetLine.state = LineState.DISCONNECTED;

            // 如果掛斷的是活躍線路，清除活躍線路ID
            if (targetLine.lineId.equals(session.activeLineId)) {
                session.activeLineId = null;
            }

            String result = "線路 " + targetLine.lineId + " 已掛斷：" + targetLine.callDirection;

            // 清理斷線的線路
            session.removeDisconnectedLines();

            System.out.println("[MULTILINE] " + result);
            return result + "\n剩餘活躍線路數：" + session.getActiveLineCount();

        } catch (Exception e) {
            System.err.println("[MULTILINE] 掛斷通話失敗: " + e.getMessage());
            e.printStackTrace();
            return "掛斷通話失敗: " + e.getMessage();
        }
    }

    /**
     * 掛斷所有通話
     */
    public String hangupAllCalls(String extension) {
        try {
            MultiLineSession session = extensionSessions.get(extension);
            if (session == null) {
                return "分機 " + extension + " 沒有活躍的線路";
            }

            int hangupCount = 0;
            List<CallLine> linesToHangup = new ArrayList<>(session.lines);

            for (CallLine line : linesToHangup) {
                if (line.state != LineState.DISCONNECTED) {
                    try {
                        if (line.call != null) {
                            Connection[] connections = line.call.getConnections();
                            for (Connection connection : connections) {
                                if (connection.getAddress().getName().equals(extension)) {
                                    connection.disconnect();
                                    break;
                                }
                            }
                        }
                        line.state = LineState.DISCONNECTED;
                        hangupCount++;
                    } catch (Exception e) {
                        System.err.println("[MULTILINE] 掛斷線路 " + line.lineId + " 失敗: " + e.getMessage());
                    }
                }
            }

            // 清理所有線路
            session.lines.clear();
            session.activeLineId = null;

            System.out.println("[MULTILINE] 分機 " + extension + " 所有線路已清理");
            return "已掛斷 " + hangupCount + " 條線路，所有通話已結束";

        } catch (Exception e) {
            System.err.println("[MULTILINE] 掛斷所有通話失敗: " + e.getMessage());
            e.printStackTrace();
            return "掛斷所有通話失敗: " + e.getMessage();
        }
    }

    /**
     * 查看分機的線路狀態
     */
    public String getExtensionLineStatus(String extension) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null) {
            return "分機 " + extension + " 沒有線路會話";
        }

        if (session.lines.isEmpty()) {
            return "分機 " + extension + " 沒有活躍的線路";
        }

        StringBuilder status = new StringBuilder();
        status.append("=== 分機 ").append(extension).append(" 多線狀態 ===\n");
        status.append("活躍線路數：").append(session.getActiveLineCount()).append("/").append(session.maxLines).append("\n");
        status.append("當前活躍線路：").append(session.activeLineId != null ? session.activeLineId : "無").append("\n");
        status.append("自動接聽：").append(session.autoAnswerEnabled ? "開啟" : "關閉").append("\n\n");

        status.append("線路詳情：\n");
        for (int i = 0; i < session.lines.size(); i++) {
            CallLine line = session.lines.get(i);
            status.append(i + 1).append(". 線路 ").append(line.lineId).append("\n");
            status.append("   對方：").append(line.remoteParty).append("\n");
            status.append("   狀態：").append(line.getStateDescription()).append("\n");
            status.append("   方向：").append(line.callDirection).append("\n");
            status.append("   時長：").append(line.getDurationSeconds()).append("秒\n");
            if (line.lineId.equals(session.activeLineId)) {
                status.append("   >>> 當前活躍線路 <<<\n");
            }
            status.append("\n");
        }

        return status.toString();
    }

    /**
     * 查看所有分機的多線狀態
     */
    public String getAllMultiLineStatus() {
        if (extensionSessions.isEmpty()) {
            return "目前沒有分機使用多線功能";
        }

        StringBuilder status = new StringBuilder("=== 所有分機多線狀態 ===\n");
        for (Map.Entry<String, MultiLineSession> entry : extensionSessions.entrySet()) {
            MultiLineSession session = entry.getValue();
            status.append("分機 ").append(session.extension)
                  .append("：").append(session.getActiveLineCount()).append(" 條線路")
                  .append("（活躍：").append(session.activeLineId != null ? session.activeLineId : "無").append("）\n");
        }
        return status.toString();
    }

    /**
     * 設置自動接聽模式
     */
    public String setAutoAnswerMode(String extension, boolean enabled) {
        MultiLineSession session = getOrCreateSession(extension);
        session.autoAnswerEnabled = enabled;

        return "分機 " + extension + " 自動接聽模式：" + (enabled ? "已開啟" : "已關閉");
    }

    /**
     * 快速操作：Hold當前通話並撥打新電話
     */
    public String holdCurrentAndMakeNewCall(String extension, String target) {
        try {
            MultiLineSession session = getOrCreateSession(extension);

            // 先Hold當前通話
            CallLine activeLine = session.findActiveeLine();
            if (activeLine != null) {
                holdLine(session, activeLine);
            }

            // 然後撥打新電話
            return makeNewCall(extension, target);

        } catch (Exception e) {
            return "Hold並撥打新電話失敗: " + e.getMessage();
        }
    }

    /**
     * 在兩條線路間快速切換
     */
    public String toggleBetweenTwoLines(String extension) {
        try {
            MultiLineSession session = extensionSessions.get(extension);
            if (session == null || session.lines.size() < 2) {
                return "需要至少兩條線路才能切換";
            }

            CallLine activeLine = session.findActiveeLine();
            List<CallLine> heldLines = session.getHeldLines();

            if (heldLines.isEmpty()) {
                return "沒有保持中的線路可以切換";
            }

            // 切換到第一條保持中的線路
            return switchToLine(extension, heldLines.get(0).lineId);

        } catch (Exception e) {
            return "線路切換失敗: " + e.getMessage();
        }
    }

    /**
     * 獲取線路詳細信息
     */
    public String getLineDetails(String extension, String lineId) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null) {
            return "分機 " + extension + " 沒有線路會話";
        }

        CallLine line = session.findLineById(lineId);
        if (line == null) {
            return "找不到線路 " + lineId;
        }

        StringBuilder details = new StringBuilder();
        details.append("=== 線路 ").append(lineId).append(" 詳細信息 ===\n");
        details.append("對方號碼：").append(line.remoteParty).append("\n");
        details.append("通話方向：").append(line.callDirection).append("\n");
        details.append("當前狀態：").append(line.getStateDescription()).append("\n");
        details.append("通話時長：").append(line.getDurationSeconds()).append("秒\n");
        details.append("是否來電：").append(line.isIncoming ? "是" : "否").append("\n");
        details.append("是否活躍：").append(line.lineId.equals(session.activeLineId) ? "是" : "否").append("\n");

        // 檢查實際通話狀態
        try {
            if (line.call != null) {
                details.append("\n通話對象狀態：\n");
                details.append("Call狀態：").append(line.call.getState()).append("\n");

                Connection[] connections = line.call.getConnections();
                details.append("連線數量：").append(connections.length).append("\n");

                for (int i = 0; i < connections.length; i++) {
                    Connection conn = connections[i];
                    details.append("連線").append(i).append("：").append(conn.getAddress().getName())
                           .append(" (").append(getConnectionStateName(conn.getState())).append(")\n");
                }
            }
        } catch (Exception e) {
            details.append("無法獲取詳細通話狀態：").append(e.getMessage()).append("\n");
        }

        return details.toString();
    }

    /**
     * 清理斷開的線路
     */
    public String cleanupDisconnectedLines(String extension) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null) {
            return "分機 " + extension + " 沒有線路會話";
        }

        int beforeCount = session.lines.size();
        session.removeDisconnectedLines();
        int afterCount = session.lines.size();
        int removedCount = beforeCount - afterCount;

        return "已清理 " + removedCount + " 條斷開的線路，剩餘 " + afterCount + " 條線路";
    }

    /**
     * 測試多線能力
     */
    public String testMultiLineCapability(String extension) {
        try {
            var conn = phoneCallService.getExtensionConnection(extension);
            if (conn == null) {
                return "錯誤：分機 " + extension + " 未登入";
            }

            StringBuilder result = new StringBuilder();
            result.append("=== 分機 ").append(extension).append(" 多線能力測試 ===\n");

            var extensionConn = (PhoneCallService.ExtensionConnection) conn;

            // 檢查終端能力
            if (extensionConn.terminal != null) {
                try {
                    TerminalConnection[] termConnections = extensionConn.terminal.getTerminalConnections();
                    result.append("當前終端連線數：").append(termConnections != null ? termConnections.length : 0).append("\n");

                    if (termConnections != null) {
                        for (int i = 0; i < termConnections.length; i++) {
                            TerminalConnection tc = termConnections[i];
                            result.append("連線").append(i).append("：狀態 ")
                                  .append(getTerminalConnectionStateName(tc.getState())).append("\n");
                        }
                    }
                } catch (Exception e) {
                    result.append("檢查終端連線時發生錯誤：").append(e.getMessage()).append("\n");
                }
            }

            // 檢查當前會話狀態
            MultiLineSession session = extensionSessions.get(extension);
            if (session != null) {
                result.append("\n當前會話狀態：\n");
                result.append("線路數：").append(session.lines.size()).append("/").append(session.maxLines).append("\n");
                result.append("活躍線路：").append(session.activeLineId).append("\n");
            } else {
                result.append("\n尚未建立多線會話\n");
            }

            result.append("\n多線功能支援：✓\n");
            result.append("建議最大線路數：").append(6).append("\n");
            result.append("支援功能：Hold/Unhold、線路切換、同時撥打/接聽\n");

            return result.toString();

        } catch (Exception e) {
            return "多線能力測試失敗: " + e.getMessage();
        }
    }

    // ========================================
    // 輔助方法
    // ========================================

    /**
     * 獲取或創建分機的多線會話
     */
    private MultiLineSession getOrCreateSession(String extension) {
        return extensionSessions.computeIfAbsent(extension, MultiLineSession::new);
    }

    /**
     * Hold指定線路
     */
    private void holdLine(MultiLineSession session, CallLine line) throws Exception {
        System.out.println("[MULTILINE] holdLine 開始檢查線路 " + line.lineId + " (業務狀態: " + line.state + ")");

        // 首先檢查業務邏輯狀態
        if (line.call == null) {
            System.out.println("[MULTILINE] ⚠️ 線路 " + line.lineId + " 沒有Call物件，跳過Hold");
            return;
        }

        if (line.state != LineState.ACTIVE) {
            System.out.println("[MULTILINE] ⚠️ 線路 " + line.lineId + " 不是ACTIVE狀態 (" + line.state + ")，跳過Hold");
            return;
        }

        Connection[] connections = line.call.getConnections();
        boolean holdSuccess = false;

        for (Connection connection : connections) {
            if (connection.getAddress().getName().equals(session.extension)) {
                TerminalConnection[] termConns = connection.getTerminalConnections();
                for (TerminalConnection termConn : termConns) {
                    if (termConn instanceof CallControlTerminalConnection) {
                        CallControlTerminalConnection ccTermConn = (CallControlTerminalConnection) termConn;
                        int state = ccTermConn.getCallControlState();
                        System.out.println("[MULTILINE] Hold檢查 線路 " + line.lineId + " JTAPI狀態: " + getStateDescription(state));

                        // *** 更嚴格的狀態檢查 - 只對真正通話中的線路執行Hold ***
                        if (state == CallControlTerminalConnection.TALKING) {
                            try {
                                System.out.println("[MULTILINE] 執行Hold操作 線路 " + line.lineId);
                                ccTermConn.hold();
                                line.state = LineState.HELD;
                                if (line.lineId.equals(session.activeLineId)) {
                                    session.activeLineId = null;

                                    // 查找是否有其他活躍線路，自動設定為新的activeLineId
                                    for (CallLine otherLine : session.lines) {
                                        if (otherLine.state == LineState.ACTIVE) {
                                            session.activeLineId = otherLine.lineId;
                                            System.out.println("[MULTILINE] 自動設定新的活躍線路ID: " + otherLine.lineId);
                                            break;
                                        }
                                    }
                                }
                                System.out.println("[MULTILINE] ✅ 線路 " + line.lineId + " 已成功Hold");

                                // 發送 SSE 事件
                                sendHoldUnholdEvent(session.extension, "hold", "線路 " + line.lineId + " 已保持");
                                holdSuccess = true;
                                return;
                            } catch (Exception holdEx) {
                                System.err.println("[MULTILINE] ❌ Hold操作失敗 線路 " + line.lineId + ": " + holdEx.getMessage());
                                throw holdEx; // 重新拋出異常讓上層處理
                            }
                        } else {
                            System.out.println("[MULTILINE] ℹ️ 線路 " + line.lineId + " 狀態為 " + getStateDescription(state) + "，不需要Hold");
                        }
                    }
                }
                break;
            }
        }

        if (!holdSuccess) {
            System.out.println("[MULTILINE] ⚠️ 線路 " + line.lineId + " 沒有找到可Hold的連接");
        }
    }

    /**
     * Hold除了指定線路外的所有活躍線路
     */
    private void holdOtherActiveLines(MultiLineSession session, String exceptLineId) {
        System.out.println("[MULTILINE] 檢查是否需要Hold其他線路，除外線路: " + exceptLineId);

        // 先統計需要Hold的線路數量
        int activeLinesToHold = 0;
        for (CallLine line : session.lines) {
            if (!line.lineId.equals(exceptLineId) && line.state == LineState.ACTIVE) {
                activeLinesToHold++;
            }
        }

        if (activeLinesToHold == 0) {
            System.out.println("[MULTILINE] ✅ 沒有其他活躍線路需要Hold，跳過Hold操作");
            return;
        }

        System.out.println("[MULTILINE] 發現 " + activeLinesToHold + " 個活躍線路需要Hold");

        for (CallLine line : session.lines) {
            if (!line.lineId.equals(exceptLineId) && line.state == LineState.ACTIVE) {
                System.out.println("[MULTILINE] 嘗試Hold線路: " + line.lineId + " (狀態: " + line.state + ")");
                try {
                    holdLine(session, line);
                    System.out.println("[MULTILINE] ✅ 成功Hold線路: " + line.lineId);
                } catch (Exception e) {
                    System.err.println("[MULTILINE] ⚠️ Hold線路 " + line.lineId + " 失敗，但不阻止接聽: " + e.getMessage());
                    // 不重新拋出異常，避免阻止接聽流程
                }
            }
        }

        System.out.println("[MULTILINE] holdOtherActiveLines 處理完成");
    }

    /**
     * 獲取 CallControlTerminalConnection 狀態的描述
     */
    private String getStateDescription(int state) {
        switch (state) {
            case CallControlTerminalConnection.IDLE: return "IDLE";
            case CallControlTerminalConnection.RINGING: return "RINGING";
            case CallControlTerminalConnection.TALKING: return "TALKING";
            case CallControlTerminalConnection.HELD: return "HELD";
            case CallControlTerminalConnection.BRIDGED: return "BRIDGED";
            case CallControlTerminalConnection.DROPPED: return "DROPPED";
            case CallControlTerminalConnection.UNKNOWN: return "UNKNOWN";
            case CallControlTerminalConnection.INUSE: return "INUSE";
            default: return "STATE_" + state;
        }
    }

    /**
     * 根據通話對象和本地分機號，找到遠端分機號
     * *** 最終偵測版 V12 - 使用 Java 反射機制列出 OriginalCallInfo 的所有可用方法 ***
     */
    private String findRemoteParty(Call call, String localExtension) {
        String fallbackNumber = "未知(分析中)"; // 設定一個備用號碼

        try {
            if (call == null) { return "未知(Call為空)"; }

            // --- 優先邏輯：使用反射來探索 OriginalCallInfo ---
            if (call instanceof com.avaya.jtapi.tsapi.LucentCall) {
                com.avaya.jtapi.tsapi.LucentCall lucentCall = (com.avaya.jtapi.tsapi.LucentCall) call;
                try {
                    com.avaya.jtapi.tsapi.OriginalCallInfo originalCallInfo = lucentCall.getOriginalCallInfo();

                    if (originalCallInfo != null) {
                        // *** 已註解：避免刷屏太多影響 CMD 閱讀 ***
                        // System.out.println("========== [findRemoteParty V12 - REFLECTION START] ==========");
                        // System.out.println("成功獲取 OriginalCallInfo 物件，開始分析其可用方法...");
                        //
                        // // *** 關鍵：使用 Java 反射來獲取所有公開方法 ***
                        // Class<?> originalCallInfoClass = originalCallInfo.getClass();
                        // java.lang.reflect.Method[] methods = originalCallInfoClass.getMethods();
                        //
                        // System.out.println("--- OriginalCallInfo 物件上所有可用的 Public 方法列表 ---");
                        // for (java.lang.reflect.Method method : methods) {
                        //     System.out.println("  -> " + method.getName());
                        // }
                        // System.out.println("---------------------------------------------------------");
                        // System.out.println("請從以上列表中，找出看起來像獲取主叫號碼的方法 (例如 getCallingDevice, getANI, 等)。");
                        // System.out.println("========== [findRemoteParty V12 - REFLECTION END] ==========");
                    }
                } catch (Exception e) {
                    System.out.println("[findRemoteParty V12] 探索 OriginalCallInfo 失敗: " + e.getMessage());
                }
            }

            // --- 標準備援邏輯：正確判斷撥出/來電並返回對方號碼 ---
            if (call instanceof CallControlCall) {
                CallControlCall controlCall = (CallControlCall) call;
                Address callingAddress = controlCall.getCallingAddress();
                Address calledAddress = controlCall.getCalledAddress();

                if (callingAddress != null && calledAddress != null) {
                    String callingNumber = callingAddress.getName();
                    String calledNumber = calledAddress.getName();

                    // 如果主叫號碼是本地分機，說明這是撥出電話，應該顯示被叫號碼
                    if (callingNumber != null && callingNumber.equals(localExtension)) {
                        fallbackNumber = calledNumber != null ? calledNumber : "未知被叫方";
                        System.out.println("[findRemoteParty V12] 撥出電話，對方: " + fallbackNumber);
                    } else {
                        // 否則這是來電，顯示主叫號碼
                        fallbackNumber = callingNumber != null ? callingNumber : "未知主叫方";
                        System.out.println("[findRemoteParty V12] 來電，對方: " + fallbackNumber);
                    }
                } else if (callingAddress != null) {
                    // 只有主叫地址可用時，使用它作為備援
                    fallbackNumber = callingAddress.getName();
                    System.out.println("[findRemoteParty V12] 僅主叫地址可用: " + fallbackNumber);
                }
            }

            return fallbackNumber;

        } catch (Exception e) {
            System.err.println("[findRemoteParty V12] 發生嚴重錯誤: " + e.getMessage());
            return "查詢錯誤";
        }
    }

    /**
     * 獲取連線狀態名稱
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
     * 獲取終端連線狀態名稱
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
     * 發送 Hold/Unhold SSE 事件到前端
     */
    private void sendHoldUnholdEvent(String extension, String action, String message) {
        try {
            Map<String, String> eventData = new HashMap<>();
            eventData.put("action", action);
            eventData.put("extension", extension);
            eventData.put("message", message);
            eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

            // 加入當前活躍線路資訊
            MultiLineSession session = extensionSessions.get(extension);
            if (session != null) {
                eventData.put("activeLineId", session.activeLineId != null ? session.activeLineId : "");
            }

            // 發送 phone_event 事件，讓前端刷新線路狀態
            sseService.sendEvent(extension, "phone_event", eventData);
            System.out.println("[MULTILINE_SSE] 發送事件到分機 " + extension + ": " + action + " - " + message + " (活躍線路: " + (session != null ? session.activeLineId : "N/A") + ")");
        } catch (Exception e) {
            System.err.println("[MULTILINE_SSE] 發送SSE事件失敗: " + e.getMessage());
        }
    }

    // ========================================
    // 對話紀錄管理方法
    // ========================================

    /**
     * 將文字訊息附加到「目前活躍」線路的對話紀錄中
     * @param extension 分機號
     * @param message 要附加的訊息 (例如，語音轉文字的結果)
     * @return 操作結果
     */
    public String appendMessageToActiveLine(String extension, String message) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null || session.activeLineId == null) {
            return "錯誤：沒有活躍的線路可以記錄對話。";
        }

        CallLine activeLine = session.findLineById(session.activeLineId);
        if (activeLine != null && activeLine.state == LineState.ACTIVE) {
            // 將訊息附加到活躍線路的對話紀錄中
            activeLine.conversationLog.append(message).append("\n");
            System.out.println("[MULTILINE] 訊息已記錄到線路 " + activeLine.lineId + ": " + message);
            return "訊息已成功記錄到線路 " + activeLine.lineId;
        }

        return "錯誤：目前沒有處於通話中 (ACTIVE) 的活躍線路可供記錄。";
    }

    /**
     * 獲取指定線路的完整對話紀錄
     * @param extension 分機號
     * @param lineId 要查詢的線路ID
     * @return 該線路的對話紀錄字串
     */
    public String getConversationLogForLine(String extension, String lineId) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null) {
            return "錯誤：找不到分機 " + extension + " 的會話。";
        }

        CallLine line = session.findLineById(lineId);
        if (line == null) {
            return "錯誤：在分機 " + extension + " 上找不到線路 " + lineId + "。";
        }

        return line.conversationLog.toString();
    }

    /**
     * 將文字訊息附加到指定線路的對話紀錄中
     * @param extension 分機號
     * @param lineId 線路ID
     * @param message 要附加的訊息
     * @return 操作結果
     */
    public String appendMessageToLine(String extension, String lineId, String message) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null) {
            return "錯誤：找不到分機 " + extension + " 的會話。";
        }

        CallLine line = session.findLineById(lineId);
        if (line == null) {
            return "錯誤：找不到線路 " + lineId + "。";
        }

        line.conversationLog.append(message).append("\n");
        System.out.println("[MULTILINE] 訊息已記錄到線路 " + lineId + ": " + message);
        return "訊息已成功記錄到線路 " + lineId;
    }

    /**
     * 清除指定線路的對話紀錄
     * @param extension 分機號
     * @param lineId 線路ID
     * @return 操作結果
     */
    public String clearConversationLogForLine(String extension, String lineId) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null) {
            return "錯誤：找不到分機 " + extension + " 的會話。";
        }

        CallLine line = session.findLineById(lineId);
        if (line == null) {
            return "錯誤：找不到線路 " + lineId + "。";
        }

        line.conversationLog.setLength(0);
        System.out.println("[MULTILINE] 已清除線路 " + lineId + " 的對話紀錄");
        return "已清除線路 " + lineId + " 的對話紀錄";
    }

    /**
     * 獲取當前活躍線路的對話紀錄
     * @param extension 分機號
     * @return 活躍線路的對話紀錄
     */
    public String getActiveLineConversationLog(String extension) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null || session.activeLineId == null) {
            return "";
        }

        CallLine activeLine = session.findLineById(session.activeLineId);
        if (activeLine != null) {
            return activeLine.conversationLog.toString();
        }

        return "";
    }

    /**
     * 獲取當前活躍線路的 ID
     * @param extension 分機號
     * @return 活躍線路ID，如果沒有則返回空字串
     */
    public String getActiveLineId(String extension) {
        MultiLineSession session = extensionSessions.get(extension);
        if (session == null || session.activeLineId == null) {
            return "";
        }
        return session.activeLineId;
    }
}