// Avaya Phone Web Component - Simplified Version - UPDATED v2.0
class AvayaPhoneComponent extends HTMLElement {
    constructor() {
        super();
        this.attachShadow({ mode: 'open' });
        
        // State variables
        this.isLoggedIn = false;
        this.isUuiFetching = false;
        this.agentLoggedIn = false;
        this.agentOnlyLoggedOut = false;
        this.loginInProgress = false; // 防彈跳標記
        this.currentAgentNumber = '';
        this.currentMonitorTarget = '';
        this.eventSource = null;
        this.currentExtension = '';
        this.currentLicenseSessionId = null;
        this.heartbeatIntervalId = null;
        this.userRole = '';
        this.extensionStatusCache = {};
        this.currentTransferType = null;
        this.isProcessingBarge = false; // 闖入防抖動標記
        this.isProcessingMonitor = false; // 監聽防抖動標記
        this.isProcessingStopAll = false; // 掛斷所有監聽防抖動標記
        this.multilineEventsBound = false; // 多線事件綁定標記
        this.monitorWindowEventsBound = false; // 監聽視窗事件綁定標記
        this.currentConfirmType = null;
        
        // STT 相關變數
        this.sttMessages = []; // 用來儲存所有 STT 訊息（舊版，保留向後兼容）
        this.isSttModalOpen = false; // 追蹤 STT 視窗是否開啟
        this.lineMessages = {  // 為每條線路儲存獨立的對話紀錄
            1: [],  // 第一線
            2: [],  // 第二線
            3: []   // 第三線
        };
        this.currentSelectedLine = 1;  // 目前選中的標籤頁（預設第一線）

        // UCID 到線路編號的對應關係 (用於摘要推送)
        this.ucidToLineMap = new Map();  // Map<ucid, lineNumber>

        // 最後活躍的線路ID (用於通話結束後的 STT 訊息和摘要)
        this.lastActiveLineId = '';

        // 多線管理相關變數
        this.serverLinesCache = null;
        this.serverLinesCacheTime = 0;
        this.lastServerLinesCall = 0;
        
        // 動態檢測 API 基礎 URL
        this.apiBaseUrl = this.getApiBaseUrl();
        
        // 通話狀態管理
        this.hasActiveCall = false;

        // 活躍線路追蹤
        this.currentActiveLineId = '';  // 當前活躍線路ID

        this.loadContent();
    }
    
    // 更新按鈕狀態基於通話狀態
    updateButtonStates() {
        const shadow = this.shadowRoot;
        if (!shadow) return;
        
        const answerBtn = shadow.querySelector('.control-btn.answer');
        const transferBtn = shadow.querySelector('.control-btn.transfer');
        
        if (answerBtn) {
            if (this.hasActiveCall) {
                answerBtn.style.opacity = '1';
                answerBtn.style.cursor = 'pointer';
                answerBtn.style.pointerEvents = 'auto';
            } else {
                answerBtn.style.opacity = '0.5';
                answerBtn.style.cursor = 'not-allowed';
                answerBtn.style.pointerEvents = 'none';
            }
        }
        
        if (transferBtn) {
            if (this.hasActiveCall) {
                transferBtn.style.opacity = '1';
                transferBtn.style.cursor = 'pointer';
                transferBtn.style.pointerEvents = 'auto';
            } else {
                transferBtn.style.opacity = '0.5';
                transferBtn.style.cursor = 'not-allowed';
                transferBtn.style.pointerEvents = 'none';
            }
        }
        
        console.log(`🎮 按鈕狀態更新: 有通話=${this.hasActiveCall}, 接聽按鈕=${this.hasActiveCall ? '啟用' : '禁用'}, 轉接按鈕=${this.hasActiveCall ? '啟用' : '禁用'}`);
    }
    
    getApiBaseUrl() {
        // 獲取當前腳本的來源 URL
        const currentScript = document.currentScript || 
                              Array.from(document.scripts).find(script => 
                                  script.src.includes('avaya-phone-web-component-v2.js'));
        
        if (currentScript && currentScript.src) {
            const scriptUrl = new URL(currentScript.src);
            const baseUrl = `${scriptUrl.protocol}//${scriptUrl.host}`;
            console.log('🌐 Auto-detected API base URL:', baseUrl);
            return baseUrl;
        }
        
        // 如果無法檢測，回退到相對路徑
        console.log('⚠️ Could not detect API base URL, using relative paths');
        return '';
    }
    
    async loadContent() {
        try {
            console.log('🚀 Using NEW embedded Web Component v2.6 - Fixed monitor panel alignment!');
            console.log('📋 Transfer button text: WHITE color on yellow background');
            console.log('🎨 Monitor panel: Dynamic positioning to top: 80px!');
            // Embedded HTML content - no external dependency
            const bodyContent = `
    <div class="login-container" id="loginContainer">
        <h1>Avaya 系統登入</h1>
        <div class="form-group">
            <label for="extension">控制分機號碼:</label>
            <input type="text" id="extension" name="extension" value="" placeholder="請輸入分機號碼" required>
        </div>
        <div class="form-group">
            <label for="agentId">Agent 帳號:</label>
            <input type="text" id="agentId" name="agentId" value="" placeholder="請輸入Agent帳號" required>
        </div>
        <button type="button" class="login-btn">登入</button>
    </div>

    <div class="phone-interface" id="phoneInterface">
        
        <div class="control-bar">
            <div class="control-left">
                <div class="status-info" id="extensionInfo">分機: --</div>
                <div class="status-info" id="agentStatusBar">Agent: 未登入</div>
            </div>
            
            <div class="control-center">
                <button class="control-btn answer">接聽</button>
                <button class="control-btn hangup">掛斷</button>
                <button class="control-btn dial">撥號</button>
                
                <div class="dropdown">
                    <button class="control-btn transfer">轉接</button>
                    <div class="dropdown-content" id="transferDropdown">
                        <a>轉接</a>
                        <a>諮詢</a>
                        <a>多方會議</a>
                    </div>
                </div>
                
                <div class="dropdown">
                    <button class="control-btn agent" id="agentBtn">Agent 狀態</button>
                    <div class="dropdown-content" id="agentDropdown">
                        <a>Manual-in</a>
                        <a>Auto-in</a>
                        <a>AUX</a>
                    </div>
                </div>
                
                <button class="control-btn monitor" id="monitor-btn">監聽</button>
                <button class="control-btn" style="background: #28a745; color: white;">多線</button>
                <button class="control-btn stt-log" id="stt-log-btn" style="background: #007bff; color: white;">文字紀錄</button>
            </div>
            
            <div class="control-right">
                <button class="force-hangup-ghost-btn" id="forceHangupGhostBtn" style="display: none; background: #dc3545; color: white; padding: 10px 16px; border: none; border-radius: 6px; cursor: pointer; font-size: 14px; font-weight: 600; margin-right: 10px; animation: blink 1s infinite;" title="清除幽靈通話">🚫 清除幽靈電話</button>
                <button class="logout-btn-bar">登出</button>
                <button class="login-agent-btn" id="loginAgentBtn" style="display: none;">登入Agent</button>
            </div>
        </div>
        
        <!-- 多線控制區域 -->
        <div id="multilinePanel" style="display: none; position: fixed; top: 80px; left: 50%; transform: translateX(-50%); width: 90%; max-width: 1000px; background: white; padding: 0; border-radius: 10px; box-shadow: 0 4px 20px rgba(0,0,0,0.3); z-index: 2000;">
            <div id="linesList" class="lines-container">
                <!-- 線路會在這裡動態生成 -->
            </div>
        </div>
    </div>

    <div class="modal" id="dialModal">
        <div class="modal-content">
            <h2 id="dialTitle">撥號</h2>
            <input type="text" class="modal-input" id="dialNumber" placeholder="請輸入要撥打的電話號碼" autofocus>
            <div style="margin: 15px 0; font-size: 14px; color: #666;">
                <span id="dialDescription">撥打電話</span>
            </div>
            <div>
                <button class="modal-btn primary">撥號</button>
                <button class="modal-btn secondary">取消</button>
            </div>
        </div>
    </div>

    <div class="modal" id="multilineDialModal">
        <div class="modal-content">
            <h2 id="multilineDialTitle">撥號</h2>
            <input type="text" class="modal-input" id="multilineDialNumber" placeholder="請輸入要撥打的電話號碼" autofocus>
            <div style="margin: 15px 0; font-size: 14px; color: #666;">
                <span id="multilineDialDescription">撥打電話</span>
            </div>
            <div>
                <button class="modal-btn primary">撥號</button>
                <button class="modal-btn secondary">取消</button>
            </div>
        </div>
    </div>

    <div class="modal" id="transferInputModal">
        <div class="modal-content">
            <h2 id="transferInputTitle">轉接</h2>
            <input type="text" class="modal-input" id="transferInputNumber" placeholder="請輸入要轉接的分機號碼" autofocus>
            <div style="margin: 15px 0; font-size: 14px; color: #666;">
                <span id="transferInputDescription">轉接電話</span>
            </div>
            <div>
                <button class="modal-btn primary">轉接</button>
                <button class="modal-btn secondary">取消</button>
            </div>
        </div>
    </div>

    <div class="modal" id="confirmModal">
        <div class="modal-content" tabindex="0">
            <h2 id="confirmTitle">確認操作</h2>
            <div style="margin: 15px 0; font-size: 14px; color: #666;">
                <span id="confirmDescription">請確認操作</span>
            </div>
            <div>
                <button class="modal-btn primary">確定</button>
                <button class="modal-btn secondary">取消</button>
            </div>
        </div>
    </div>

    <div class="monitor-window" id="monitorWindow">
        <div class="monitor-header" style="padding: 10px; border-bottom: 1px solid #ddd; background: #f8f9fa;">
            <button class="control-btn" id="stopAllMonitoringBtn" 
                    style="background: #dc3545; color: white; width: 100%; padding: 8px 16px; border: none; border-radius: 4px; cursor: pointer; font-size: 14px;">
                🔇 掛斷所有監聽
            </button>
        </div>
        <ul class="extension-list" id="extensionList">
            <!-- 監聽列表將動態載入 -->
        </ul>
    </div>

    <div class="stt-window" id="sttLogModal">
        <div class="stt-header" id="sttDragHandle">
            <h2>即時文字紀錄</h2>
            <button class="stt-close-btn">&times;</button>
        </div>
        <div class="stt-tabs">
            <button class="stt-tab active" data-line="1">第一線</button>
            <button class="stt-tab" data-line="2">第二線</button>
            <button class="stt-tab" data-line="3">第三線</button>
        </div>
        <div class="stt-chat-window" id="sttChatWindow">
            <div class="stt-empty-state">連接到分機後，通話內容將在這裡顯示</div>
        </div>
    </div>
            `;
            
            // Embedded styles - no external dependency
            const styles = `
        * {
            margin: 0;
            padding: 0;
            box-sizing: border-box;
        }

        body {
            font-family: 'Microsoft JhengHei', Arial, sans-serif;
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            min-height: 100vh;
            overflow-x: hidden;
        }

        .login-container {
            max-width: 400px;
            margin: 0 auto;
            padding: 40px 30px;
            background: rgba(255, 255, 255, 0.95);
            border-radius: 15px;
            box-shadow: 0 15px 35px rgba(0, 0, 0, 0.1);
            backdrop-filter: blur(10px);
            position: fixed;
            top: 50%;
            left: 50%;
            transform: translate(-50%, -50%);
            z-index: 1000;
            border: 1px solid rgba(255, 255, 255, 0.2);
        }

        .login-container h1 {
            text-align: center;
            margin-bottom: 30px;
            color: #333;
            font-size: 24px;
            font-weight: 600;
        }

        .form-group {
            margin-bottom: 20px;
        }

        .form-group label {
            display: block;
            margin-bottom: 8px;
            color: #555;
            font-weight: 500;
            font-size: 14px;
        }

        .form-group input {
            width: 100%;
            padding: 12px 15px;
            border: 2px solid #e1e5e9;
            border-radius: 8px;
            font-size: 16px;
            transition: all 0.3s ease;
            background: #fff;
        }

        .form-group input:focus {
            outline: none;
            border-color: #667eea;
            box-shadow: 0 0 0 3px rgba(102, 126, 234, 0.1);
        }

        .login-btn {
            width: 100%;
            padding: 12px;
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: white;
            border: none;
            border-radius: 8px;
            font-size: 16px;
            font-weight: 600;
            cursor: pointer;
            transition: all 0.3s ease;
        }

        .login-btn:hover {
            transform: translateY(-2px);
            box-shadow: 0 8px 25px rgba(102, 126, 234, 0.3);
        }

        .login-btn:disabled {
            opacity: 0.6;
            cursor: not-allowed;
            transform: none;
        }

        .phone-interface {
            display: none;
            padding: 20px;
            min-height: 100vh;
        }


        .control-bar {
            position: fixed;
            top: 0;
            left: 0;
            right: 0;
            height: 80px;
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            backdrop-filter: blur(15px);
            border-bottom: 1px solid rgba(0, 0, 0, 0.1);
            display: flex;
            align-items: center;
            justify-content: space-between;
            padding: 0 50px;
            z-index: 999;
            box-shadow: 0 2px 10px rgba(0, 0, 0, 0.1);
            overflow: visible; /* 關鍵修正：允許子元素溢出 */
        }

        .control-left, .control-right {
            display: flex;
            align-items: center;
            gap: 15px;
        }

        .control-center {
            display: flex;
            align-items: center;
            gap: 10px;
            flex-wrap: nowrap;
            justify-content: center;
            overflow-x: auto;
        }

        .status-info {
            font-size: 14px;
            font-weight: 600;
            color: white;
            padding: 8px 12px;
            background: rgba(255, 255, 255, 0.2);
            border-radius: 6px;
            backdrop-filter: blur(10px);
            border: 1px solid rgba(255, 255, 255, 0.3);
        }

        .control-btn {
            padding: 10px 16px;
            border: none;
            border-radius: 6px;
            cursor: pointer;
            font-size: 14px;
            font-weight: 600;
            transition: all 0.3s ease;
            white-space: nowrap;
        }

        .control-btn.answer {
            background: #28a745;
            color: white;
        }

        .control-btn.hangup {
            background: #dc3545;
            color: white;
        }

        .control-btn.dial {
            background: #17a2b8;
            color: white;
        }

        .control-btn.transfer {
            background: #ffc107;
            color: white;
        }

        .control-btn.agent {
            background: #6f42c1;
            color: white;
        }

        .control-btn.monitor {
            background: #fd7e14;
            color: white;
        }

        .control-btn.stt-log {
            background: #007bff;
            color: white;
            font-size: 13px;
            min-width: 80px;
        }

        .control-btn:hover {
            transform: translateY(-2px);
            box-shadow: 0 4px 12px rgba(0, 0, 0, 0.2);
        }

        .logout-btn-bar {
            background: #dc3545;
            color: white;
            border: none;
            padding: 10px 20px;
            border-radius: 25px;
            cursor: pointer;
            font-weight: 600;
            transition: all 0.3s ease;
            font-size: 14px;
        }

        .logout-btn-bar:hover {
            background: #c82333;
            transform: translateY(-2px);
            box-shadow: 0 5px 15px rgba(220, 53, 69, 0.3);
        }

        .login-agent-btn {
            background: #28a745;
            color: white;
            border: none;
            padding: 10px 20px;
            border-radius: 25px;
            cursor: pointer;
            font-weight: 600;
            transition: all 0.3s ease;
            font-size: 14px;
        }

        .login-agent-btn:hover {
            background: #218838;
            transform: translateY(-2px);
            box-shadow: 0 5px 15px rgba(40, 167, 69, 0.3);
        }

        .dropdown {
            position: relative;
            display: inline-block;
        }

        .dropdown-content {
            display: none;
            position: fixed; /* 改用 fixed 定位，不受父容器限制 */
            background-color: white;
            min-width: 120px;
            box-shadow: 0 8px 25px rgba(0, 0, 0, 0.15);
            border-radius: 6px;
            z-index: 1001;
            border: 1px solid rgba(0, 0, 0, 0.1);
            /* top 和 left 將由 JavaScript 動態計算 */
        }

        .dropdown-content a {
            color: #333;
            padding: 12px 16px;
            text-decoration: none;
            display: block;
            cursor: pointer;
            transition: background-color 0.2s ease;
            font-size: 14px;
            border-bottom: 1px solid rgba(0, 0, 0, 0.05);
        }

        .dropdown-content a:last-child {
            border-bottom: none;
        }

        .dropdown-content a:hover {
            background-color: #f8f9fa;
        }

        .modal {
            display: none;
            position: fixed;
            z-index: 10002;
            left: 0;
            top: 0;
            width: 100%;
            height: 100%;
            background-color: rgba(0, 0, 0, 0.5);
            backdrop-filter: blur(5px);
        }

        .modal-content {
            background-color: white;
            margin: 15% auto;
            padding: 30px;
            border-radius: 10px;
            width: 400px;
            text-align: center;
            box-shadow: 0 4px 20px rgba(0, 0, 0, 0.3);
            max-width: 90%;
        }

        .modal-input {
            width: 100%;
            padding: 12px;
            margin: 10px 0;
            border: 1px solid #ddd;
            border-radius: 5px;
            font-size: 16px;
            box-sizing: border-box;
        }

        .modal-btn {
            padding: 10px 20px;
            margin: 5px;
            border: none;
            border-radius: 5px;
            cursor: pointer;
            font-size: 14px;
        }

        .modal-btn.primary {
            background: #007bff;
            color: white;
        }

        .modal-btn.secondary {
            background: #6c757d;
            color: white;
        }

        .monitor-window {
            display: none;
            position: fixed;
            top: 80px;
            left: 50%;
            transform: translateX(-50%);
            width: 700px;
            max-height: 60vh;
            background: white;
            border-radius: 10px;
            box-shadow: 0 4px 20px rgba(0, 0, 0, 0.3);
            z-index: 1000;
            overflow: hidden;
        }

        .extension-list {
            list-style: none;
            max-height: 400px;
            overflow-y: auto;
            padding: 0;
        }

        .extension-item {
            padding: 15px;
            border-bottom: 1px solid #eee;
            display: flex;
            justify-content: space-between;
            align-items: center;
        }

        .extension-actions {
            display: flex;
            gap: 10px;
        }

        .action-btn {
            padding: 6px 12px;
            border: none;
            border-radius: 4px;
            cursor: pointer;
            font-size: 12px;
            transition: all 0.2s ease;
        }

        .listen-btn {
            background: #28a745;
            color: white;
        }

        .barge-btn {
            background: #ffc107;
            color: #333;
        }

        .stop-btn {
            background: #dc3545;
            color: white;
        }

        /* STT 視窗容器 - 類似多線面板 */
        .stt-window {
            display: none;
            position: fixed;
            top: 160px;  /* 修改：從 100px 改為 160px (往下 60px) */
            left: 50%;  /* 修改：水平置中 */
            transform: translateX(-50%);  /* 修改：水平置中偏移 */
            width: 500px;
            max-width: 90vw;
            background: white;
            border-radius: 10px;
            box-shadow: 0 4px 20px rgba(0,0,0,0.3);
            z-index: 2001;
            pointer-events: auto;
        }

        /* STT Header 樣式 - 可拖移 */
        .stt-header {
            display: flex;
            justify-content: space-between;
            align-items: center;
            padding: 15px 20px;
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: white;
            border-radius: 10px 10px 0 0;
            cursor: move;
            user-select: none;
        }

        .stt-header h2 {
            margin: 0;
            font-size: 18px;
            font-weight: 600;
        }

        .stt-close-btn {
            background: rgba(255, 255, 255, 0.2);
            border: none;
            border-radius: 50%;
            width: 32px;
            height: 32px;
            font-size: 20px;
            cursor: pointer;
            color: white;
            display: flex;
            align-items: center;
            justify-content: center;
            transition: background 0.2s;
        }

        .stt-close-btn:hover {
            background: rgba(255, 255, 255, 0.3);
        }

        /* STT 標籤頁容器 */
        .stt-tabs {
            display: flex;
            background: #f0f0f0;
            border-bottom: 2px solid #ddd;
        }

        /* STT 標籤按鈕 */
        .stt-tab {
            flex: 1;
            padding: 12px 20px;
            background: transparent;
            border: none;
            border-bottom: 3px solid transparent;
            cursor: pointer;
            font-size: 14px;
            font-weight: 500;
            color: #666;
            transition: all 0.3s ease;
            position: relative;
        }

        .stt-tab:hover {
            background: rgba(102, 126, 234, 0.1);
            color: #667eea;
        }

        .stt-tab.active {
            background: white;
            color: #667eea;
            border-bottom-color: #667eea;
            font-weight: 600;
        }

        .stt-tab.has-messages::after {
            content: '●';
            position: absolute;
            top: 8px;
            right: 8px;
            color: #28a745;
            font-size: 12px;
        }

        /* STT 對話視窗 */
        .stt-chat-window {
            height: 60vh;
            max-height: 500px;
            overflow-y: auto;
            padding: 15px;
            background-color: #f7f7f7;
            border-radius: 0 0 10px 10px;
            display: flex;
            flex-direction: column;
            gap: 12px;
        }

        /* 空狀態提示 */
        .stt-empty-state {
            text-align: center;
            color: #666;
            font-style: italic;
            margin-top: 50px;
        }

        /* 每一條訊息的容器 */
        .stt-message-item {
            display: flex;
            max-width: 80%;
        }

        /* 客戶訊息 (customer) - 靠左 */
        .stt-message-item.customer {
            align-self: flex-start;
        }

        /* 座席訊息 (agent) - 靠右 */
        .stt-message-item.agent {
            align-self: flex-end;
        }

        /* 訊息泡泡 */
        .stt-message-bubble {
            padding: 10px 15px;
            border-radius: 18px;
            font-size: 14px;
            line-height: 1.5;
            word-wrap: break-word;
            position: relative;
        }

        /* 客戶訊息泡泡樣式 */
        .stt-message-item.customer .stt-message-bubble {
            background-color: #e4e6eb;
            color: #050505;
            border-top-left-radius: 5px;
        }

        /* 座席訊息泡泡樣式 */
        .stt-message-item.agent .stt-message-bubble {
            background-color: #0084ff;
            color: white;
            border-top-right-radius: 5px;
        }

        /* 訊息標籤 */
        .stt-message-label {
            font-size: 12px;
            font-weight: bold;
            margin-bottom: 4px;
            opacity: 0.8;
        }

        /* 時間戳記 */
        .stt-message-timestamp {
            font-size: 10px;
            opacity: 0.6;
            margin-top: 4px;
        }

        /* 摘要訊息樣式 */
        .stt-message-item.summary {
            justify-content: center;
            margin: 15px 0;
        }

        .stt-message-item.summary .stt-message-bubble {
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: white;
            border-radius: 10px;
            max-width: 90%;
            box-shadow: 0 4px 12px rgba(102, 126, 234, 0.3);
        }

        .stt-message-label.summary-label {
            font-size: 14px;
            font-weight: bold;
            margin-bottom: 8px;
            border-bottom: 1px solid rgba(255, 255, 255, 0.3);
            padding-bottom: 8px;
        }

        .summary-content {
            line-height: 1.6;
            white-space: pre-wrap;
            word-wrap: break-word;
        }

        .summary-content strong {
            font-weight: 600;
            display: block;
            margin-top: 8px;
        }

        .lines-container {
            display: grid;
            grid-template-columns: repeat(auto-fit, minmax(300px, 1fr));
            gap: 5px;
            padding: 5px;
            background: #f8f9fa;
            min-height: auto;
            height: auto;
            border-radius: 10px;
            width: 100%;
            max-width: 100%;
            box-sizing: border-box;
        }

        .line-item {
            background: white;
            border: 2px solid #e9ecef;
            border-radius: 10px;
            padding: 15px;
            height: 60px;
            display: flex;
            align-items: center;
            gap: 15px;
            transition: all 0.3s ease;
            cursor: pointer;
            box-sizing: border-box;
            margin: 0;
        }

        .line-item:hover {
            box-shadow: 0 4px 12px rgba(0,0,0,0.15);
            transform: translateY(-2px);
        }

        .line-icon {
            width: 32px;
            height: 32px;
            border-radius: 50%;
            display: flex;
            align-items: center;
            justify-content: center;
            font-size: 14px;
            font-weight: bold;
            color: white;
            transition: all 0.3s ease;
        }

        .line-icon.idle {
            background: #6c757d;
        }

        .line-icon.ringing {
            background: #28a745;
            animation: blink 1s infinite;
        }

        .line-icon.active {
            background: #007bff;
        }

        .line-icon.hold {
            background: #fd7e14;
        }

        @keyframes blink {
            0%, 50% { opacity: 1; }
            51%, 100% { opacity: 0.3; }
        }

        .line-info {
            flex: 1;
        }

        .line-number {
            font-weight: bold;
            font-size: 16px;
            color: #333;
            margin-bottom: 5px;
        }

        .line-status {
            font-size: 14px;
            color: #666;
        }

        .line-actions {
            display: flex;
            gap: 8px;
        }

        .line-btn {
            padding: 6px 12px;
            border: none;
            border-radius: 5px;
            cursor: pointer;
            font-size: 12px;
            transition: all 0.2s ease;
        }

        .line-btn:hover {
            transform: translateY(-1px);
            box-shadow: 0 2px 6px rgba(0,0,0,0.2);
        }

        .line-btn.hangup {
            background: #dc3545;
            color: white;
        }

        .line-btn.hold {
            background: #fd7e14;
            color: white;
        }

        .line-btn.unhold {
            background: #28a745;
            color: white;
        }
            `;
            
            // Set Shadow DOM content with embedded styles and content
            this.shadowRoot.innerHTML = `
                <style>
                    :host {
                        display: block;
                        width: 100%;
                        pointer-events: none; /* 讓整個組件透明 */
                    }
                    
                    /* 只有實際內容區域才能接收點擊 */
                    .login-container,
                    .control-bar,
                    .modal,
                    .monitor-window,
                    .uui-popup,
                    #multilinePanel {
                        pointer-events: auto;
                    }
                    
                    /* UUI 彈窗樣式 */
                    .uui-popup {
                        display: none;
                        position: fixed;
                        bottom: 20px;
                        right: 20px;
                        width: 350px;
                        background-color: #fff;
                        border-radius: 8px;
                        box-shadow: 0 5px 25px rgba(0,0,0,0.2);
                        z-index: 2000;
                        overflow: hidden;
                        border-top: 5px solid #007bff;
                        transition: all 0.3s ease-in-out;
                        pointer-events: auto;
                    }

                    .uui-header {
                        background-color: #f8f9fa;
                        padding: 10px 15px;
                        display: flex;
                        justify-content: space-between;
                        align-items: center;
                        border-bottom: 1px solid #dee2e6;
                    }

                    .uui-header h3 {
                        margin: 0;
                        font-size: 16px;
                        color: #333;
                    }

                    .uui-close-btn {
                        background: none;
                        border: none;
                        font-size: 20px;
                        cursor: pointer;
                        color: #6c757d;
                    }

                    .uui-content {
                        padding: 15px;
                        font-size: 14px;
                        line-height: 1.6;
                    }

                    .uui-content strong {
                        color: #495057;
                    }
                    
                    ${styles}
                    
                    .lines-container {
                        display: grid !important;
                        grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)) !important;
                        gap: 5px !important;
                        padding: 5px !important;
                        background: #f8f9fa !important;
                        min-height: auto !important;
                        height: auto !important;
                        border-radius: 10px !important;
                        width: 100% !important;
                        max-width: 100% !important;
                        box-sizing: border-box !important;
                    }
                    
                    .line-item {
                        background: white !important;
                        border: 2px solid #e9ecef !important;
                        border-radius: 10px !important;
                        padding: 15px !important;
                        height: 60px !important;
                        display: flex !important;
                        align-items: center !important;
                        gap: 15px !important;
                        transition: all 0.3s ease !important;
                        cursor: pointer !important;
                        box-sizing: border-box !important;
                        margin: 0 !important;
                    }
                    
                    .line-item:hover {
                        box-shadow: 0 4px 12px rgba(0,0,0,0.15);
                        transform: translateY(-2px);
                    }
                    
                    .line-icon {
                        width: 32px;
                        height: 32px;
                        border-radius: 50%;
                        display: flex;
                        align-items: center;
                        justify-content: center;
                        font-size: 14px;
                        font-weight: bold;
                        color: white;
                        transition: all 0.3s ease;
                    }
                    
                    .line-icon.idle {
                        background: #6c757d;
                    }
                    
                    .line-icon.ringing {
                        background: #28a745;
                        animation: blink 1s infinite;
                    }
                    
                    .line-icon.active {
                        background: #007bff;
                    }
                    
                    .line-icon.hold {
                        background: #fd7e14;
                    }
                    
                    @keyframes blink {
                        0%, 50% { opacity: 1; }
                        51%, 100% { opacity: 0.3; }
                    }
                    
                    .line-info {
                        flex: 1;
                    }
                    
                    .line-number {
                        font-weight: bold;
                        font-size: 16px;
                        color: #333;
                        margin-bottom: 5px;
                    }
                    
                    .line-status {
                        font-size: 14px;
                        color: #666;
                    }
                    
                    .line-actions {
                        display: flex;
                        gap: 8px;
                    }
                    
                    .line-btn {
                        padding: 8px 16px;
                        border: none;
                        border-radius: 6px;
                        cursor: pointer;
                        font-size: 13px;
                        font-weight: 500;
                        transition: all 0.2s ease;
                        min-width: 60px;
                    }
                    
                    .line-btn:hover {
                        transform: translateY(-1px);
                        box-shadow: 0 2px 6px rgba(0,0,0,0.2);
                    }
                    
                    .line-btn.hangup-btn, .line-btn.hangup {
                        background: #dc3545;
                        color: white;
                    }
                    
                    .line-btn.hold-btn, .line-btn.hold {
                        background: #fd7e14;
                        color: white;
                    }
                    
                    .line-btn.unhold-btn, .line-btn.unhold, .line-btn.answer-btn {
                        background: #28a745;
                        color: white;
                    }
                    
                    .line-btn.dial-btn {
                        background: #20c997;
                        color: white;
                    }
                    
                    /* 確保多線面板尺寸與 avaya-phone.html 一致 */
                    #multilinePanel {
                        display: none;
                        position: fixed;
                        top: 80px;
                        left: 50%;
                        transform: translateX(-50%);
                        width: 90%;
                        max-width: 1000px;
                        background: white;
                        padding: 0;
                        border-radius: 10px;
                        box-shadow: 0 4px 20px rgba(0,0,0,0.3);
                        z-index: 2000;
                    }
                    
                    /* 確保 modal 樣式與 avaya-phone.html 一致 */
                    .modal-content {
                        background-color: white;
                        margin: 15% auto;
                        padding: 30px;
                        border-radius: 10px;
                        width: 400px;
                        text-align: center;
                        box-shadow: 0 4px 20px rgba(0,0,0,0.3);
                        max-width: 90%;
                    }
                    
                    .modal-input {
                        width: 100%;
                        padding: 12px;
                        margin: 10px 0;
                        border: 1px solid #ddd;
                        border-radius: 5px;
                        font-size: 16px;
                        box-sizing: border-box;
                    }
                    
                    .modal-btn {
                        padding: 10px 20px;
                        margin: 5px;
                        border: none;
                        border-radius: 5px;
                        cursor: pointer;
                        font-size: 14px;
                    }
                    
                    .modal-btn.primary {
                        background: #007bff;
                        color: white;
                    }
                    
                    .modal-btn.secondary {
                        background: #6c757d;
                        color: white;
                    }
                </style>
                ${bodyContent}
                
                <!-- UUI 彈窗 -->
                <div class="uui-popup" id="uuiPopup">
                    <div class="uui-header">
                        <h3>📞 客戶來電資訊 (UUI)</h3>
                        <button class="uui-close-btn">&times;</button>
                    </div>
                    <div class="uui-content" id="uuiContent">
                        正在載入...
                    </div>
                </div>
            `;
            
            // Remove all onclick attributes from Shadow DOM content
            this.removeOnClickAttributes();
            
            // Initialize the component
            this.initializeComponent();
            
        } catch (error) {
            console.error('載入 Avaya Phone 失敗:', error);
            this.showFallback();
        }
    }
    
    removeOnClickAttributes() {
        // Remove all onclick attributes to prevent conflicts
        const elementsWithOnClick = this.shadowRoot.querySelectorAll('[onclick]');
        elementsWithOnClick.forEach(element => {
            element.removeAttribute('onclick');
        });
        
        // Also remove onkeypress attributes to prevent conflicts
        const elementsWithOnKeypress = this.shadowRoot.querySelectorAll('[onkeypress]');
        elementsWithOnKeypress.forEach(element => {
            element.removeAttribute('onkeypress');
        });
        
        console.log(`✅ 移除了 ${elementsWithOnClick.length} 個 onclick 屬性 和 ${elementsWithOnKeypress.length} 個 onkeypress 屬性`);
    }
    
    initializeComponent() {
        // Bind all event handlers
        this.bindEventHandlers();
        
        // Initialize UI state
        this.initializeUI();
        
        console.log('✅ Avaya Phone Web Component 初始化完成');
    }
    
    bindEventHandlers() {
        const shadow = this.shadowRoot;
        
        // Login button
        const loginBtn = shadow.querySelector('.login-btn');
        if (loginBtn) {
            loginBtn.addEventListener('click', () => this.login());
        }
        
        // Control buttons
        const answerBtn = shadow.querySelector('.control-btn.answer');
        if (answerBtn) {
            answerBtn.addEventListener('click', () => this.answer());
        }
        
        const hangupBtn = shadow.querySelector('.control-btn.hangup');
        if (hangupBtn) {
            hangupBtn.addEventListener('click', () => this.hangup());
        }
        
        const dialBtn = shadow.querySelector('.control-btn.dial');
        if (dialBtn) {
            dialBtn.addEventListener('click', () => this.dial());
        }
        
        const transferBtn = shadow.querySelector('.control-btn.transfer');
        if (transferBtn) {
            transferBtn.addEventListener('click', () => this.toggleTransfer());
        }
        
        const agentBtn = shadow.querySelector('.control-btn.agent');
        if (agentBtn) {
            agentBtn.addEventListener('click', () => this.toggleAgentDropdown());
        }
        
        const monitorBtn = shadow.querySelector('.control-btn.monitor');
        if (monitorBtn) {
            monitorBtn.addEventListener('click', () => this.toggleMonitor());
        }
        
        // STT 按鈕事件
        const sttLogBtn = shadow.querySelector('#stt-log-btn');
        console.log('🔍 尋找文字紀錄按鈕:', {
            found: !!sttLogBtn,
            element: sttLogBtn,
            display: sttLogBtn ? sttLogBtn.style.display : 'N/A',
            visible: sttLogBtn ? sttLogBtn.offsetWidth > 0 && sttLogBtn.offsetHeight > 0 : false
        });
        
        if (sttLogBtn) {
            sttLogBtn.addEventListener('click', () => {
                console.log('📝 文字紀錄按鈕被點擊');
                this.toggleSttLogModal();
            });
            console.log('✅ 文字紀錄按鈕事件已綁定');
        } else {
            console.error('❌ 找不到文字紀錄按鈕 (#stt-log-btn)');
        }
        
        const sttCloseBtn = shadow.querySelector('.stt-close-btn');
        if (sttCloseBtn) {
            sttCloseBtn.addEventListener('click', () => this.toggleSttLogModal());
        }

        // 綁定 STT 標籤頁切換事件
        const sttTabs = shadow.querySelectorAll('.stt-tab');
        sttTabs.forEach(tab => {
            tab.addEventListener('click', () => {
                const lineNumber = parseInt(tab.getAttribute('data-line'));
                this.switchSttTab(lineNumber);
            });
        });

        // 啟用 STT 視窗拖移功能
        this.enableSttWindowDragging();

        // Multiline button (identify by text content since it has no unique class)
        const allControlBtns = shadow.querySelectorAll('.control-btn');
        let multilineBtn = null;
        
        allControlBtns.forEach(btn => {
            if (btn.textContent.includes('多線')) {
                multilineBtn = btn;
            }
        });
        
        console.log('Multiline button found:', !!multilineBtn);
        
        if (multilineBtn) {
            multilineBtn.addEventListener('click', () => {
                console.log('⚡ 多線按鈕被點擊');
                this.toggleMultiline();
            });
        } else {
            console.error('❌ 找不到多線按鈕');
        }
        
        // Logout button - 直接登出
        const logoutBtn = shadow.querySelector('.logout-btn-bar');
        if (logoutBtn) {
            logoutBtn.addEventListener('click', () => this.logout());
        }

        // Force hangup ghost calls button
        const forceHangupGhostBtn = shadow.querySelector('#forceHangupGhostBtn');
        if (forceHangupGhostBtn) {
            forceHangupGhostBtn.addEventListener('click', () => this.clearGhostCalls());
        }
        
        // Modal buttons
        const dialModalBtn = shadow.querySelector('#dialModal .modal-btn.primary');
        if (dialModalBtn) {
            dialModalBtn.addEventListener('click', () => this.makeCall());
        }
        
        const dialModalCancelBtn = shadow.querySelector('#dialModal .modal-btn.secondary');
        if (dialModalCancelBtn) {
            dialModalCancelBtn.addEventListener('click', () => this.closeDialModal());
        }
        
        // Dial input on Enter key
        const dialInput = shadow.querySelector('#dialNumber');
        if (dialInput) {
            dialInput.addEventListener('keypress', (e) => {
                if (e.key === 'Enter') {
                    this.makeCall();
                }
            });
        }
        
        // Agent dropdown menu items
        const agentDropdownItems = shadow.querySelectorAll('#agentDropdown a');
        agentDropdownItems.forEach((item, index) => {
            const modes = ['manual-in', 'auto-in', 'aux'];
            if (modes[index]) {
                item.addEventListener('click', (e) => {
                    e.preventDefault();
                    this.setAgentMode(modes[index]);
                });
            }
        });

        // 移除登出下拉選單相關代碼 - 現在直接使用登出按鈕

        // Re-login agent button
        const loginAgentBtn = shadow.querySelector('#loginAgentBtn');
        if (loginAgentBtn) {
            loginAgentBtn.addEventListener('click', () => this.reloginAgent());
        }

        // UUI close button
        const uuiCloseBtn = shadow.querySelector('.uui-close-btn');
        if (uuiCloseBtn) {
            uuiCloseBtn.addEventListener('click', () => {
                console.log('✅ UUI 彈窗關閉按鈕被點擊');
                this.hideUuiPopup();
            });
        }

        // Transfer dropdown menu items
        const transferDropdownItems = shadow.querySelectorAll('#transferDropdown a');
        transferDropdownItems.forEach((item, index) => {
            const transferTypes = ['blind', 'attended', 'conference'];
            if (transferTypes[index]) {
                item.addEventListener('click', (e) => {
                    e.preventDefault();
                    this.transfer(transferTypes[index]);
                });
            }
        });

        // Transfer input modal buttons
        const transferInputExecuteBtn = shadow.querySelector('#transferInputModal .modal-btn.primary');
        if (transferInputExecuteBtn) {
            transferInputExecuteBtn.addEventListener('click', () => this.executeTransfer());
        }

        const transferInputCancelBtn = shadow.querySelector('#transferInputModal .modal-btn.secondary');
        if (transferInputCancelBtn) {
            transferInputCancelBtn.addEventListener('click', () => this.closeTransferInputModal());
        }

        // Transfer input on Enter key
        const transferInputField = shadow.querySelector('#transferInputNumber');
        if (transferInputField) {
            transferInputField.addEventListener('keypress', (e) => {
                if (e.key === 'Enter') {
                    this.executeTransfer();
                }
            });
        }

        // Confirm modal buttons
        const confirmExecuteBtn = shadow.querySelector('#confirmModal .modal-btn.primary');
        const confirmCancelBtn = shadow.querySelector('#confirmModal .modal-btn.secondary');
        
        console.log('Confirm modal buttons found:', {
            confirmExecuteBtn: !!confirmExecuteBtn,
            confirmCancelBtn: !!confirmCancelBtn
        });
        
        if (confirmExecuteBtn) {
            confirmExecuteBtn.addEventListener('click', () => {
                console.log('✅ 確定按鈕被點擊');
                this.confirmAction();
            });
        }

        if (confirmCancelBtn) {
            confirmCancelBtn.addEventListener('click', () => {
                console.log('✅ 取消按鈕被點擊');
                this.cancelAction();
            });
        }


        // Multiline dial modal buttons
        const multilineDialExecuteBtn = shadow.querySelector('#multilineDialModal .modal-btn.primary');
        if (multilineDialExecuteBtn) {
            multilineDialExecuteBtn.addEventListener('click', () => this.makeMultilineCall());
        }

        const multilineDialCancelBtn = shadow.querySelector('#multilineDialModal .modal-btn.secondary');
        if (multilineDialCancelBtn) {
            multilineDialCancelBtn.addEventListener('click', () => this.closeMultilineDialModal());
        }

        // Multiline dial input on Enter key
        const multilineDialInput = shadow.querySelector('#multilineDialNumber');
        if (multilineDialInput) {
            multilineDialInput.addEventListener('keypress', (e) => {
                if (e.key === 'Enter') {
                    this.makeMultilineCall();
                }
            });
        }

        // Add more event handlers as needed...
        console.log('✅ 事件處理器綁定完成');
    }
    
    // 前端功能使用追蹤
    trackFrontendUsage(functionName, details = '') {
        try {
            const userInfo = this.currentExtension ? `分機:${this.currentExtension} ${details}` : details;
            console.log(`📊 [FRONTEND_USAGE] ${functionName} - ${userInfo}`);
            
            // 發送追蹤數據到後端
            fetch(`${this.apiBaseUrl}/api/unified-phone/track-frontend-usage`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify({
                    functionName: functionName,
                    userInfo: userInfo,
                    timestamp: new Date().toISOString()
                })
            }).catch(error => {
                // 追蹤失敗不影響主要功能
                console.warn('前端使用追蹤失敗:', error);
            });
        } catch (error) {
            console.warn('前端使用追蹤異常:', error);
        }
    }

    initializeUI() {
        // Set initial UI state
        const loginContainer = this.shadowRoot.getElementById('loginContainer');
        const phoneInterface = this.shadowRoot.getElementById('phoneInterface');
        
        if (loginContainer) loginContainer.style.display = 'block';
        if (phoneInterface) phoneInterface.style.display = 'none';
    }
    
    // Core functionality methods
    async login() {
        // 追蹤前端功能使用
        this.trackFrontendUsage('login', '用戶開始登入');
        
        // 防彈跳檢查 - 避免重複點擊
        if (this.loginInProgress) {
            console.log('⚠️ 登入正在進行中，請勿重複點擊');
            return;
        }
        
        const extension = this.shadowRoot.getElementById('extension').value;
        const agentId = this.shadowRoot.getElementById('agentId').value;

        if (!extension || !agentId) {
            alert('請輸入分機號碼和Agent帳號');
            return;
        }
        
        // 設置登入進行中標記
        this.loginInProgress = true;
        const loginBtn = this.shadowRoot.getElementById('loginBtn');
        const originalBtnText = loginBtn ? loginBtn.textContent : '';
        if (loginBtn) {
            loginBtn.disabled = true;
            loginBtn.textContent = '登入中...';
        }

        try {
            // 0. 檢查重複登入
            console.log('0. 檢查是否已有重複登入...');
            const duplicateCheckResponse = await fetch(
                `${this.apiBaseUrl}/api/license-management/check-duplicate-login?userId=${encodeURIComponent(agentId)}&extension=${encodeURIComponent(extension)}`
            );
            
            if (duplicateCheckResponse.ok) {
                const duplicateResult = await duplicateCheckResponse.json();
                if (duplicateResult.hasDuplicate) {
                    const confirmMessage = `${duplicateResult.message}\n\n檢測到現有會話：\n${
                        duplicateResult.existingSessions.map(s => 
                            `• 登入時間: ${s.loginTime}\n  最後活動: ${s.lastHeartbeat}`
                        ).join('\n')
                    }\n\n是否要強制登入並登出現有會話？`;
                    
                    if (!confirm(confirmMessage)) {
                        console.log('❌ 用戶取消登入');
                        return;
                    }
                    console.log('⚠️ 用戶選擇強制登入，將清理現有會話');
                    
                    // 強制清理現有會話 - 先登出 Agent 再清理授權
                    await this.forceLogoutExistingSessions(agentId, extension);
                }
            } else {
                console.warn('⚠️ 無法檢查重複登入，繼續登入流程');
            }

            console.log('1. 正在申請授權...');
            const licenseResponse = await fetch(`${this.apiBaseUrl}/api/license/login`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ userId: agentId, extension: extension })
            });

            if (!licenseResponse.ok) {
                const errorText = await licenseResponse.text();
                throw new Error('授權失敗: ' + errorText);
            }

            const licenseResult = await licenseResponse.text();
            if (licenseResult.includes('成功') || licenseResult.includes('Login successful')) {
                const sessionMatch = licenseResult.match(/Session ID[:\s]*([^\s,]+)/);
                this.currentLicenseSessionId = sessionMatch ? sessionMatch[1] : 'temp_session_' + Date.now();
                
                const roleMatch = licenseResult.match(/Role[:\s]*([^\s,]+)/);
                this.userRole = roleMatch ? roleMatch[1] : 'staff';
            } else {
                throw new Error('授權失敗: ' + licenseResult);
            }
            
            console.log('✅ 授權成功, Session ID:', this.currentLicenseSessionId, '角色:', this.userRole);

            // Show/hide monitor button based on role
            const monitorButton = this.shadowRoot.getElementById('monitor-btn');
            if (this.userRole === 'staff') {
                console.log('使用者是 staff，隱藏監聽按鈕。');
                if (monitorButton) monitorButton.style.display = 'none';
            } else {
                console.log('使用者是 manager，顯示監聽按鈕。');
                if (monitorButton) monitorButton.style.display = 'inline-block';
            }

            console.log('2. 正在登入 CTI...');
            this.currentExtension = extension;
            this.currentAgentNumber = agentId;

            const ctiResponse = await fetch(`${this.apiBaseUrl}/api/unified-phone/login`, {
                method: 'POST'
            });
            const ctiResult = await ctiResponse.text();

            if (!(ctiResult.includes('成功') || ctiResult.includes('登入'))) {
                throw new Error('CTI登入失敗：' + ctiResult);
            }
            console.log('✅ CTI 登入成功');

            console.log('3. 正在登入 Agent...');
            const agentResponse = await fetch(`${this.apiBaseUrl}/api/agent/login`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    extension: this.currentExtension,
                    agentId: agentId
                })
            });
            const agentResult = await agentResponse.text();

            if (agentResult.includes('成功') || agentResult.includes('已登入')) {
                console.log('✅ Agent 登入成功');
                this.shadowRoot.getElementById('loginContainer').style.display = 'none';
                this.shadowRoot.getElementById('phoneInterface').style.display = 'block';
                this.isLoggedIn = true;
                this.agentLoggedIn = true;

                this.shadowRoot.getElementById('extensionInfo').textContent = `分機: ${this.currentExtension}`;
                this.shadowRoot.getElementById('agentStatusBar').textContent = `Agent: ${agentId} | 登入中...`;

                console.log('🚀 登入成功，開始建立SSE連接並刷新畫面...');
                this.connectToSseEvents();
                this.startHeartbeat();
                
                // 初始化按鈕狀態（登入時還沒有通話）
                this.hasActiveCall = false;
                this.updateButtonStates();
                
                // 延遲設置為 AUX 狀態，確保所有系統都已初始化
                setTimeout(async () => {
                    console.log('🔄 設置 Agent 狀態為 AUX...');
                    await this.setAgentMode('aux');
                    // 設置完成後再次更新狀態顯示
                    setTimeout(() => {
                        this.updateAgentStatusDisplay();
                    }, 500);
                }, 1500); // 增加延遲時間確保穩定

            } else {
                throw new Error('Agent登入失敗：' + agentResult);
            }
        } catch (error) {
            alert('登入過程中發生錯誤：' + error.message);
            console.error('登入錯誤:', error);
            await this.logout();
        } finally {
            // 清理登入狀態
            this.loginInProgress = false;
            if (loginBtn) {
                loginBtn.disabled = false;
                loginBtn.textContent = originalBtnText || '登入';
            }
        }
    }
    
    async logout() {
        try {
            console.log('1. 開始登出流程...');
            if (this.agentLoggedIn && this.currentAgentNumber) {
                await fetch(`${this.apiBaseUrl}/api/agent/logout`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({
                        extension: this.currentExtension
                    })
                });
                console.log('✅ Agent已登出');
            }

            this.stopAutoRefresh();
            this.stopHeartbeat();
            console.log('✅ SSE 連接和心跳已關閉');

            if (this.currentLicenseSessionId) {
                console.log('3. 正在釋放授權, Session ID:', this.currentLicenseSessionId);
                await fetch(`${this.apiBaseUrl}/api/license/logout`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ sessionId: this.currentLicenseSessionId })
                });
                console.log('✅ 授權已釋放');
                this.currentLicenseSessionId = null;
            }

        } catch (error) {
            console.error('登出過程中發生錯誤:', error);
        } finally {
            // ✅ 關閉 STT 文字紀錄視窗
            const sttModal = this.shadowRoot.getElementById('sttLogModal');
            if (sttModal && this.isSttModalOpen) {
                sttModal.style.display = 'none';
                this.isSttModalOpen = false;
                console.log('✅ STT 文字紀錄視窗已關閉');
            }

            // 清空 STT 訊息紀錄
            this.sttMessages = [];
            this.lineMessages = {
                1: [],
                2: [],
                3: []
            };
            console.log('✅ STT 訊息紀錄已清空');

            this.shadowRoot.getElementById('loginContainer').style.display = 'block';
            this.shadowRoot.getElementById('phoneInterface').style.display = 'none';
            this.isLoggedIn = false;
            this.agentLoggedIn = false;
            this.agentOnlyLoggedOut = false;
            this.currentAgentNumber = '';

            this.shadowRoot.getElementById('extensionInfo').textContent = '分機: --';
            this.shadowRoot.getElementById('agentStatusBar').textContent = 'Agent: 未登入';

            console.log('✅ 系統登出完成，介面已重置');
        }
    }
    
    async answer() {
        // 檢查是否有通話，沒有通話就不執行接聽
        if (!this.hasActiveCall) {
            console.log('🚫 沒有來電或進行中的通話，無法執行接聽操作');
            return;
        }
        
        this.trackFrontendUsage('answer', '接聽電話');
        
        try {
            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/answer?ext=${this.currentExtension}`, { method: 'POST' });
            const result = await response.text();
            
            // 接聽成功後，延遲獲取UUI資料
            setTimeout(() => {
                this.fetchAndDisplayUuiData(this.currentExtension);
            }, 1500);
        } catch (error) {
            alert('接聽失敗: ' + error.message);
        }
    }
    
    async hangup() {
        this.trackFrontendUsage('hangup', '掛斷電話');
        
        try {
            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/hangup?ext=${this.currentExtension}`, { method: 'POST' });
            const result = await response.text();
        } catch (error) {
            alert('掛斷失敗: ' + error.message);
        }
    }
    
    dial() {
        // 先關閉所有其他彈窗和下拉選單
        this.closeAllModalsAndDropdowns();
        
        const dialModal = this.shadowRoot.getElementById('dialModal');
        if (dialModal) {
            dialModal.style.display = 'block';
            const dialNumber = this.shadowRoot.getElementById('dialNumber');
            if (dialNumber) {
                dialNumber.focus();
            }
        }
    }
    
    closeDialModal() {
        const dialModal = this.shadowRoot.getElementById('dialModal');
        if (dialModal) {
            dialModal.style.display = 'none';
        }
    }
    
    async makeCall() {
        const number = this.shadowRoot.getElementById('dialNumber').value;
        if (number) {
            // 追蹤前端功能使用
            this.trackFrontendUsage('dial', `撥號:${number}`);
            
            try {
                const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/dial?ext=${this.currentExtension}&number=${number}`, { method: 'POST' });
                const result = await response.text();
                this.shadowRoot.getElementById('dialNumber').value = '';
                this.closeDialModal();
            } catch (error) {
                alert('撥號失敗: ' + error.message);
            }
        } else {
            alert('請輸入電話號碼');
        }
    }
    
    toggleTransfer() {
        // 檢查是否有通話，沒有通話就不開啟轉接選單
        if (!this.hasActiveCall) {
            console.log('🚫 沒有進行中的通話，無法使用轉接功能');
            return;
        }

        const dropdown = this.shadowRoot.getElementById('transferDropdown');
        const transferBtn = this.shadowRoot.querySelector('.control-btn.transfer');

        if (dropdown && transferBtn) {
            const isVisible = dropdown.style.display === 'block';

            if (!isVisible) {
                // 先關閉所有其他彈窗和下拉選單
                this.closeAllModalsAndDropdowns();

                // 計算按鈕位置，將下拉選單定位在按鈕下方
                const btnRect = transferBtn.getBoundingClientRect();
                dropdown.style.top = `${btnRect.bottom + 5}px`;
                dropdown.style.left = `${btnRect.left}px`;

                // 然後打開轉接下拉選單
                dropdown.style.display = 'block';
            } else {
                dropdown.style.display = 'none';
            }
        }
    }

    transfer(type) {
        // Show transfer input modal
        this.openTransferInputModal(type);
        
        // Close transfer dropdown
        const transferDropdown = this.shadowRoot.getElementById('transferDropdown');
        if (transferDropdown) {
            transferDropdown.style.display = 'none';
        }
    }

    openTransferInputModal(type) {
        // 先關閉所有其他彈窗和下拉選單
        this.closeAllModalsAndDropdowns();
        
        this.currentTransferType = type;
        let title = '';
        let description = '';
        
        switch(type) {
            case 'blind':
                title = '轉接';
                description = '輸入要盲轉的分機號碼';
                break;
            case 'attended':
                title = '諮詢';
                description = '輸入要轉接的分機號碼';
                break;
            case 'conference':
                title = '多方會議';
                description = '輸入第三方參與者號碼';
                break;
        }
        
        const modal = this.shadowRoot.getElementById('transferInputModal');
        const titleEl = this.shadowRoot.getElementById('transferInputTitle');
        const descEl = this.shadowRoot.getElementById('transferInputDescription');
        const inputEl = this.shadowRoot.getElementById('transferInputNumber');
        
        if (modal && titleEl && descEl && inputEl) {
            modal.style.display = 'block';
            titleEl.textContent = title;
            descEl.textContent = description;
            inputEl.value = '';
            inputEl.focus();
        }
    }

    closeTransferInputModal() {
        const modal = this.shadowRoot.getElementById('transferInputModal');
        if (modal) {
            modal.style.display = 'none';
        }
        // 不要在這裡清空 currentTransferType，因為可能需要用於第二步驟
        // this.currentTransferType = null;
    }

    async executeTransfer() {
        const target = this.shadowRoot.getElementById('transferInputNumber').value;
        if (!target) {
            alert('請輸入分機號碼');
            return;
        }

        let transferType = '';
        let apiEndpoint = '';
        
        try {
            switch(this.currentTransferType) {
                case 'blind': 
                    transferType = '轉接';
                    apiEndpoint = `${this.apiBaseUrl}/api/transfer/blind?extension=${this.currentExtension}&target=${target}`;
                    break;
                    
                case 'attended': 
                    transferType = '開始諮詢';
                    apiEndpoint = `${this.apiBaseUrl}/api/transfer/attended/start?extension=${this.currentExtension}&target=${target}`;
                    break;
                    
                case 'conference': 
                    transferType = '多方會議';
                    apiEndpoint = `${this.apiBaseUrl}/api/conference/start?host=${this.currentExtension}&invited=${target}`;
                    break;
                    
                default:
                    alert('未知的轉接類型: ' + this.currentTransferType);
                    return;
            }
            
            const response = await fetch(apiEndpoint, { method: 'POST' });
            const result = await response.text();
            console.log(`${transferType}結果:`, result);
            
            this.closeTransferInputModal();
            
            // 只有沒有活躍通話時不跳確認彈窗
            if (result.includes('沒有活躍的通話') || result.includes('沒有活躍的通話可以轉接') || result.includes('沒有找到處於連接狀態的通話連線')) {
                return;
            }
            
            // 對於諮詢和多方會議，需要第二步驟確認
            console.log('檢查第二步驟:', { currentTransferType: this.currentTransferType });
            
            if (this.currentTransferType === 'attended') {
                console.log('⏰ 2秒後顯示諮詢確認選項');
                setTimeout(() => {
                    this.showAttendedTransferOptions();
                }, 2000);
            } else if (this.currentTransferType === 'conference') {
                console.log('⏰ 2秒後顯示多方會議確認選項');
                setTimeout(() => {
                    this.showConferenceOptions();
                }, 2000);
            }
            
        } catch (error) {
            console.error('轉接失敗:', error);
            alert(`${this.currentTransferType}轉接失敗: ` + error.message);
        }
    }

    showAttendedTransferOptions() {
        this.openConfirmModal('attended', '諮詢確認', '目標分機是否已接聽？確定=完成轉接，取消=取消轉接');
    }

    showConferenceOptions() {
        this.openConfirmModal('conference', '多方會議確認', '第三方是否已接聽？確定=建立會議，取消=取消會議');
    }

    openConfirmModal(type, title, description) {
        this.currentConfirmType = type;
        
        const modal = this.shadowRoot.getElementById('confirmModal');
        const titleEl = this.shadowRoot.getElementById('confirmTitle');
        const descEl = this.shadowRoot.getElementById('confirmDescription');
        
        console.log('openConfirmModal:', { type, title, description });
        console.log('modal found:', !!modal, 'titleEl found:', !!titleEl, 'descEl found:', !!descEl);
        
        if (modal && titleEl && descEl) {
            modal.style.display = 'block';
            titleEl.textContent = title;
            descEl.textContent = description;
            console.log('✅ 確認彈窗已顯示');
        } else {
            console.error('❌ 確認彈窗元素不存在');
        }
    }

    closeConfirmModal() {
        const modal = this.shadowRoot.getElementById('confirmModal');
        if (modal) {
            modal.style.display = 'none';
        }
        this.currentConfirmType = null;
    }

    async confirmAction() {
        console.log('confirmAction called, type:', this.currentConfirmType);
        if (this.currentConfirmType === 'attended') {
            await this.completeAttendedTransfer();
        } else if (this.currentConfirmType === 'conference') {
            await this.establishConference();
        }
        this.closeConfirmModal();
        // 清空轉接類型，因為整個流程已完成
        this.currentTransferType = null;
    }

    async cancelAction() {
        console.log('cancelAction called, type:', this.currentConfirmType);
        if (this.currentConfirmType === 'attended') {
            await this.cancelAttendedTransfer();
        } else if (this.currentConfirmType === 'conference') {
            await this.cancelConference();
        }
        this.closeConfirmModal();
        // 清空轉接類型，因為整個流程已完成
        this.currentTransferType = null;
    }

    // 完成諮詢
    async completeAttendedTransfer() {
        try {
            console.log('完成諮詢...');
            const response = await fetch(`${this.apiBaseUrl}/api/transfer/attended/complete-by-extension?extension=${this.currentExtension}`, { method: 'POST' });
            const result = await response.text();
            console.log('完成轉接結果:', result);
        } catch (error) {
            console.error('完成轉接失敗:', error);
            alert('完成轉接失敗: ' + error.message);
        }
    }

    // 取消諮詢
    async cancelAttendedTransfer() {
        try {
            console.log('取消諮詢...');
            const response = await fetch(`${this.apiBaseUrl}/api/transfer/attended/cancel?extension=${this.currentExtension}`, { method: 'POST' });
            const result = await response.text();
            console.log('取消轉接結果:', result);
        } catch (error) {
            console.error('取消轉接失敗:', error);
            alert('取消轉接失敗: ' + error.message);
        }
    }

    // 建立多方會議
    async establishConference() {
        try {
            console.log('建立多方會議...');
            const response = await fetch(`${this.apiBaseUrl}/api/conference/establish?host=${this.currentExtension}`, { method: 'POST' });
            const result = await response.text();
            console.log('建立會議結果:', result);
        } catch (error) {
            console.error('建立會議失敗:', error);
            alert('建立會議失敗: ' + error.message);
        }
    }

    // 取消多方會議
    async cancelConference() {
        try {
            console.log('取消多方會議...');
            const response = await fetch(`${this.apiBaseUrl}/api/conference/cancel?host=${this.currentExtension}`, { method: 'POST' });
            const result = await response.text();
            console.log('取消會議結果:', result);
        } catch (error) {
            console.error('取消會議失敗:', error);
            alert('取消會議失敗: ' + error.message);
        }
    }
    
    toggleAgentDropdown() {
        const dropdown = this.shadowRoot.getElementById('agentDropdown');
        const agentBtn = this.shadowRoot.getElementById('agentBtn');

        if (dropdown && agentBtn) {
            const isVisible = dropdown.style.display === 'block';

            if (!isVisible) {
                // 先關閉所有其他彈窗和下拉選單
                this.closeAllModalsAndDropdowns();

                // 計算按鈕位置，將下拉選單定位在按鈕下方
                const btnRect = agentBtn.getBoundingClientRect();
                dropdown.style.top = `${btnRect.bottom + 5}px`;
                dropdown.style.left = `${btnRect.left}px`;

                // 然後打開Agent下拉選單
                dropdown.style.display = 'block';
            } else {
                dropdown.style.display = 'none';
            }
        }
    }
    
    // toggleLogoutDropdown 函數已移除 - 現在直接使用登出按鈕
    
    async setAgentMode(mode) {
        if (this.agentLoggedIn) {
            let modeText = '';
            let apiEndpoint = '';
            
            let requestBody = {
                extension: this.currentExtension
            };
            
            switch(mode) {
                case 'manual-in':
                    modeText = 'Manual-in';
                    apiEndpoint = `${this.apiBaseUrl}/api/agent/manual-in`;
                    break;
                case 'auto-in':
                    modeText = 'Auto-in';
                    apiEndpoint = `${this.apiBaseUrl}/api/agent/auto-in`;
                    break;
                case 'aux':
                    modeText = 'AUX';
                    apiEndpoint = `${this.apiBaseUrl}/api/agent/aux`;
                    break;
                default:
                    alert('未知的Agent模式: ' + mode);
                    return;
            }
            
            try {
                const response = await fetch(apiEndpoint, {
                    method: 'POST',
                    headers: {
                        'Content-Type': 'application/json'
                    },
                    body: JSON.stringify(requestBody)
                });
                const result = await response.text();
                
                if (result.includes('成功') || result.includes('設定為')) {
                    this.updateAgentStatusText(modeText);
                    
                    // Close agent dropdown
                    const agentDropdown = this.shadowRoot.getElementById('agentDropdown');
                    if (agentDropdown) {
                        agentDropdown.style.display = 'none';
                    }
                }
            } catch (error) {
                alert('設定Agent模式失敗: ' + error.message);
            }
        }
    }
    
    toggleMonitor() {
        const monitorWindow = this.shadowRoot.getElementById('monitorWindow');
        
        console.log('Monitor toggle clicked', { monitorWindow: !!monitorWindow });
        
        if (monitorWindow) {
            const isVisible = monitorWindow.style.display === 'block';
            
            if (!isVisible) {
                // 先關閉所有其他彈窗和下拉選單
                this.closeAllModalsAndDropdowns();
                // 然後打開監聽視窗
                monitorWindow.style.display = 'block';
                // 確保監聽面板在 Shadow DOM 中有正確的層級和位置
                monitorWindow.style.zIndex = '10001'; // 比 avaya-phone 的 z-index: 10000 還高
                monitorWindow.style.position = 'fixed';
                monitorWindow.style.top = '80px'; // 與多線面板對齊
                monitorWindow.style.left = '50%';
                monitorWindow.style.transform = 'translateX(-50%)';
                console.log('✅ 監聽視窗已開啟');
                this.refreshMonitorList();
            } else {
                monitorWindow.style.display = 'none';
                console.log('✅ 監聽視窗已關閉');
            }
        } else {
            console.error('❌ 找不到監聽視窗元素');
        }
    }
    
    toggleMultiline() {
        const panel = this.shadowRoot.getElementById('multilinePanel');
        
        console.log('Multiline toggle clicked', { panel: !!panel });
        
        if (panel) {
            const isVisible = panel.style.display === 'block';
            
            if (!isVisible) {
                // 先關閉所有其他彈窗和下拉選單
                this.closeAllModalsAndDropdowns();
                // 然後打開多線面板
                panel.style.display = 'block';
                // 確保面板在 Shadow DOM 中有正確的層級和樣式
                panel.style.zIndex = '10001'; // 比 avaya-phone 的 z-index: 10000 還高
                panel.style.position = 'fixed';
                panel.style.top = '80px';
                panel.style.left = '50%';
                panel.style.transform = 'translateX(-50%)';
                panel.style.width = '90%';
                panel.style.maxWidth = '1000px';
                panel.style.background = 'white';
                panel.style.borderRadius = '10px';
                panel.style.boxShadow = '0 4px 20px rgba(0,0,0,0.3)';
                panel.style.pointerEvents = 'auto';
                
                // 確保內容區域也可見
                const linesList = this.shadowRoot.getElementById('linesList');
                if (linesList) {
                    linesList.style.minHeight = '600px';
                    linesList.style.background = '#f8f9fa';
                    linesList.style.padding = '20px';
                }
                
                console.log('✅ 多線面板已開啟', { 
                    display: panel.style.display, 
                    zIndex: panel.style.zIndex,
                    position: panel.style.position,
                    top: panel.style.top,
                    left: panel.style.left
                });
                this.refreshLines();
            } else {
                panel.style.display = 'none';
                console.log('✅ 多線面板已關閉');
            }
        } else {
            console.error('❌ 找不到多線面板元素');
        }
    }

    async refreshMonitorList() {
        // 防抖機制，避免頻繁刷新
        if (this.monitorListTimeout) {
            clearTimeout(this.monitorListTimeout);
        }
        
        this.monitorListTimeout = setTimeout(async () => {
            const extensionListElement = this.shadowRoot.getElementById('extensionList');
            // 防禦性檢查：如果找不到監聽列表元素，就停止執行
            if (!extensionListElement) {
                console.warn('監聽列表元素(extensionList)不存在，停止刷新。');
                return;
            }

            try {
                console.log('🔄 刷新監聽列表...');
                console.log('[Monitor Debug] currentAgentNumber:', this.currentAgentNumber);
                console.log('[Monitor Debug] currentExtension:', this.currentExtension);
                console.log('[Monitor Debug] userRole:', this.userRole);
                
                console.log('✅ 監聽列表刷新完成，更新列表...');
                const htmlContent = await this.parseMonitoringExtensions();
                console.log('[Monitor Debug] 生成的 HTML 內容:', htmlContent);
                extensionListElement.innerHTML = htmlContent;
                
            } catch (error) {
                console.error('❌ 刷新監聽列表失敗:', error);
                if (extensionListElement) {
                    extensionListElement.innerHTML = this.getDefaultMonitorList();
                }
            } finally {
                this.monitorListTimeout = null;
            }
        }, 300); // 300ms 防抖延遲
    }

    // 獲取用戶可監聽的分機列表
    async getUserMonitorPermissions() {
        try {
            const apiUrl = `/api/monitor/permissions?supervisorId=${this.currentAgentNumber}`;
            console.log('[Monitor Debug] 請求監聽權限 API:', apiUrl);
            
            const response = await fetch(apiUrl, { method: 'POST' });
            console.log('[Monitor Debug] API 響應狀態:', response.status);
            
            const permissions = await response.json();
            console.log('[Monitor Debug] API 返回的權限數據:', permissions);
            
            return permissions;
        } catch (error) {
            console.error('獲取監聽權限失敗:', error);
            return [];
        }
    }

    async parseMonitoringExtensions(statusResult) {
        console.log('[Monitor Debug] 使用專用監聽 API 獲取狀態...');
        
        try {
            // 使用專用的監聽 API
            const apiUrl = `/api/monitor/extensions-status?supervisorId=${this.currentAgentNumber}`;
            console.log('[Monitor Debug] 請求監聽專用 API:', apiUrl);
            
            const response = await fetch(apiUrl, { method: 'POST' });
            const monitorData = await response.json();
            
            console.log('[Monitor Debug] 監聽 API 響應:', monitorData);
            
            if (!monitorData.success) {
                console.error('[Monitor Debug] 監聽 API 錯誤:', monitorData.message);
                return '<li class="extension-item"><span>❌ 獲取監聽狀態失敗</span></li>';
            }
            
            const extensionsInCall = monitorData.extensionsInCall || [];
            
            if (extensionsInCall.length === 0) {
                console.log('[Monitor Debug] 沒有進行中的通話可監聽');
                return '<li class="extension-item"><span>📵 目前沒有進行中的通話可監聽</span></li>';
            }
            
            // 生成 HTML
            let html = '';
            for (const extInfo of extensionsInCall) {
                const ext = extInfo.extension;
                const statusText = extInfo.status; // 例如 "通話中 ↔ 1001"
                const statusClass = extInfo.statusClass;
                console.log(`📊 分機 ${ext} 監聽狀態: ${statusText}`);
                
                let displayStatus = statusText;
                // *** 新增的解析邏輯 ***
                if (statusText && statusText.includes('↔')) {
                    const parts = statusText.split('↔');
                    const statusPart = parts[0].trim();
                    const remoteParty = parts[1].trim();
                    displayStatus = `${statusPart} <span style="color: #007bff; font-weight: bold;">↔ ${remoteParty}</span>`;
                }
                
                html += `
                    <li class="extension-item ${statusClass}">
                        <span>📞 分機 ${ext} - ${displayStatus}</span>
                        <div class="extension-actions">
                            <button class="action-btn monitor-btn" data-ext="${ext}">監聽</button>
                            <button class="action-btn intrude-btn" data-ext="${ext}">闖入</button>
                        </div>
                    </li>
                `;
            }
            
            return html;
            
        } catch (error) {
            console.error('[Monitor Debug] 監聽 API 請求失敗:', error);
            return '<li class="extension-item"><span>❌ 獲取監聽狀態失敗</span></li>';
        }
    }

    getDefaultMonitorList() {
        return '<li class="extension-item"><span>📵 目前沒有進行中的通話可監聽</span></li>';
    }
    
    /**
     * 開始監聽指定分機
     */
    async startMonitoring(targetExtension, buttonElement) {
        try {
            // 防抖動：檢查是否已在處理中
            if (this.isProcessingMonitor) {
                console.log('⚠️ 監聽操作正在處理中，跳過重複請求');
                return;
            }
            
            this.isProcessingMonitor = true;
            console.log(`🔍 開始監聽分機 ${targetExtension}...`);
            
            // 調用監聽 API
            const response = await fetch(`${this.apiBaseUrl}/api/monitor/start?supervisorExtension=${this.currentExtension}&targetExtension=${targetExtension}`, {
                method: 'POST'
            });
            
            const result = await response.text();
            console.log('監聽結果:', result);
            
            // 移除彈窗，直接處理結果
            
            // 監聽成功，但不替換按鈕
            if (response.ok && (result.includes('監聽已開始') || result.includes('成功'))) {
                console.log(`✅ 監聽已啟動: ${targetExtension}`);
                this.currentMonitorTarget = targetExtension;
            }
            
        } catch (error) {
            console.error('啟動監聽失敗:', error);
            // 下面這行可以刪除，因為 alert 已經顯示了錯誤訊息
            // this.showMessage('啟動監聽失敗: ' + error.message, 'error');
            alert('啟動監聽失敗: ' + error.message); // 保留 alert
        } finally {
            // 重置處理狀態
            this.isProcessingMonitor = false;
        }
    }
    
    /**
     * 開始闖入指定分機的通話
     */
    async startBargeIn(targetExtension, buttonElement) {
        try {
            // 防抖動：檢查是否已在處理中
            if (this.isProcessingBarge) {
                console.log('⚠️ 闖入操作正在處理中，跳過重複請求');
                return;
            }
            
            this.isProcessingBarge = true;
            console.log(`🔊 開始闖入分機 ${targetExtension} 的通話...`);
            
            // 調用闖入 API
            const response = await fetch(`${this.apiBaseUrl}/api/monitor/barge-in?supervisorExtension=${this.currentExtension}&targetExtension=${targetExtension}`, {
                method: 'POST'
            });
            
            const result = await response.text();
            console.log('闖入結果:', result);
            
            // 移除彈窗，直接處理結果
            
            // 闖入成功，但不替換按鈕
            if (response.ok && (result.includes('闖入已開始') || result.includes('成功'))) {
                console.log(`✅ 闖入已啟動: ${targetExtension}`);
                this.currentMonitorTarget = targetExtension;
            }
            
        } catch (error) {
            console.error('啟動闖入失敗:', error);
            // 下面這行可以刪除
            // this.showMessage('啟動闖入失敗: ' + error.message, 'error');
            alert('啟動闖入失敗: ' + error.message); // 保留 alert
        } finally {
            // 重置處理狀態
            this.isProcessingBarge = false;
        }
    }
    
    
    
    
    /**
     * 掛斷所有監聽
     */
    async stopAllMonitoring() {
        try {
            // 防抖動：檢查是否已在處理停止操作
            if (this.isProcessingStopAll) {
                console.log('⚠️ 掛斷操作正在處理中，跳過重複請求');
                return;
            }
            
            this.isProcessingStopAll = true;
            console.log('🔇 開始掛斷所有監聽...');
            
            // 調用停止監聽 API
            const response = await fetch(`${this.apiBaseUrl}/api/monitor/stop?supervisorExtension=${this.currentExtension}`, {
                method: 'POST'
            });
            
            const result = await response.text();
            console.log('掛斷結果:', result);
            
            // 移除彈窗，直接刷新監聽列表
            this.refreshMonitorList();
            
        } catch (error) {
            console.error('掛斷監聽失敗:', error);
            alert('掛斷監聽失敗: ' + error.message);
        } finally {
            // 重置處理狀態
            this.isProcessingStopAll = false;
        }
    }

    async refreshLines() {
        // 防抖機制：如果200毫秒內有重複調用，取消前一個調用
        if (this.refreshLinesTimeout) {
            clearTimeout(this.refreshLinesTimeout);
        }
        
        this.refreshLinesTimeout = setTimeout(async () => {
            try {
                console.log('🔄 刷新線路狀態...');
                
                // 使用共享的線路狀態獲取機制
                const serverResult = await this.getServerLines();
                
                console.log('📋 Server線路狀態:', serverResult);
                
                // 解析Server狀態並直接更新顯示線路（無閃爍）
                const linesList = this.shadowRoot.getElementById('linesList');
                if (linesList) {
                    // 重新生成 HTML 前重置事件綁定標記，確保新按鈕能正確綁定事件
                    console.log('🔄 重置多線事件綁定標記，準備重新綁定');
                    this.multilineEventsBound = false;
                    linesList.innerHTML = this.parseServerLinesToDisplay(serverResult);
                    // 綁定多線控制事件
                    this.bindMultilineControlEvents();
                }
                
                // 同時更新主線條狀態按鈕樣式
                this.updateMainLineButtonStatus(serverResult);
                
                // 檢查是否有通話，沒有通話則自動隱藏 UUI 彈窗
                this.checkAndHideUuiPopupIfNoCall(serverResult);
                
            } catch (error) {
                console.error('❌ 刷新線路失敗:', error);
                const linesList = this.shadowRoot.getElementById('linesList');
                if (linesList) {
                    linesList.innerHTML = `
                        <div style="text-align: center; padding: 40px; color: #dc3545;">
                            ❌ 載入失敗: ${error.message}
                        </div>
                    `;
                }
            } finally {
                this.refreshLinesTimeout = null;
            }
        }, 200); // 200毫秒防抖延遲
    }

    // 更新主線條按鈕狀態（合併 checkIncomingCallsStatus 的功能）
    updateMainLineButtonStatus(serverResult) {
        try {
            // 使用完全相同的邏輯解析L1線路狀態
            let l1Status = 'idle';  // 預設空閒
            const lines = serverResult.split('\n');
            
            for (let line of lines) {
                // 完全照多線面板的正則表達式和邏輯
                const connectionMatch = line.match(/連線\s+(\d+)(?:\s*\[LineID:\s*([^\]]+)\])?\s*:\s*(.*)/);
                if (connectionMatch) {
                    const connectionNum = parseInt(connectionMatch[1]);
                    const lineId = connectionMatch[2];
                    const connectionInfo = connectionMatch[3];
                    
                    // 判斷是否為L1線路
                    let isL1Line = false;
                    if (!lineId && connectionNum === 1) {
                        isL1Line = true;  // 傳統判斷: 第一個連線且無LineID
                    } else if (lineId && lineId.includes('_L1')) {
                        isL1Line = true;  // 明確標示為L1的線路
                    }
                    
                    if (isL1Line) {
                        // 完全照多線面板的狀態判斷邏輯
                        if (connectionInfo.includes('🟢') && connectionInfo.includes('通話中')) {
                            l1Status = 'active';
                        } else if (connectionInfo.includes('🔔') && connectionInfo.includes('響鈴中')) {
                            l1Status = 'ringing';
                        } else if (connectionInfo.includes('🟠') && connectionInfo.includes('[HELD]')) {
                            l1Status = 'hold';
                        }
                        break; // 找到L1就跳出
                    }
                }
            }
            
            // 根據L1狀態設定對應的class
            const answerBtn = this.shadowRoot.querySelector('.control-btn.answer');
            if (answerBtn) {
                answerBtn.className = answerBtn.className.replace(/\s*line-\w+/g, '');
                answerBtn.classList.add('line-' + l1Status);
            }
            
            console.log(`[主線條狀態] L1線路狀態: ${l1Status}`);
            
        } catch (error) {
            console.error('主線條狀態檢測失敗:', error);
        }
    }

    async getServerLines() {
        const now = Date.now();
        
        // 如果快取有效（500毫秒內），直接返回快取結果
        if (this.serverLinesCache && (now - this.serverLinesCacheTime) < 500) {
            console.log('📋 使用快取的Server線路狀態');
            return this.serverLinesCache;
        }
        
        // 防止並發調用
        if ((now - this.lastServerLinesCall) < 100) {
            console.log('📋 跳過重複的Server線路狀態請求');
            return this.serverLinesCache || '';
        }
        
        this.lastServerLinesCall = now;
        const timestamp = now;
        
        try {
            const serverResponse = await fetch(`${this.apiBaseUrl}/api/unified-phone/server-lines?ext=${this.currentExtension}&_t=${timestamp}`, { method: 'POST' });
            const serverResult = await serverResponse.text();
            
            // 更新快取
            this.serverLinesCache = serverResult;
            this.serverLinesCacheTime = now;
            
            return serverResult;
            
        } catch (error) {
            console.error('❌ Server線路狀態取得失敗:', error);
            throw error;
        }
    }

    parseServerLinesToDisplay(serverResult) {
        const maxLines = 3; // 分機實際支持3條線路
        let html = '';
        
        // 創建固定的線路陣列 L1, L2, L3
        const lineSlots = Array(maxLines).fill(null);
        
        // 解析Server回傳的連線資訊，並根據線路ID分配到正確位置
        const lines = serverResult.split('\n');
        
        for (let line of lines) {
            // 解析連線狀態：連線 1 [LineID: {extension}_L2]: 🟢 通話中 (ACTIVE) [通話方數: 3] 🟠 [HELD] ↔ 1424
            const connectionMatch = line.match(/連線\s+(\d+)(?:\s*\[LineID:\s*([^\]]+)\])?\s*:\s*(.*)/);
            if (connectionMatch) {
                const connectionNum = parseInt(connectionMatch[1]);
                const lineId = connectionMatch[2]; // 實際線路ID，如 "{extension}_L2"
                const connectionInfo = connectionMatch[3];
                
                let status = 'idle';
                let statusText = '空閒';
                let remoteParty = '';
                let isHeld = false;
                
                // 檢查各種狀態
                if (connectionInfo.includes('🟢') && connectionInfo.includes('通話中')) {
                    status = 'active';
                    statusText = '通話中';
                } else if (connectionInfo.includes('🔔') && connectionInfo.includes('響鈴中')) {
                    status = 'ringing';
                    statusText = '來電響鈴';
                }
                
                // 檢查是否被Hold
                if (connectionInfo.includes('🟠') && connectionInfo.includes('[HELD]')) {
                    isHeld = true;
                    status = 'hold';
                    statusText = '等待中 (Hold)';
                }
                
                // 提取對方號碼 - 支援內部分機號和外部電話號碼
                const remoteMatch = connectionInfo.match(/↔\s*([+\d\-\(\)\s]+)/);
                if (remoteMatch) {
                    remoteParty = remoteMatch[1].trim();
                }
                
                // 根據線路ID分配到正確的位置
                if (status !== 'idle') {
                    let slotIndex = -1;
                    
                    if (lineId) {
                        // 首先嘗試解析線路ID，例如 "{extension}_L2" -> L2 -> 位置1 (index 1)
                        const lineMatch = lineId.match(/_L(\d+)$/);
                        if (lineMatch) {
                            const lineNumber = parseInt(lineMatch[1]);
                            const proposedIndex = lineNumber - 1; // L1->0, L2->1, L3->2
                            
                            // 如果線路號在合理範圍內且該位置還空著，則使用該位置
                            if (proposedIndex >= 0 && proposedIndex < maxLines && !lineSlots[proposedIndex]) {
                                slotIndex = proposedIndex;
                            }
                        }
                    }
                    
                    // 如果無法根據線路ID分配位置，則使用第一個可用位置
                    if (slotIndex === -1) {
                        for (let i = 0; i < maxLines; i++) {
                            if (!lineSlots[i]) {
                                slotIndex = i;
                                break;
                            }
                        }
                    }
                    
                    // 分配到找到的位置
                    if (slotIndex >= 0 && slotIndex < maxLines) {
                        lineSlots[slotIndex] = {
                            status,
                            statusText,
                            remoteParty,
                            isHeld,
                            lineId: lineId || `auto_${slotIndex + 1}`
                        };
                    }
                }
            }
        }
        
        console.log('🔍 解析出的線路分配:', lineSlots);
        console.log('📝 原始Server回應:', serverResult);
        
        // 為每個線路位置生成顯示
        for (let i = 0; i < maxLines; i++) {
            const lineNum = i + 1; // L1, L2, L3
            const lineData = lineSlots[i];
            
            if (lineData) {
                // 有活動通話的線路
                html += `
                    <div class="line-item" style="border-color: ${lineData.isHeld ? '#fd7e14' : '#007bff'}; background: ${lineData.isHeld ? '#fff8f0' : '#f8f9ff'};">
                        <div class="line-icon ${lineData.status}">L${lineNum}</div>
                        <div class="line-info">
                            <div class="line-number">線路 ${lineNum}</div>
                            <div class="line-status">${lineData.statusText}${lineData.remoteParty ? ' - ' + lineData.remoteParty : ''}</div>
                        </div>
                        <div class="line-actions">
                            ${this.getServerLineActionButtons(lineNum, lineData.status, lineData.isHeld, lineData.lineId)}
                        </div>
                    </div>
                `;
            } else {
                // 空閒線路
                html += `
                    <div class="line-item">
                        <div class="line-icon idle">L${lineNum}</div>
                        <div class="line-info">
                            <div class="line-number">線路 ${lineNum}</div>
                            <div class="line-status">空閒</div>
                        </div>
                        <div class="line-actions">
                            <button class="line-btn dial-btn" data-line="${lineNum}" style="background: #20c997; color: white;">撥號</button>
                        </div>
                    </div>
                `;
            }
        }
        
        return html || `
            <div style="text-align: center; padding: 40px; color: #666;">
                📞 所有線路空閒
            </div>
        `;
    }

    getServerLineActionButtons(lineNum, status, isHeld, lineId) {
        switch (status) {
            case 'ringing':
                return `
                    <button class="line-btn answer-btn" data-line-id="${lineId || ''}">接聽</button>
                    <button class="line-btn hangup-btn hangup" data-line-id="${lineId || ''}">掛斷</button>
                `;
            case 'active':
                return `
                    <button class="line-btn hold-btn hold" data-line-id="${lineId || ''}">Hold</button>
                    <button class="line-btn hangup-btn hangup" data-line-id="${lineId || ''}">掛斷</button>
                `;
            case 'hold':
                return `
                    <button class="line-btn unhold-btn unhold" data-line-id="${lineId || ''}">取消Hold</button>
                    <button class="line-btn hangup-btn hangup" data-line-id="${lineId || ''}">掛斷</button>
                `;
            default:
                return `<button class="line-btn dial-btn" data-line="${lineNum}" style="background: #20c997; color: white;">撥號</button>`;
        }
    }





    // 綁定多線控制事件
    bindMultilineControlEvents() {
        // 防止重複綁定
        if (this.multilineEventsBound) {
            console.log('⚠️ 多線事件已綁定，跳過重複綁定');
            return;
        }
        console.log('🔗 開始綁定多線控制事件...');
        this.multilineEventsBound = true;
        // 綁定撥號按鈕事件
        const dialBtns = this.shadowRoot.querySelectorAll('.line-btn.dial-btn');
        dialBtns.forEach(btn => {
            btn.addEventListener('click', (e) => {
                const lineNum = e.target.getAttribute('data-line');
                if (lineNum) {
                    this.dialOnLine(lineNum);
                }
            });
        });

        // 綁定接聽按鈕事件
        const answerBtns = this.shadowRoot.querySelectorAll('.line-btn.answer-btn');
        answerBtns.forEach(btn => {
            btn.addEventListener('click', (e) => {
                this.multilineAnswer();
            });
        });

        // 綁定掛斷按鈕事件
        const hangupBtns = this.shadowRoot.querySelectorAll('.line-btn.hangup-btn, .line-btn.hangup');
        hangupBtns.forEach(btn => {
            btn.addEventListener('click', (e) => {
                const lineId = e.target.getAttribute('data-line-id');
                if (lineId) {
                    this.multilineHangup(lineId);
                }
            });
        });

        // 綁定Hold按鈕事件
        const holdBtns = this.shadowRoot.querySelectorAll('.line-btn.hold-btn, .line-btn.hold');
        holdBtns.forEach(btn => {
            btn.addEventListener('click', (e) => {
                const lineId = e.target.getAttribute('data-line-id');
                if (lineId) {
                    this.multilineHold(lineId);
                }
            });
        });

        // 綁定取消Hold按鈕事件
        const unholdBtns = this.shadowRoot.querySelectorAll('.line-btn.unhold-btn, .line-btn.unhold');
        unholdBtns.forEach(btn => {
            btn.addEventListener('click', (e) => {
                const lineId = e.target.getAttribute('data-line-id');
                if (lineId) {
                    this.multilineUnhold(lineId);
                }
            });
        });
        
        // 監聽面板按鈕事件委派 - 處理動態生成的按鈕（只綁定一次）
        const monitorWindow = this.shadowRoot.getElementById('monitorWindow');
        if (monitorWindow && !this.monitorWindowEventsBound) {
            monitorWindow.addEventListener('click', (e) => {
                e.preventDefault();
                e.stopPropagation();
                
                const target = e.target;
                const extension = target.getAttribute('data-ext');
                
                if (target.classList.contains('monitor-btn')) {
                    console.log('🔍 監聽按鈕被點擊，分機:', extension);
                    this.startMonitoring(extension, target);
                } else if (target.classList.contains('intrude-btn')) {
                    console.log('🔊 闖入按鈕被點擊，分機:', extension);
                    this.startBargeIn(extension, target);
                } else if (target.id === 'stopAllMonitoringBtn') {
                    console.log('🔇 掛斷所有監聽按鈕被點擊');
                    this.stopAllMonitoring();
                }
            });
            this.monitorWindowEventsBound = true;
        }

        console.log('✅ 多線控制事件已綁定', {
            dialBtns: dialBtns.length,
            answerBtns: answerBtns.length,
            hangupBtns: hangupBtns.length,
            holdBtns: holdBtns.length,
            unholdBtns: unholdBtns.length
        });
    }

    // 統一關閉所有彈窗和下拉選單的方法
    closeAllModalsAndDropdowns() {
        // 關閉所有模態框 (不包括 STT 視窗,因為它是獨立面板)
        const modals = [
            'dialModal',
            'transferInputModal',
            'confirmModal',
            'multilineDialModal'
        ];

        modals.forEach(modalId => {
            const modal = this.shadowRoot.getElementById(modalId);
            if (modal) {
                modal.style.display = 'none';
            }
        });
        
        // 關閉所有下拉選單
        const dropdowns = [
            'agentDropdown',
            'transferDropdown'
        ];
        
        dropdowns.forEach(dropdownId => {
            const dropdown = this.shadowRoot.getElementById(dropdownId);
            if (dropdown) {
                dropdown.style.display = 'none';
                dropdown.classList.remove('show');
            }
        });
        
        // 關閉監聽視窗
        const monitorWindow = this.shadowRoot.getElementById('monitorWindow');
        if (monitorWindow) {
            monitorWindow.style.display = 'none';
        }
        
        // 關閉多線面板
        const multilinePanel = this.shadowRoot.getElementById('multilinePanel');
        if (multilinePanel) {
            multilinePanel.style.display = 'none';
        }
        
        console.log('🔄 已關閉所有彈窗和下拉選單');
    }

    // 線路操作函數
    dialOnLine(lineNum) {
        this.openMultilineDialModal(lineNum);
    }

    async dialOnNewLine() {
        const number = prompt('撥號到:');
        if (number) {
            try {
                const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/dial?ext=${this.currentExtension}&number=${number}`, { 
                    method: 'GET'
                });
                const result = await response.text();
                console.log('✅ 新線路撥號結果:', result);
                
                // 刷新線路狀態
                setTimeout(() => this.refreshLines(), 1000);
            } catch (error) {
                console.error('❌ 新線路撥號失敗:', error);
                alert('撥號失敗: ' + error.message);
            }
        }
    }

    // 多線撥號相關變數和函數
    openMultilineDialModal(lineNum) {
        // 先關閉所有其他彈窗和下拉選單
        this.closeAllModalsAndDropdowns();
        
        this.currentDialLineNum = lineNum;
        const modal = this.shadowRoot.getElementById('multilineDialModal');
        const title = this.shadowRoot.getElementById('multilineDialTitle');
        const description = this.shadowRoot.getElementById('multilineDialDescription');
        const numberInput = this.shadowRoot.getElementById('multilineDialNumber');
        
        if (modal && title && description && numberInput) {
            title.textContent = `線路 ${lineNum} 撥號`;
            description.textContent = `在線路 ${lineNum} 上撥打電話`;
            numberInput.value = '';
            modal.style.display = 'block';
            modal.style.zIndex = '10003'; // 確保在最上層
            
            setTimeout(() => {
                numberInput.focus();
            }, 100);
            
            console.log(`✅ 開啟線路 ${lineNum} 撥號對話框`);
        }
    }

    closeMultilineDialModal() {
        const modal = this.shadowRoot.getElementById('multilineDialModal');
        if (modal) {
            modal.style.display = 'none';
            this.currentDialLineNum = null;
            console.log('✅ 關閉多線撥號對話框');
        }
    }

    async makeMultilineCall() {
        const numberInput = this.shadowRoot.getElementById('multilineDialNumber');
        const number = numberInput ? numberInput.value : '';
        
        if (number && this.currentDialLineNum) {
            try {
                const lineId = `${this.currentExtension}_L${this.currentDialLineNum}`;
                const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/dial-on-line`, {
                    method: 'POST',
                    headers: { 
                        'Content-Type': 'application/json' 
                    },
                    body: JSON.stringify({ 
                        ext: this.currentExtension, 
                        number: number, 
                        lineId: lineId 
                    })
                });

                const result = await response.text();
                console.log(`📞 線路 ${this.currentDialLineNum} 撥號結果:`, result);

                if (result.includes('撥號成功') || result.includes('已撥號') || result.includes('撥打成功')) {
                    this.closeMultilineDialModal();
                    // 刷新線路狀態
                    setTimeout(() => this.refreshLines(), 1000);
                } else {
                    alert(`撥號失敗: ${result}`);
                }
            } catch (error) {
                console.error('❌ 多線撥號失敗:', error);
                alert(`撥號失敗: ${error.message}`);
            }
        } else {
            alert('請輸入電話號碼');
        }
    }

    // 多線接聽功能
    async multilineAnswer() {
        try {
            console.log(`📞 接聽來電`);

            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/answer?ext=${this.currentExtension}`, {
                method: 'POST'
            });

            const result = await response.text();
            console.log('接聽結果:', result);

            // 刷新線路狀態
            setTimeout(() => this.refreshLines(), 500);

            // 載入活躍線路的對話紀錄
            setTimeout(async () => {
                try {
                    const logResponse = await fetch(`${this.apiBaseUrl}/api/unified-phone/active-conversation-log?ext=${this.currentExtension}`);
                    if (logResponse.ok) {
                        const log = await logResponse.text();
                        console.log('📖 接聽後載入對話紀錄:', log);
                    }
                } catch (err) {
                    console.warn('⚠️ 載入活躍線路對話紀錄失敗:', err);
                }
            }, 800);
        } catch (error) {
            console.error('❌ 接聽失敗:', error);
            alert(`接聽失敗: ${error.message}`);
        }
    }

    // 多線Hold功能
    async multilineHold(lineId) {
        try {
            console.log(`🟠 Hold線路: ${lineId}`);
            
            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/hold-line`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify({
                    ext: this.currentExtension,
                    lineId: lineId
                })
            });

            const result = await response.text();
            console.log('Hold結果:', result);

            if (result.includes('成功') || result.includes('已Hold') || result.includes('已保持') || result.includes('沒有找到任何通話可保持') || result.includes('Hold操作完成')) {
                // 刷新線路狀態
                setTimeout(() => this.refreshLines(), 500);
            } else {
                alert(`Hold失敗: ${result}`);
            }
        } catch (error) {
            console.error('❌ Hold失敗:', error);
            alert(`Hold失敗: ${error.message}`);
        }
    }

    // 多線Unhold功能
    async multilineUnhold(lineId) {
        try {
            console.log(`🟢 Unhold線路: ${lineId}`);

            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/unhold-line`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify({
                    ext: this.currentExtension,
                    lineId: lineId
                })
            });

            const result = await response.text();
            console.log('Unhold結果:', result);

            if (result.includes('成功') || result.includes('已取消Hold') || result.includes('已恢復') || result.includes('已Unhold') || result.includes('沒有保持中的線路可以恢復') || result.includes('Unhold操作完成') || result.includes('已經是通話中狀態')) {
                // 刷新線路狀態
                setTimeout(() => this.refreshLines(), 500);

                // 載入該線路的對話紀錄並更新 STT 視窗
                await this.loadConversationLogForLine(lineId);
            } else {
                alert(`取消Hold失敗: ${result}`);
            }
        } catch (error) {
            console.error('❌ 取消Hold失敗:', error);
            alert(`取消Hold失敗: ${error.message}`);
        }
    }

    // 多線掛斷功能
    async multilineHangup(lineId) {
        try {
            console.log(`📞 掛斷線路: ${lineId}`);
            
            // 先檢查線路狀態，如果是 hold 狀態則先 unhold
            const serverResult = await this.getServerLines();
            const lines = serverResult.split('\n');
            let isHoldLine = false;
            
            for (let line of lines) {
                const connectionMatch = line.match(/連線\s+(\d+)(?:\s*\[LineID:\s*([^\]]+)\])?\s*:\s*(.*)/);
                if (connectionMatch) {
                    const currentLineId = connectionMatch[2];
                    const connectionInfo = connectionMatch[3];
                    
                    if (currentLineId === lineId && connectionInfo.includes('[HELD]')) {
                        isHoldLine = true;
                        break;
                    }
                }
            }
            
            // 如果是 hold 狀態，先 unhold
            if (isHoldLine) {
                console.log(`📞 線路 ${lineId} 處於 Hold 狀態，先進行 Unhold...`);
                await this.multilineUnhold(lineId);
                // 等待一下讓 unhold 完成
                await new Promise(resolve => setTimeout(resolve, 1000));
            }
            
            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/hangup-line`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify({
                    ext: this.currentExtension,
                    lineId: lineId
                })
            });

            const result = await response.text();
            console.log('掛斷結果:', result);

            if (result.includes('成功') || result.includes('已掛斷') || result.includes('主持人已退出會議')) {
                // 刷新線路狀態
                setTimeout(() => this.refreshLines(), 500);
            } else {
                alert(`掛斷失敗: ${result}`);
            }
        } catch (error) {
            console.error('❌ 掛斷失敗:', error);
            alert(`掛斷失敗: ${error.message}`);
        }
    }

    /**
     * 強制掛斷指定線路 - 用於清除卡住的幽靈電話
     */
    async forceHangupLine(lineId) {
        try {
            if (!lineId) {
                alert('無法強制掛斷：未指定線路ID');
                return;
            }

            console.log(`[FORCE_HANGUP] 正在強制掛斷線路: ${lineId}`);

            // 先確認是否要執行強制掛斷
            const userConfirm = confirm(`確定要強制掛斷線路 ${lineId} 嗎？\n\n這將直接發送 disconnect 指令清除卡住的通話。`);
            if (!userConfirm) {
                return;
            }

            // 使用新的強制掛斷API端點
            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/${this.currentExtension}/lines/${lineId}/hangup`, {
                method: 'DELETE'
            });

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const result = await response.text();

            console.log(`[FORCE_HANGUP] 強制掛斷結果:`, result);

            // 顯示結果
            if (result.includes('成功') || result.includes('已掛斷') || result.includes('disconnect')) {
                alert(`✅ 強制掛斷成功！\n${result}`);
            } else if (result.includes('錯誤') || result.includes('失敗')) {
                alert(`❌ 強制掛斷失敗：\n${result}`);
            } else {
                alert(`強制掛斷執行完成：\n${result}`);
            }

            // 刷新線路狀態
            setTimeout(() => this.refreshLines(), 500);

        } catch (error) {
            console.error('[FORCE_HANGUP] 強制掛斷失敗:', error);
            alert(`❌ 強制掛斷失敗: ${error.message}`);
        }
    }

    /**
     * 顯示幽靈電話清除按鈕
     */
    showGhostCallButton() {
        const ghostBtn = this.shadowRoot.getElementById('forceHangupGhostBtn');
        if (ghostBtn) {
            ghostBtn.style.display = 'inline-block';
            console.log('[GHOST_CALL] ✅ 幽靈電話清除按鈕已顯示');
        } else {
            console.warn('[GHOST_CALL] ⚠️ 找不到幽靈電話清除按鈕元素');
        }
    }

    /**
     * 隱藏幽靈電話清除按鈕
     */
    hideGhostCallButton() {
        const ghostBtn = this.shadowRoot.getElementById('forceHangupGhostBtn');
        if (ghostBtn) {
            ghostBtn.style.display = 'none';
            console.log('[GHOST_CALL] ✅ 幽靈電話清除按鈕已隱藏');
        } else {
            console.warn('[GHOST_CALL] ⚠️ 找不到幽靈電話清除按鈕元素');
        }
    }

    /**
     * 手動清除幽靈電話
     */
    async clearGhostCalls() {
        this.trackFrontendUsage('clearGhostCalls', '手動清除幽靈電話');
        
        try {
            if (!this.currentExtension) {
                alert('❌ 請先登入分機');
                return;
            }

            console.log('[CLEAR_GHOST_CALLS] 開始手動清除幽靈電話...');

            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/clear-ghost-calls?ext=${this.currentExtension}`, {
                method: 'POST'
            });

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const result = await response.text();
            console.log('[CLEAR_GHOST_CALLS] 清除結果:', result);

            // 隱藏按鈕
            this.hideGhostCallButton();

            // 刷新線路狀態
            setTimeout(() => this.refreshLines(), 500);

        } catch (error) {
            console.error('[CLEAR_GHOST_CALLS] 清除失敗:', error);
        }
    }

    // UUI 彈窗相關方法
    checkAndHideUuiPopupIfNoCall(serverResult) {
        try {
            let hasActiveCalls = false;
            let allActiveLines = [];
            
            if (serverResult) {
                const lines = serverResult.split('\n');
                for (let line of lines) {
                    const connectionMatch = line.match(/連線\s+(\d+)(?:\s*\[LineID:\s*([^\]]+)\])?\s*:\s*(.*)/);
                    if (connectionMatch) {
                        const lineNumber = connectionMatch[1];
                        const lineId = connectionMatch[2];
                        const connectionInfo = connectionMatch[3];
                        
                        // 檢查是否有活躍的通話（包括 TALKING 和 HELD 狀態）
                        if (connectionInfo && !connectionInfo.includes('IDLE') && connectionInfo.trim() !== '') {
                            hasActiveCalls = true;
                            
                            // 收集所有有通話的線路（包括 HELD 和 TALKING）
                            const isHeld = connectionInfo.includes('[HELD]');
                            allActiveLines.push({
                                lineNumber: lineNumber,
                                lineId: lineId,
                                connectionInfo: connectionInfo,
                                isHeld: isHeld
                            });
                        }
                    }
                }
            }
            
            // 更新通話狀態
            this.hasActiveCall = hasActiveCalls;
            this.updateButtonStates();
            
            if (!hasActiveCalls) {
                console.log('📞 所有線路都沒有通話，自動隱藏 UUI 彈窗');
                this.hideUuiPopup();
            } else {
                console.log(`📞 有 ${allActiveLines.length} 條線路有通話（包括 HELD），保持 UUI 彈窗顯示`);
                // 顯示所有有通話的線路資訊（包括 HELD 和 TALKING）
                if (allActiveLines.length > 0) {
                    this.updateUuiForMultipleLines(allActiveLines);
                }
            }
        } catch (error) {
            console.error('❌ 檢查通話狀態時發生錯誤:', error);
        }
    }

    async updateUuiForMultipleLines(activeLines) {
        try {
            console.log(`📞 更新 UUI 彈窗顯示 ${activeLines.length} 條線路的資訊`);
            
            // 只調用一次 UUI API 獲取所有資料
            let uuiResult = null;
            try {
                const uuiResponse = await fetch(`${this.apiBaseUrl}/api/uui/data?extension=${this.currentExtension}`, { method: 'POST' });
                if (uuiResponse.ok) {
                    uuiResult = await uuiResponse.json();
                    console.log(`[UUI] 獲取到 UUI 資料:`, uuiResult);
                }
            } catch (uuiError) {
                console.warn(`[UUI] 獲取 UUI 資料失敗:`, uuiError);
            }
            
            let htmlContent = '<div style="max-height: 300px; overflow-y: auto;">';
            
            // 為每條活躍線路顯示資訊
            for (let i = 0; i < activeLines.length; i++) {
                const activeLine = activeLines[i];
                
                // 從連線資訊中提取對方號碼
                let remoteParty = 'N/A';
                const remoteMatch = activeLine.connectionInfo.match(/↔\s*([+\d\-\(\)\s]+)/);
                if (remoteMatch) {
                    remoteParty = remoteMatch[1].trim();
                }
                
                // 根據當前線路的號碼從 UUI 資料中找對應的名稱
                let remotePartyName = '暫無名稱資訊';
                if (uuiResult && uuiResult.status === 'success') {
                    // 先嘗試從 decodedData 中解析名稱，並根據號碼匹配
                    if (uuiResult.decodedData) {
                        // 解析格式：來電者: 名稱 (號碼)
                        const decodedMatch = uuiResult.decodedData.match(/來電者:\s*([^(]+)\s*\(([^)]+)\)/);
                        if (decodedMatch) {
                            const name = decodedMatch[1].trim();
                            const number = decodedMatch[2].trim();
                            
                            // 檢查號碼是否匹配當前線路
                            if (number === remoteParty || remoteParty.includes(number) || number.includes(remoteParty)) {
                                remotePartyName = name;
                            }
                        }
                    }
                    
                    // 如果 decodedData 沒有找到匹配的，再從 uuiFields 中尋找
                    if (remotePartyName === '暫無名稱資訊' && uuiResult.uuiFields) {
                        for (let field of uuiResult.uuiFields) {
                            if (field.name && (field.name.includes('名稱') || field.name.includes('姓名') || field.name.includes('Name') || field.name.toLowerCase().includes('name'))) {
                                remotePartyName = field.value || '暫無名稱資訊';
                                break;
                            }
                        }
                    }
                }
                
                // 根據 HELD 狀態設定不同的顯示樣式
                const statusIcon = activeLine.isHeld ? '⏸️' : '🔊';
                const statusText = activeLine.isHeld ? '(保持中)' : '(通話中)';
                const borderColor = activeLine.isHeld ? '#ffc107' : '#28a745';
                const backgroundColor = activeLine.isHeld ? '#fff9e6' : '#f9f9f9';
                
                // 簡化的通話資訊顯示
                htmlContent += `
                    <div style="border: 1px solid ${borderColor}; border-radius: 8px; padding: 15px; margin-bottom: 10px; background: ${backgroundColor};">
                        <h4 style="margin: 0 0 10px 0; color: #333;">${statusIcon} 通話資訊 ${i + 1} ${statusText}</h4>
                        <div style="margin-bottom: 8px;"><strong>對方號碼:</strong> ${remoteParty}</div>
                        <div style="margin-bottom: 8px;"><strong>對方名稱:</strong> ${remotePartyName}</div>
                    </div>
                `;
            }
            
            htmlContent += '</div>';
            
            // 更新 UUI 彈窗內容
            this.showUuiPopup(htmlContent);
            
        } catch (error) {
            console.error(`[UUI] 更新多線路 UUI 資料時發生錯誤:`, error);
        }
    }

    hideUuiPopup() {
        const uuiPopup = this.shadowRoot.getElementById('uuiPopup');
        const uuiContent = this.shadowRoot.getElementById('uuiContent');
        
        if (uuiPopup) {
            uuiPopup.style.display = 'none';
            uuiPopup.style.visibility = 'hidden'; // 確保隱藏
            uuiPopup.style.opacity = '0'; // 確保透明
            console.log('✅ UUI 彈窗已關閉');
        } else {
            console.warn('⚠️ 嘗試關閉 UUI 彈窗但找不到元素');
        }
        
        if (uuiContent) {
            uuiContent.innerHTML = '正在載入...'; // 重置內容
        } else {
            console.warn('⚠️ 嘗試重置 UUI 內容但找不到元素');
        }
    }

    showUuiPopup(data) {
        const uuiPopup = this.shadowRoot.getElementById('uuiPopup');
        const uuiContent = this.shadowRoot.getElementById('uuiContent');
        
        if (uuiPopup && uuiContent) {
            // 確保 UUI 彈窗在最上層
            uuiPopup.style.display = 'block';
            uuiPopup.style.zIndex = '10002'; // 比其他面板還高
            uuiPopup.style.position = 'fixed';
            uuiPopup.style.visibility = 'visible'; // 確保可見性
            uuiPopup.style.opacity = '1'; // 確保不透明
            
            // 設置內容
            if (data) {
                uuiContent.innerHTML = data;
            } else {
                uuiContent.innerHTML = '正在載入 UUI 資料...';
            }
            
            console.log('✅ UUI 彈窗已顯示，位置:', uuiPopup.style.position, '層級:', uuiPopup.style.zIndex);
        } else {
            console.error('❌ 找不到 UUI 彈窗元素', {
                uuiPopup: !!uuiPopup,
                uuiContent: !!uuiContent,
                shadowRoot: !!this.shadowRoot
            });
        }
    }

    async fetchAndDisplayUuiData(extension) {
        // 防止重複請求
        if (this.isUuiFetching) {
            console.log(`[UUI] 正在獲取 UUI 資料，跳過重複請求`);
            return;
        }
        
        this.isUuiFetching = true;
        console.log(`[UUI] 開始為分機 ${extension} 獲取 UUI 資料...`);
        
        try {
            // 並行獲取 UUI 資料和線路狀態
            const [uuiResponse, serverLinesResult] = await Promise.all([
                fetch(`${this.apiBaseUrl}/api/uui/data?extension=${extension}`, { method: 'POST' }),
                this.getServerLines()
            ]);
            
            if (!uuiResponse.ok) {
                console.warn(`[UUI] API 回應錯誤 ${uuiResponse.status}`);
                return;
            }
            
            const result = await uuiResponse.json();
            console.log(`[UUI] API 回應:`, result);
            console.log(`[UUI] 線路狀態:`, serverLinesResult);
            
            if (result.status === 'success') {
                let htmlContent = '<div style="max-height: 300px; overflow-y: auto;">';
                
                // 從線路狀態中提取對方號碼（使用與多線面板相同的邏輯）
                let remotePartyFromLines = 'N/A';
                let callIdFromAPI = result.callId || 'N/A';
                
                if (serverLinesResult) {
                    const lines = serverLinesResult.split('\n');
                    for (let line of lines) {
                        const connectionMatch = line.match(/連線\s+(\d+)(?:\s*\[LineID:\s*([^\]]+)\])?\s*:\s*(.*)/);
                        if (connectionMatch) {
                            const connectionInfo = connectionMatch[3];
                            
                            // 提取對方號碼 - 使用與多線面板相同的邏輯
                            const remoteMatch = connectionInfo.match(/↔\s*([+\d\-\(\)\s]+)/);
                            if (remoteMatch) {
                                remotePartyFromLines = remoteMatch[1].trim();
                                break; // 找到第一個就停止
                            }
                        }
                    }
                }
                
                // 將單一UUI資料包裝成陣列格式以保持兼容性
                const uuiData = [{
                    timestamp: new Date(result.timestamp).toLocaleString(),
                    callInfo: {
                        callerNumber: result.callerNumber,
                        calledNumber: result.calledNumber,
                        callId: callIdFromAPI
                    },
                    rawUuiData: result.rawData,
                    parsedData: result.parsedFields,
                    remotePartyFromLines: remotePartyFromLines
                }];
                
                uuiData.forEach((uuiItem, index) => {
                    const isExpanded = index === 0; // 只展開第一個項目
                    
                    htmlContent += `<details ${isExpanded ? 'open' : ''} style="margin-bottom: 10px; border: 1px solid #ddd; border-radius: 5px; padding: 5px;">`;
                    htmlContent += `<summary style="cursor: pointer; font-weight: bold; padding: 5px; background: #f8f9fa; border-radius: 3px;">
                        📞 通話記錄 ${index + 1} - ${uuiItem.timestamp || '時間未知'}
                    </summary>`;
                    htmlContent += `<div style="padding: 10px; font-size: 13px; line-height: 1.4;">`;
                    
                    if (uuiItem.callInfo || uuiItem.remotePartyFromLines !== 'N/A') {
                        htmlContent += `<strong>📞 通話資訊:</strong><br>`;
                        
                        // 優先使用從線路狀態提取的對方號碼（更準確）
                        let displayRemoteParty = uuiItem.remotePartyFromLines;
                        
                        // 如果線路狀態沒有對方號碼，則回退到 UUI API 的判斷邏輯
                        if (displayRemoteParty === 'N/A' && uuiItem.callInfo) {
                            const callerNumber = uuiItem.callInfo.callerNumber || '';
                            const calledNumber = uuiItem.callInfo.calledNumber || '';
                            
                            if (callerNumber === this.currentExtension) {
                                // 撥出電話，對方是被叫號碼
                                displayRemoteParty = calledNumber;
                            } else {
                                // 來電，對方是主叫號碼
                                displayRemoteParty = callerNumber;
                            }
                        }
                        
                        htmlContent += `對方號碼: ${displayRemoteParty || 'N/A'}<br>`;
                        
                        // 如果有來電者姓名，也顯示出來
                        const callerName = result.callerName;
                        if (callerName && callerName.trim() !== '') {
                            htmlContent += `來電者姓名: ${callerName}<br>`;
                        }
                        
                        htmlContent += `<br>`;
                    }
                    
                    if (uuiItem.rawUuiData) {
                        htmlContent += `<strong>📋 UUI 原始資料:</strong><br>`;
                        htmlContent += `<code style="background: #f1f1f1; padding: 2px 4px; border-radius: 3px; font-size: 11px; word-break: break-all;">${uuiItem.rawUuiData}</code><br><br>`;
                    }
                    
                    if (uuiItem.parsedData) {
                        htmlContent += `<strong>📊 解析後資料:</strong><br>`;
                        Object.entries(uuiItem.parsedData).forEach(([key, value]) => {
                            htmlContent += `${key}: <span style="color: #007bff;">${value}</span><br>`;
                        });
                    }
                    
                    htmlContent += `</div>`;
                    htmlContent += '</details>';
                });
                
                htmlContent += '</div>';
                
                // 將組合好的 HTML 內容放入彈窗
                this.showUuiPopup(htmlContent);
            } else {
                console.log(`[UUI] 沒有找到 UUI 資料或狀態不是成功`);
            }
        } catch (error) {
            console.error(`[UUI] 獲取 UUI 資料時發生錯誤:`, error);
        } finally {
            this.isUuiFetching = false;
        }
    }

    // 測試 UUI 彈窗功能
    async testUuiPopup() {
        console.log('[UUI] 手動測試 UUI 彈窗...');
        
        try {
            // 首先創建測試資料
            const createResult = await this.createTestUuiData(this.currentExtension);
            console.log('[UUI] 測試資料創建結果:', createResult);
            
            if (createResult.status === 'success') {
                // 等待一下讓資料儲存完成
                setTimeout(() => {
                    // 然後顯示UUI彈窗
                    this.fetchAndDisplayUuiData(this.currentExtension);
                }, 500);
            } else {
                console.error('[UUI] 測試資料創建失敗');
            }
        } catch (error) {
            console.error('[UUI] 測試過程中發生錯誤:', error);
        }
    }
    
    updateAgentStatusText(workMode) {
        if (this.agentLoggedIn && this.currentAgentNumber) {
            this.shadowRoot.getElementById('extensionInfo').textContent = `分機: ${this.currentExtension}`;
            this.shadowRoot.getElementById('agentStatusBar').textContent = `Agent: ${this.currentAgentNumber} | ${workMode}`;
        }
    }
    
    connectToSseEvents() {
        // 如果已有連接，先關閉
        if (this.eventSource) {
            this.eventSource.close();
        }
        
        // 清除之前的心跳檢測
        if (this.heartbeatInterval) {
            clearInterval(this.heartbeatInterval);
        }
        if (this.connectionHealthInterval) {
            clearInterval(this.connectionHealthInterval);
        }

        console.log(`[SSE] 正在連接到 /api/unified-phone/events?ext=${this.currentExtension} (嘗試 ${this.reconnectAttempts + 1})`);
        this.updateConnectionStatus('connecting');
        
        try {
            this.eventSource = new EventSource(`${this.apiBaseUrl}/api/unified-phone/events?ext=${this.currentExtension}`);
            console.log('[SSE] EventSource 物件已建立，等待連接...');
            console.log('[SSE] EventSource readyState:', this.eventSource.readyState);
            console.log('[SSE] EventSource url:', this.eventSource.url);
        } catch (error) {
            console.error('[SSE] 建立 EventSource 失敗:', error);
            console.error('[SSE] 錯誤詳情:', error.stack);
            this.updateConnectionStatus('disconnected');
            return;
        }

        // 監聽【電話】相關事件 (用於通話、轉接、會議)
        this.eventSource.addEventListener('phone_event', (event) => {
            console.log('%c[SSE] 收到 phone_event!', 'color: #007bff; font-weight: bold;');
            const eventData = JSON.parse(event.data);
            console.log('[SSE] 資料:', eventData);

            // SSE 防抖機制：間隔 0.5 秒才執行下一次處理
            if (this.sseDebounceTimeout) {
                console.log('[SSE] 防抖中，忽略此次事件');
                return;
            }

            this.sseDebounceTimeout = setTimeout(() => {
                this.sseDebounceTimeout = null;
            }, 500);

            // 強制接收所有SSE事件，不檢查登入狀態
            // 1. 執行畫面刷新，確保狀態同步 (refreshLines 內部已包含線路狀態檢查)
            this.refreshLines();

            // 2. 【重要】如果是通話結束事件，先保存當前活躍線路ID，再執行檢查
            if (eventData.eventType === 'DROPPED' || eventData.eventType === 'DISCONNECTED' ||
                eventData.eventType === 'CONNECTION_CLEARED') {
                console.log('[ACW Debug] 通話結束事件，準備保存當前活躍線路');

                // ⚠️ 必須在 checkAndUpdateActiveLineId() 之前保存，否則會被清空
                if (this.currentActiveLineId) {
                    this.lastActiveLineId = this.currentActiveLineId;
                    console.log(`📝 記住最後活躍線路: ${this.lastActiveLineId} (在 checkAndUpdate 之前)`);
                } else {
                    console.log(`⚠️ 當前沒有活躍線路ID，無法保存`);
                }
            }

            // 3. 檢查活躍線路是否變化，如果變化則載入新線路的對話紀錄
            this.checkAndUpdateActiveLineId();

            // 4. 通話結束事件的後續處理
            if (eventData.eventType === 'DROPPED' || eventData.eventType === 'DISCONNECTED' ||
                eventData.eventType === 'CONNECTION_CLEARED') {
                console.log('[ACW Debug] 通話結束，立即刷新 Agent 狀態以檢測 ACW');
                // 延遲一小段時間讓伺服器狀態更新完成
                setTimeout(() => {
                    this.refreshLines();
                }, 1000); // 增加延遲時間確保狀態更新

                // 延遲10秒後才清空，給 STT 訊息和摘要足夠時間到達
                setTimeout(() => {
                    console.log(`🧹 清空活躍線路ID (10秒後)`);
                    this.currentActiveLineId = '';
                    // 延遲30秒後清空 lastActiveLineId
                    setTimeout(() => {
                        console.log(`🧹 清空最後活躍線路ID (40秒後)`);
                        this.lastActiveLineId = '';
                    }, 30000);
                }, 10000);
            }

            // 4. 檢查是否是新通話開始事件或接聽事件
            if (eventData.eventType === 'RINGING' || eventData.eventType === 'CONNECTED' ||
                eventData.eventType === 'ESTABLISHED' || eventData.action === 'answer') {
                console.log('📞 新通話開始/接聽事件，需載入對話紀錄');
                // 延遲檢查活躍線路，給系統時間更新狀態
                setTimeout(() => {
                    this.checkAndUpdateActiveLineId();
                }, 500);
            }

            // 5. 接著，只針對特定事件執行額外操作 (例如 UUI 彈窗)
            console.log('[UUI] 檢查事件類型:', eventData.eventType);
            if (eventData.eventType === 'RINGING' || eventData.eventType === 'CONNECTED' ||
                eventData.eventType === 'ESTABLISHED' || eventData.eventType === 'ACTIVE') {
                // 如果是響鈴、接通或活躍事件，延遲1秒後獲取 UUI 資料
                setTimeout(() => {
                    this.fetchAndDisplayUuiData(this.currentExtension);
                }, 1000);
            } else if (eventData.eventType === 'DROPPED' || eventData.eventType === 'DISCONNECTED' ||
                       eventData.eventType === 'CONNECTION_CLEARED') {
                // 如果是掛斷事件，隱藏 UUI 彈窗並更新 Agent 狀態
                this.hideUuiPopup();
                this.updateAgentStatusDisplay();
            }
        });
        
        // 監聽 Agent 事件
        this.eventSource.addEventListener('agent_event', (event) => {
            console.log('%c[SSE] 收到 agent_event 通知!', 'color: #fd7e14; font-weight: bold;');
            console.log('[SSE] 通知資料:', event.data);
            
            try {
                const eventData = JSON.parse(event.data);
                
                // 處理狀態確認事件
                if (eventData.action === 'status_confirmation') {
                    console.log('%c[SSE] 📋 收到狀態確認事件!', 'color: #28a745; font-weight: bold;');
                    console.log('[SSE] 確認的狀態:', eventData.currentState);
                    console.log('[SSE] 來源:', eventData.source);
                    
                    // 立即更新狀態顯示
                    this.updateAgentStatusDisplay();
                    this.refreshLines();
                    
                } else {
                    // 處理其他 agent_event
                    console.log('[SSE] Agent 狀態已變更，正在更新顯示...');
                    this.updateAgentStatusDisplay();
                    this.refreshLines();
                }
                
            } catch (e) {
                // 如果解析失敗，使用預設處理
                console.log('[SSE] Agent 狀態已變更，正在更新顯示...');
                this.updateAgentStatusDisplay();
                this.refreshLines();
            }
        });

        // 監聽 Monitor 事件
        this.eventSource.addEventListener('monitor_event', (event) => {
            console.log('%c[SSE] 收到 monitor_event!', 'color: #17a2b8; font-weight: bold;');
            const eventData = JSON.parse(event.data);
            console.log('[SSE] 監聽事件資料:', eventData);
            
            // 如果監聽視窗是打開的，就刷新它
            const monitorWindow = this.shadowRoot.getElementById('monitorWindow');
            if (monitorWindow && monitorWindow.style.display === 'block') {
                console.log('[SSE] 監聽視窗已開啟，1秒後觸發列表刷新');
                setTimeout(() => {
                    this.refreshMonitorList();
                }, 1000); // 1秒延遲
            }
            
            // 更新監聽狀態顯示
            const currentMonitor = this.shadowRoot.getElementById('currentMonitor');
            if (eventData.action === 'start') {
                if (eventData.supervisor === this.currentExtension) {
                    const statusText = eventData.type === 'BARGE_IN' ? 
                        `正在闖入分機 ${eventData.target}` : 
                        `正在監聽分機 ${eventData.target}`;
                    if (currentMonitor) currentMonitor.textContent = statusText;
                    this.currentMonitorTarget = eventData.target;
                }
            } else if (eventData.action === 'stop' || eventData.action === 'hangup') {
                if (eventData.supervisor === this.currentExtension) {
                    if (currentMonitor) currentMonitor.textContent = '無監聽/闖入狀態';
                    this.currentMonitorTarget = '';
                    console.log(`[SSE] 監聽狀態已清除: ${eventData.action}`);
                }
            } else if (eventData.action === 'target_status_change') {
                console.log(`[SSE] 監聽目標 ${eventData.target} 狀態變化: ${eventData.target_action}`);
                if (monitorWindow && monitorWindow.style.display === 'block') {
                    console.log('[SSE] 監聽目標狀態變化，觸發列表刷新');
                    this.refreshMonitorList();
                }
            }
        });

        // 監聽幽靈電話事件
        this.eventSource.addEventListener('ghost_call_event', (event) => {
            console.log('%c[SSE] 收到 ghost_call_event!', 'color: #dc3545; font-weight: bold;');
            const eventData = JSON.parse(event.data);
            console.log('[SSE] 幽靈電話事件資料:', eventData);

            if (eventData.eventType === 'GHOST_CALL_DETECTED') {
                // 顯示強制掛斷按鈕
                console.log('[GHOST_CALL] 檢測到幽靈電話，顯示清除按鈕');
                this.showGhostCallButton();
            } else if (eventData.eventType === 'GHOST_CALLS_CLEARED') {
                // 隱藏強制掛斷按鈕
                console.log('[GHOST_CALL] 幽靈電話已清除，隱藏清除按鈕');
                this.hideGhostCallButton();
            } else if (eventData.eventType === 'NO_GHOST_CALLS') {
                // 沒有幽靈電話，隱藏按鈕
                console.log('[GHOST_CALL] 沒有檢測到幽靈電話，隱藏清除按鈕');
                this.hideGhostCallButton();
            }
        });
        
        // 新增：監聽通話狀態變化事件（只在監聽面板開啟時處理）
        this.eventSource.addEventListener('call_status_change', (event) => {
            // 先檢查監聽視窗是否開啟，如果沒開啟就直接跳過處理
            const monitorWindow = this.shadowRoot.getElementById('monitorWindow');
            if (!monitorWindow || monitorWindow.style.display !== 'block') {
                // 監聽面板未開啟，跳過處理以節省性能
                return;
            }
            
            console.log('%c[SSE] 監聽面板開啟，處理 call_status_change', 'color: #28a745; font-weight: bold;');
            const eventData = JSON.parse(event.data);
            console.log('[SSE] 通話狀態變化:', eventData);
            
            // 防抖處理，避免短時間內重複刷新
            if (this.monitorSSETimeout) {
                clearTimeout(this.monitorSSETimeout);
            }
            
            this.monitorSSETimeout = setTimeout(() => {
                console.log('[SSE] 觸發監聽列表刷新');
                this.refreshMonitorList();
            }, 1000); // 1000ms (1秒) 延遲
        });
        
        // 監聽連接確認事件
        this.eventSource.addEventListener('connection', (event) => {
            console.log('[SSE] 收到連接確認:', event.data);
            const connectionData = JSON.parse(event.data);
            console.log('[SSE] ✅ 連接成功，分機:', connectionData.extension);
        });
        
        // 監聽 STT 事件
        this.eventSource.addEventListener('stt_message', (event) => {
            try {
                console.log('%c[SSE] 收到 stt_message!', 'color: #32cd32; font-weight: bold;');
                const eventData = JSON.parse(event.data);
                console.log('[SSE] STT 資料:', eventData);

                // 呼叫新增訊息的函式，傳入 UCID 用於多線路追蹤
                this.addSttMessage(eventData.role, eventData.text, eventData.ucid);

            } catch (error) {
                console.error('❗ 解析 STT 事件資料失敗:', error);
            }
        });

        // 監聽通話摘要事件
        this.eventSource.addEventListener('call_summary', (event) => {
            try {
                console.log('%c[SSE] 收到 call_summary!', 'color: #ff6b6b; font-weight: bold;');
                const eventData = JSON.parse(event.data);
                console.log('[SSE] 摘要資料:', eventData);

                // 處理摘要並顯示到對應的線路
                this.handleCallSummary(eventData);

            } catch (error) {
                console.error('❗ 解析摘要事件資料失敗:', error);
            }
        });

        // 監聽心跳事件（用於保持連接活躍）
        this.eventSource.addEventListener('heartbeat', (event) => {
            this.lastHeartbeatTime = Date.now();
            console.log('[SSE] 收到心跳:', new Date().toLocaleTimeString());
        });

        // 監聽連接打開
        this.eventSource.onopen = () => {
            console.log('[SSE] ✅ 連接已建立，等待伺服器事件...');
            console.log('[SSE] 連接狀態 readyState:', this.eventSource.readyState);
            console.log('[SSE] 連接 URL:', this.eventSource.url);
            this.updateConnectionStatus('connected');
            this.reconnectAttempts = 0; // 重置重連次數
            this.lastHeartbeatTime = Date.now(); // 記錄連接時間
            
            // 立即測試連接
            setTimeout(() => {
                console.log('[SSE] 連接測試 - readyState:', this.eventSource.readyState);
                if (this.eventSource.readyState !== EventSource.OPEN) {
                    console.error('[SSE] ❌ 連接狀態異常！');
                }
            }, 1000);
            
            // 開始心跳檢測 (每30秒)
            this.heartbeatInterval = setInterval(() => {
                if (this.eventSource && this.eventSource.readyState === EventSource.OPEN) {
                    console.log('[SSE] 💓 連接正常 -', new Date().toLocaleTimeString());
                } else {
                    console.warn('[SSE] ⚠️ 連接狀態異常 - readyState:', this.eventSource ? this.eventSource.readyState : 'null');
                }
            }, 30000);
            
            // 連接健康監控 (每90秒檢查是否收到心跳)
            this.connectionHealthInterval = setInterval(() => {
                const timeSinceLastHeartbeat = Date.now() - this.lastHeartbeatTime;
                if (timeSinceLastHeartbeat > 120000) { // 超過2分鐘沒收到心跳
                    console.warn('[SSE] ⚠️ 超過2分鐘未收到心跳，可能連接已斷開');
                    if (this.eventSource) {
                        // 關閉現有連接，讓 onerror 處理重連邏輯
                        this.eventSource.close();
                    }
                }
            }, 90000);
        };

        // 監聽錯誤
        this.eventSource.onerror = (err) => {
            console.error('[SSE] ❌ EventSource 發生錯誤:', err);
            console.log('[SSE] 錯誤時 readyState:', this.eventSource.readyState);
            
            // 只有在真正斷線時才重連，避免正常的臨時錯誤觸發重連
            if (this.eventSource.readyState === EventSource.CLOSED) {
                this.updateConnectionStatus('disconnected');
                
                if (this.heartbeatInterval) {
                    clearInterval(this.heartbeatInterval);
                }
                
                // 指數退避重連策略
                if (this.reconnectAttempts < this.maxReconnectAttempts) {
                    this.reconnectAttempts++;
                    const delay = Math.min(1000 * Math.pow(2, this.reconnectAttempts), 5000); // 最大5秒
                    console.log(`[SSE] 🔄 ${delay/1000}秒後嘗試重連 (${this.reconnectAttempts}/${this.maxReconnectAttempts})`);
                    setTimeout(() => this.connectToSseEvents(), delay);
                } else {
                    console.error('[SSE] ❌ 達到最大重連次數，停止嘗試');
                    this.updateConnectionStatus('disconnected');
                }
            } else {
                console.log('[SSE] ⚠️ 臨時錯誤，連接仍然活躍，不重連');
            }
        };
    }

    updateConnectionStatus(status) {
        // 不再顯示連接狀態指示器，只記錄在console
        console.log('連接狀態:', status);
    }

    stopAutoRefresh() {
        if (this.eventSource) {
            this.eventSource.close(); // 關閉現有的 SSE 連線
            this.eventSource = null;
            console.log('⏹️ 已關閉SSE連接');
        }
        // 清除心跳檢測
        if (this.heartbeatInterval) {
            clearInterval(this.heartbeatInterval);
            this.heartbeatInterval = null;
        }
        this.updateConnectionStatus('disconnected');
    }

    async updateAgentStatusDisplay() {
        if (!this.agentLoggedIn) return;
        
        try {
            const response = await fetch(`${this.apiBaseUrl}/api/agent/status?extension=${this.currentExtension}`, { method: 'POST' });
            const result = await response.text();
            
            console.log('Agent 狀態回應:', result);
            
            if (this.agentLoggedIn && this.currentAgentNumber) {
                // 簡化狀態解析邏輯
                let agentStatus = '未知狀態';
                
                // Debug: 記錄原始狀態響應
                console.log('[Agent Status Debug] 原始狀態響應:', result);
                
                // 優先檢查本地記錄模式
                if (result.includes('本地記錄模式: 自動接聽') || result.includes('Auto-in')) {
                    agentStatus = 'Auto-in';
                } else if (result.includes('本地記錄模式: 手動接聽') || result.includes('Manual-in')) {
                    agentStatus = 'Manual-in';
                } 
                // 優先檢查忙碌狀態
                else if (result.includes('忙碌中') || result.includes('(7)') || 
                        result.includes('忙碌') || result.includes('Busy')) {
                    agentStatus = 'Busy';  // Avaya 忙碌狀態
                }
                // 優先檢查 ACW 狀態（包含"未就緒"的複合狀態）
                else if (result.includes('後處理未就緒') || result.includes('後處理') || result.includes('ACW') ||
                        result.includes('工作中') || result.includes('通話中') || 
                        result.includes('後續工作') || result.includes('話後') ||
                        result.includes('工作後') || result.includes('通話後') ||
                        result.includes('(5)') || result.includes('状态5') ||
                        result.includes('Status 5') || result.includes('State 5')) {
                    agentStatus = 'ACW';  // Avaya ACW 狀態對應 ACW (After Call Work)
                }
                // 根據 Avaya 狀態對應
                else if (result.includes('就緒') && !result.includes('未就緒')) {
                    agentStatus = 'Manual-in';  // 預設就緒狀態對應 Manual-in
                } else if (result.includes('未就緒')) {
                    agentStatus = 'AUX';  // Avaya 未就緒狀態對應 AUX
                }
                // 直接的英文狀態
                else if (result.includes('AUX')) {
                    agentStatus = 'AUX';
                }
                
                this.shadowRoot.getElementById('extensionInfo').textContent = `分機: ${this.currentExtension}`;
                this.shadowRoot.getElementById('agentStatusBar').textContent = `Agent: ${this.currentAgentNumber} | ${agentStatus}`;
                
                // 如果狀態仍然是未知，記錄詳細資訊以便調試
                if (agentStatus === '未知狀態') {
                    console.warn('[Agent狀態] 無法解析狀態，原始回應:', result);
                }
            }
            
        } catch (error) {
            console.error('更新Agent狀態顯示失敗:', error);
        }
    }

    
    async sendHeartbeat() {
        if (!this.currentLicenseSessionId) {
            console.log('尚未登入，停止發送心跳');
            this.stopHeartbeat();
            return;
        }

        try {
            console.log('💓 Sending heartbeat...', this.currentLicenseSessionId);
            
            // 1. 發送心跳
            const heartbeatResponse = await fetch(`${this.apiBaseUrl}/api/license/heartbeat`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ sessionId: this.currentLicenseSessionId })
            });

            if (!heartbeatResponse.ok) {
                console.error('心跳發送失敗:', heartbeatResponse.statusText);
            }

            // 2. 檢查授權狀態
            const licenseCheckResponse = await fetch(`${this.apiBaseUrl}/api/license-management/check-session?sessionId=${this.currentLicenseSessionId}`);
            if (licenseCheckResponse.ok) {
                const licenseStatus = await licenseCheckResponse.json();
                if (!licenseStatus.valid) {
                    console.warn('⚠️ 授權已失效:', licenseStatus);
                    await this.handleLicenseExpired('授權已失效');
                }
            } else {
                console.warn('⚠️ 無法檢查授權狀態，可能授權已失效');
                await this.handleLicenseExpired('無法檢查授權狀態');
            }

        } catch (error) {
            console.error('心跳或授權檢查時發生錯誤:', error);
            // 網路錯誤時也可能需要登出，視情況而定
        }
    }

    // 處理授權失效的函數
    async handleLicenseExpired(reason) {
        console.error('🚫 授權失效，自動登出:', reason);
        
        // 停止心跳檢查
        this.stopHeartbeat();
        
        // 顯示警告信息給用戶
        const message = `授權已失效: ${reason}\n系統將自動登出，請重新登入。`;
        alert(message);
        
        try {
            // 清理所有連接和狀態
            this.stopAutoRefresh();
            
            // 強制刷新頁面
            location.reload();
        } catch (cleanupError) {
            console.error('清理過程中發生錯誤:', cleanupError);
            // 強制刷新頁面
            location.reload();
        }
    }

    startHeartbeat() {
        // 先清除可能存在的舊定時器
        this.stopHeartbeat();
        // 每 10 秒發送一次心跳 (10000 毫秒)
        this.heartbeatIntervalId = setInterval(() => this.sendHeartbeat(), 10000);
        console.log('✅ 心跳機制已啟動');
    }
    
    stopHeartbeat() {
        if (this.heartbeatIntervalId) {
            clearInterval(this.heartbeatIntervalId);
            this.heartbeatIntervalId = null;
            console.log('⏹️ 心跳機制已停止');
        }
    }


    async reloginAgent() {
        try {
            console.log('重新登入Agent...');
            const agentResponse = await fetch(`${this.apiBaseUrl}/api/agent/login`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    extension: this.currentExtension,
                    agentId: this.currentAgentNumber
                })
            });
            const agentResult = await agentResponse.text();

            if (agentResult.includes('成功') || agentResult.includes('已登入')) {
                console.log('✅ Agent 重新登入成功');
                this.agentLoggedIn = true;
                this.agentOnlyLoggedOut = false;
                
                // Update UI
                this.shadowRoot.getElementById('agentStatusBar').textContent = `Agent: ${this.currentAgentNumber} | 登入中...`;
                this.shadowRoot.getElementById('loginAgentBtn').style.display = 'none';
                
                // 設置為 AUX 狀態
                setTimeout(async () => {
                    console.log('🔄 重新登入後設置 Agent 狀態為 AUX...');
                    await this.setAgentMode('aux');
                    // 設置完成後再次更新狀態顯示
                    setTimeout(() => {
                        this.updateAgentStatusDisplay();
                    }, 500);
                }, 1500);
                
            } else {
                throw new Error('Agent重新登入失敗：' + agentResult);
            }
        } catch (error) {
            console.error('Agent重新登入失敗:', error);
            alert('Agent重新登入失敗: ' + error.message);
        }
    }
    
    showFallback() {
        this.shadowRoot.innerHTML = `
            <style>
                .fallback {
                    background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
                    color: white;
                    padding: 20px;
                    text-align: center;
                    border-radius: 10px;
                }
            </style>
            <div class="fallback">
                <h3>Avaya Phone 載入中...</h3>
                <p>請稍候，正在初始化電話系統</p>
            </div>
        `;
    }
    
    connectedCallback() {
        console.log('✅ Avaya Phone Web Component 已連接到 DOM');
    }
    
    // 強制清理現有會話的方法
    async forceLogoutExistingSessions(userId, extension) {
        try {
            console.log('🔄 開始強制清理現有會話...');
            const response = await fetch(`${this.apiBaseUrl}/api/license-management/force-logout`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ 
                    userId: userId, 
                    extension: extension 
                })
            });
            
            if (response.ok) {
                const result = await response.json();
                if (result.success) {
                    console.log('✅ 強制清理完成:', result.message);
                    console.log('清理的會話數:', result.clearedSessions);
                } else {
                    console.warn('⚠️ 強制清理失敗:', result.message);
                }
            } else {
                console.error('❌ 強制清理請求失敗');
            }
        } catch (error) {
            console.error('❌ 強制清理過程中發生錯誤:', error);
        }
    }
    
    // STT 相關方法
    
    // 開關 STT 視窗
    toggleSttLogModal() {
        const modal = this.shadowRoot.getElementById('sttLogModal');
        if (!modal) return;

        this.isSttModalOpen = !this.isSttModalOpen;
        modal.style.display = this.isSttModalOpen ? 'block' : 'none';

        if (this.isSttModalOpen) {
            console.log('✅ STT 文字紀錄視窗已開啟');
            this.renderSttMessages(); // 開啟時渲染一次畫面
        } else {
            console.log('✅ STT 文字紀錄視窗已關閉');
        }
    }

    // 將新的 STT 訊息加入陣列並更新畫面
    addSttMessage(direction, text, ucid) {
        console.log(`🎤 [addSttMessage] 收到訊息 - direction: ${direction}, text: ${text}, UCID: ${ucid}`);

        if (!direction || !text) {
            console.warn('⚠️ direction 或 text 為空，忽略訊息');
            return;
        }

        const message = {
            direction: direction.toLowerCase(),
            text: text,
            timestamp: new Date().toLocaleTimeString('zh-TW')
        };

        // 將訊息存入陣列（舊版，向後兼容）
        this.sttMessages.push(message);
        console.log(`📝 訊息已加入 sttMessages，總數: ${this.sttMessages.length}`);

        // 決定訊息應該加入哪條線路
        let lineNumber;

        // 優先使用 UCID 查找線路
        if (ucid && ucid !== 'unknown') {
            // 先檢查快取
            if (this.ucidToLineMap.has(ucid)) {
                lineNumber = this.ucidToLineMap.get(ucid);
                console.log(`🔍 從快取找到 UCID (${ucid}) 對應線路: ${lineNumber}`);
            } else {
                // 如果快取沒有，使用當前活躍線路，並建立對應關係
                let targetLineId = this.currentActiveLineId || this.lastActiveLineId;
                lineNumber = this.getLineNumberFromLineId(targetLineId);

                if (lineNumber >= 1 && lineNumber <= 3) {
                    // 記錄 UCID 到線路的對應關係
                    this.ucidToLineMap.set(ucid, lineNumber);
                    console.log(`✅ 建立 UCID 對應: ${ucid} → 線路 ${lineNumber}`);
                } else {
                    console.log(`⚠️ 無法確定線路，UCID (${ucid}) 使用預設線路 1`);
                    lineNumber = 1;
                }
            }
        } else {
            // 如果沒有 UCID，使用 currentActiveLineId 或 lastActiveLineId
            let targetLineId = this.currentActiveLineId || this.lastActiveLineId;
            lineNumber = this.getLineNumberFromLineId(targetLineId);
            console.log(`🔍 目標線路ID: ${targetLineId} (current: ${this.currentActiveLineId}, last: ${this.lastActiveLineId}), 解析出的線路編號: ${lineNumber}`);
        }

        // 如果無法解析線路編號，預設使用第一線
        if (lineNumber < 1 || lineNumber > 3) {
            console.warn(`⚠️ 線路編號 ${lineNumber} 超出範圍，預設使用第一線`);
            lineNumber = 1;
        }

        this.lineMessages[lineNumber].push(message);
        console.log(`✅ 訊息已加入到第 ${lineNumber} 線，該線路訊息總數: ${this.lineMessages[lineNumber].length}`);

        // 更新標籤頁指示器
        this.updateTabIndicators();

        // 如果視窗是開啟的，就立即更新畫面
        if (this.isSttModalOpen) {
            console.log(`📺 STT 視窗開啟中，更新顯示`);
            this.renderSttMessages();
        } else {
            console.log(`📺 STT 視窗未開啟`);
        }

        // 將訊息記錄到後端的活躍線路
        this.logMessageToActiveLine(direction, text);
    }

    // 將訊息記錄到後端活躍線路
    async logMessageToActiveLine(direction, text) {
        try {
            const label = direction.toLowerCase() === 'customer' ? '對方' : '本地';
            const timestamp = new Date().toLocaleTimeString('zh-TW');
            const message = `[${timestamp}] ${label}: ${text}`;

            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/log-message`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    ext: this.currentExtension,
                    message: message
                })
            });

            if (!response.ok) {
                console.warn('⚠️ 記錄訊息到線路失敗:', await response.text());
            } else {
                const result = await response.text();
                console.log('✅ 訊息已記錄到線路:', result);
            }
        } catch (error) {
            console.error('❌ 記錄訊息到線路時發生錯誤:', error);
        }
    }

    // 處理通話摘要
    handleCallSummary(eventData) {
        try {
            console.log('📊 [handleCallSummary] 處理通話摘要');
            const { extension, lineId, summary, ucid } = eventData;

            console.log('  - 分機:', extension);
            console.log('  - 線路ID:', lineId);
            console.log('  - UCID:', ucid);
            console.log('  - 摘要長度:', summary ? summary.length : 0);

            // 判斷線路編號
            let lineNumber = 1;

            // 優先使用 UCID 來查找線路
            if (ucid && ucid !== 'unknown') {
                lineNumber = this.findLineNumberByUcid(ucid);
                console.log('  - 透過 UCID 找到線路編號:', lineNumber);
            } else if (lineId && lineId !== 'unknown') {
                lineNumber = this.getLineNumberFromLineId(lineId);
                console.log('  - 透過 LineID 找到線路編號:', lineNumber);
            } else {
                // 如果沒有指定線路ID，優先使用當前活躍線路，其次使用最後活躍線路
                let targetLineId = this.currentActiveLineId || this.lastActiveLineId;
                lineNumber = this.getLineNumberFromLineId(targetLineId);
                console.log(`  - 使用線路ID: ${targetLineId} (current: ${this.currentActiveLineId}, last: ${this.lastActiveLineId}), 線路編號: ${lineNumber}`);
            }

            console.log('  - 最終目標線路編號:', lineNumber);

            // 確保線路編號在有效範圍內
            if (lineNumber < 1 || lineNumber > 3) {
                console.warn('⚠️ 線路編號超出範圍，預設使用第一線');
                lineNumber = 1;
            }

            // 建立摘要訊息物件（使用特殊類型標記為摘要）
            const summaryMessage = {
                direction: 'summary',  // 特殊類型：摘要
                text: summary,
                timestamp: new Date().toLocaleTimeString('zh-TW'),
                isSummary: true  // 標記這是摘要
            };

            // 加入到對應線路的訊息陣列
            this.lineMessages[lineNumber].push(summaryMessage);
            console.log(`✅ 摘要已加入到第 ${lineNumber} 線，該線路訊息總數: ${this.lineMessages[lineNumber].length}`);

            // 更新標籤頁指示器
            this.updateTabIndicators();

            // 如果 STT 視窗開啟且當前顯示的就是這個線路，立即更新畫面
            if (this.isSttModalOpen) {
                console.log('📺 STT 視窗開啟中，更新顯示');
                this.renderSttMessages();
            }

        } catch (error) {
            console.error('❌ 處理通話摘要時發生錯誤:', error);
        }
    }

    // 載入指定線路的對話紀錄
    async loadConversationLogForLine(lineId) {
        try {
            console.log(`📖 載入線路 ${lineId} 的對話紀錄`);

            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/conversation-log?ext=${this.currentExtension}&lineId=${lineId}`);

            if (!response.ok) {
                console.warn('⚠️ 載入對話紀錄失敗:', await response.text());
                return;
            }

            const conversationLog = await response.text();
            console.log(`✅ 載入到的對話紀錄:`, conversationLog);

            // 解析線路編號
            const lineNumber = this.getLineNumberFromLineId(lineId);
            if (lineNumber < 1 || lineNumber > 3) {
                console.warn(`⚠️ 線路編號 ${lineNumber} 超出範圍`);
                return;
            }

            // *** 延遲 1 秒後再清空該線路的對話紀錄 ***
            // 這樣可以讓使用者有時間看到舊的對話紀錄，然後再切換到新的對話
            console.log(`⏳ 延遲 1 秒後清空第 ${lineNumber} 線的對話紀錄...`);
            await new Promise(resolve => setTimeout(resolve, 1000));

            // 清空該線路的對話紀錄
            this.lineMessages[lineNumber] = [];
            console.log(`🗑️ 已清空第 ${lineNumber} 線的對話紀錄`);

            // 解析對話紀錄並加入到對應線路
            if (conversationLog && conversationLog.trim() !== '') {
                const lines = conversationLog.split('\n').filter(line => line.trim() !== '');

                lines.forEach(line => {
                    // 解析格式：[時間] 標籤: 內容
                    const match = line.match(/\[([^\]]+)\]\s*(對方|本地):\s*(.+)/);
                    if (match) {
                        const timestamp = match[1];
                        const label = match[2];
                        const text = match[3];
                        const direction = label === '對方' ? 'customer' : 'agent';

                        this.lineMessages[lineNumber].push({
                            direction: direction,
                            text: text,
                            timestamp: timestamp
                        });
                    }
                });

                console.log(`✅ 成功載入 ${this.lineMessages[lineNumber].length} 條對話紀錄到第 ${lineNumber} 線`);
            } else {
                console.log(`ℹ️ 第 ${lineNumber} 線沒有對話紀錄`);
            }

            // 更新標籤頁指示器
            this.updateTabIndicators();

            // 如果 STT 視窗開啟，更新顯示
            if (this.isSttModalOpen) {
                this.renderSttMessages();
            }

        } catch (error) {
            console.error('❌ 載入對話紀錄時發生錯誤:', error);
        }
    }

    // 檢查並更新活躍線路ID，如果變化則載入新線路的對話紀錄
    async checkAndUpdateActiveLineId() {
        try {
            if (!this.currentExtension) {
                return;
            }

            // 從後端獲取當前活躍線路ID
            const response = await fetch(`${this.apiBaseUrl}/api/unified-phone/active-line-id?ext=${this.currentExtension}`);

            if (!response.ok) {
                console.warn('⚠️ 獲取活躍線路ID失敗');
                return;
            }

            const newActiveLineId = await response.text();
            console.log(`🔍 檢查活躍線路: 目前=${this.currentActiveLineId}, 新的=${newActiveLineId}`);

            // 如果活躍線路ID改變了
            if (newActiveLineId && newActiveLineId !== this.currentActiveLineId) {
                console.log(`🔄 活躍線路已變更: ${this.currentActiveLineId} -> ${newActiveLineId}`);

                // 更新當前活躍線路ID
                this.currentActiveLineId = newActiveLineId;

                // 載入新線路的對話紀錄
                await this.loadConversationLogForLine(newActiveLineId);

                console.log(`✅ 已切換到線路 ${newActiveLineId} 的對話紀錄`);
            } else if (!newActiveLineId && this.currentActiveLineId) {
                // 如果沒有活躍線路了（可能都被hold或掛斷了）
                console.log('ℹ️ 目前沒有活躍線路');
                this.currentActiveLineId = '';
            }

        } catch (error) {
            console.error('❌ 檢查活躍線路時發生錯誤:', error);
        }
    }

    // 渲染所有 STT 訊息到畫面上
    renderSttMessages() {
        console.log(`🖼️ [renderSttMessages] 開始渲染，當前選中第 ${this.currentSelectedLine} 線`);

        const chatWindow = this.shadowRoot.getElementById('sttChatWindow');
        if (!chatWindow) {
            console.error('❌ 找不到 sttChatWindow 元素');
            return;
        }

        // 獲取當前選中標籤頁的訊息
        const messages = this.lineMessages[this.currentSelectedLine] || [];
        console.log(`📊 第 ${this.currentSelectedLine} 線有 ${messages.length} 條訊息`);

        if (messages.length === 0) {
            chatWindow.innerHTML = `<div class="stt-empty-state">第 ${this.currentSelectedLine} 線目前沒有對話紀錄</div>`;
            console.log(`ℹ️ 第 ${this.currentSelectedLine} 線沒有訊息，顯示空狀態`);
            return;
        }

        let html = '';
        messages.forEach((msg, index) => {
            // 檢查是否為摘要訊息
            if (msg.isSummary || msg.direction === 'summary') {
                // 摘要訊息使用特殊樣式
                html += `
                    <div class="stt-message-item summary">
                        <div class="stt-message-bubble summary-bubble">
                            <div class="stt-message-label summary-label">📊 通話摘要</div>
                            <div class="summary-content">${this.formatSummaryText(msg.text)}</div>
                            <div class="stt-message-timestamp">${msg.timestamp}</div>
                        </div>
                    </div>
                `;
            } else {
                // 一般訊息（customer/agent）
                const itemClass = msg.direction;
                const label = msg.direction === 'customer' ? '對方' : '本地';

                html += `
                    <div class="stt-message-item ${itemClass}">
                        <div class="stt-message-bubble">
                            <div class="stt-message-label">${label}</div>
                            <div>${msg.text}</div>
                            <div class="stt-message-timestamp">${msg.timestamp}</div>
                        </div>
                    </div>
                `;
            }
        });

        chatWindow.innerHTML = html;
        console.log(`✅ 已渲染 ${messages.length} 條訊息到畫面`);

        // 自動捲動到最新的訊息
        chatWindow.scrollTop = chatWindow.scrollHeight;
    }

    // 透過 UCID 查找線路編號
    findLineNumberByUcid(ucid) {
        console.log(`🔍 [findLineNumberByUcid] 查找 UCID: ${ucid}`);

        // 先檢查快取的對應關係
        if (this.ucidToLineMap.has(ucid)) {
            const cachedLineNumber = this.ucidToLineMap.get(ucid);
            console.log(`  ✅ 從快取找到: 線路 ${cachedLineNumber}`);
            return cachedLineNumber;
        }

        // 如果快取中沒有,遍歷所有線路的訊息查找包含此 UCID 的對話
        for (let lineNumber = 1; lineNumber <= 3; lineNumber++) {
            const messages = this.lineMessages[lineNumber];
            if (messages && messages.length > 0) {
                // 檢查這條線路是否有最近的訊息 (最後5分鐘內)
                const latestMessage = messages[messages.length - 1];
                if (latestMessage && latestMessage.timestamp) {
                    const messageTime = this.parseTimeString(latestMessage.timestamp);
                    const now = new Date();
                    const timeDiff = now - messageTime;

                    // 如果最後一條訊息在5分鐘內,認為這是目標線路
                    if (timeDiff < 300000) {  // 5分鐘 = 300000ms
                        console.log(`  💡 推測: 線路 ${lineNumber} (有最近的訊息)`);
                        this.ucidToLineMap.set(ucid, lineNumber);  // 記錄對應關係
                        return lineNumber;
                    }
                }
            }
        }

        // 如果找不到,返回第一線
        console.log(`  ⚠️ 找不到對應線路,使用第一線`);
        return 1;
    }

    // 解析時間字串 (HH:MM:SS 格式)
    parseTimeString(timeStr) {
        const now = new Date();
        const [hours, minutes, seconds] = timeStr.split(':').map(Number);
        now.setHours(hours, minutes, seconds, 0);
        return now;
    }

    // 格式化摘要文字（保留換行和格式）
    formatSummaryText(text) {
        if (!text) return '';
        // 將換行符轉換為 <br>，並保留空白
        return text
            .replace(/\n/g, '<br>')
            .replace(/\*\*(.*?)\*\*/g, '<strong>$1</strong>'); // 支援粗體標記
    }

    // 清除通話紀錄
    clearSttLog() {
        this.sttMessages = [];
        // 也清除所有線路的對話紀錄
        this.lineMessages = { 1: [], 2: [], 3: [] };
        if (this.isSttModalOpen) {
            this.renderSttMessages();
            this.updateTabIndicators();
        }
    }

    // 切換 STT 標籤頁
    switchSttTab(lineNumber) {
        console.log(`🔄 切換到第 ${lineNumber} 線標籤頁`);

        // 更新當前選中的線路編號
        this.currentSelectedLine = lineNumber;

        // 更新標籤頁樣式
        const tabs = this.shadowRoot.querySelectorAll('.stt-tab');
        tabs.forEach(tab => {
            const tabLineNumber = parseInt(tab.getAttribute('data-line'));
            if (tabLineNumber === lineNumber) {
                tab.classList.add('active');
            } else {
                tab.classList.remove('active');
            }
        });

        // 重新渲染對話內容
        this.renderSttMessages();
    }

    // 從 lineId 解析出線路編號（例如 "1420_line_1" -> 1）
    getLineNumberFromLineId(lineId) {
        if (!lineId) return 0;

        // 嘗試從 lineId 中提取線路編號
        // 支持格式: "1420_line_1", "1420_L1", "1420_line1" 等
        const match = lineId.match(/[_\-](?:line[_\-]?|L)(\d+)$/i);
        if (match) {
            return parseInt(match[1]);
        }

        // 如果無法解析，返回 0
        console.warn(`⚠️ 無法從 lineId "${lineId}" 解析線路編號`);
        return 0;
    }

    // 更新標籤頁指示器（顯示哪些線路有訊息）
    updateTabIndicators() {
        const tabs = this.shadowRoot.querySelectorAll('.stt-tab');
        tabs.forEach(tab => {
            const lineNumber = parseInt(tab.getAttribute('data-line'));
            const messages = this.lineMessages[lineNumber] || [];

            if (messages.length > 0) {
                tab.classList.add('has-messages');
            } else {
                tab.classList.remove('has-messages');
            }
        });
    }

    // 啟用 STT 視窗拖移功能
    enableSttWindowDragging() {
        const sttWindow = this.shadowRoot.getElementById('sttLogModal');
        const dragHandle = this.shadowRoot.getElementById('sttDragHandle');

        if (!sttWindow || !dragHandle) {
            console.warn('⚠️ STT 視窗或拖移把手未找到');
            return;
        }

        let isDragging = false;
        let currentX;  // 修正：原本拼錯成 currenagent
        let currentY;
        let initialX;
        let initialY;
        let xOffset = 0;
        let yOffset = 0;

        // 設定拖移游標樣式
        dragHandle.style.cursor = 'move';

        const handleMouseDown = (e) => {
            // 如果點擊的是關閉按鈕，不啟動拖移
            if (e.target.classList.contains('stt-close-btn') || e.target.closest('.stt-close-btn')) {
                return;
            }

            initialX = e.clientX - xOffset;  // 修正：原本拼錯成 e.clienagent
            initialY = e.clientY - yOffset;
            isDragging = true;
            dragHandle.style.cursor = 'grabbing';
            e.preventDefault();
        };

        const handleMouseMove = (e) => {
            if (isDragging) {
                e.preventDefault();
                currentX = e.clientX - initialX;  // 修正：原本拼錯成 currenagent
                currentY = e.clientY - initialY;
                xOffset = currentX;
                yOffset = currentY;

                // 修改：保持水平置中的同時進行拖移
                // translateX(-50%) 讓視窗置中，然後再加上拖移偏移
                sttWindow.style.transform = `translate(calc(-50% + ${currentX}px), ${currentY}px)`;
            }
        };

        const handleMouseUp = () => {
            if (isDragging) {
                isDragging = false;
                dragHandle.style.cursor = 'move';
            }
        };

        // 綁定事件到 drag handle
        dragHandle.addEventListener('mousedown', handleMouseDown);

        // 綁定 mousemove 和 mouseup 到 document（這樣拖移到外面也能繼續）
        document.addEventListener('mousemove', handleMouseMove);
        document.addEventListener('mouseup', handleMouseUp);

        console.log('✅ STT 視窗拖移功能已啟用');
    }
    
    disconnectedCallback() {
        console.log('🧹 Avaya Phone Web Component 已從 DOM 移除，執行清理');
        this.stopHeartbeat();
        this.stopAutoRefresh();
        
        // 清理防抖定時器
        if (this.refreshLinesTimeout) {
            clearTimeout(this.refreshLinesTimeout);
            this.refreshLinesTimeout = null;
        }
    }
}

// Register Web Component
customElements.define('avaya-phone', AvayaPhoneComponent);
console.log('✅ Avaya Phone Web Component 已註冊完成');