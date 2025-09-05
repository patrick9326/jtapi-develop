/**
 * Avaya Phone Plugin - 獨立的電話系統插件
 * 可以嵌入到任何網頁中使用
 */

class AvayaPhonePlugin {
    constructor(containerId, options = {}) {
        this.containerId = containerId;
        this.container = document.getElementById(containerId);
        this.options = {
            width: options.width || '350px',
            height: options.height || '450px',
            apiBase: options.apiBase || '',
            ...options
        };
        
        this.isLoggedIn = false;
        this.currentExtension = null;
        
        this.init();
    }
    
    init() {
        if (!this.container) {
            console.error('Container not found:', this.containerId);
            return;
        }
        
        this.createPluginHTML();
        this.bindEvents();
        this.setupStyles();
    }
    
    createPluginHTML() {
        this.container.innerHTML = `
            <div class="avaya-phone-plugin" id="avaya-plugin-${this.containerId}">
                <div class="login-section" id="login-section">
                    <h3>Avaya Phone System</h3>
                    <div class="form-group">
                        <label>分機號碼:</label>
                        <input type="text" id="extension" placeholder="例如: 1420" value="ctiuser">
                    </div>
                    <div class="form-group">
                        <label>Agent ID:</label>
                        <input type="text" id="password" placeholder="例如: 2420" value="2420">
                    </div>
                    <button class="plugin-btn login-btn" id="loginBtn">登入</button>
                </div>
                
                <div class="phone-section" id="phone-section" style="display: none;">
                    <div class="phone-header">
                        <h3>分機: <span id="current-extension"></span></h3>
                        <button class="plugin-btn logout-btn" id="logoutBtn">登出</button>
                    </div>
                    
                    <div class="phone-controls">
                        <div class="dial-pad">
                            <input type="text" id="dial-number" placeholder="輸入電話號碼">
                            <button class="plugin-btn call-btn" id="callBtn">撥號</button>
                        </div>
                        
                        <div class="call-controls">
                            <button class="plugin-btn" id="holdBtn">保留</button>
                            <button class="plugin-btn" id="unholdBtn">取消保留</button>
                            <button class="plugin-btn hangup-btn" id="hangupBtn">掛斷</button>
                        </div>
                        
                        <div class="status-display">
                            <div class="status-item">
                                狀態: <span id="phone-status">閒置</span>
                            </div>
                        </div>
                    </div>
                </div>
                
                <div class="error-message" id="error-message" style="display: none;"></div>
            </div>
        `;
    }
    
    setupStyles() {
        const styleId = 'avaya-phone-plugin-styles';
        if (document.getElementById(styleId)) return;
        
        const style = document.createElement('style');
        style.id = styleId;
        style.textContent = `
            .avaya-phone-plugin {
                width: ${this.options.width};
                height: ${this.options.height};
                border: 1px solid #ddd;
                border-radius: 8px;
                background: white;
                box-shadow: 0 2px 8px rgba(0,0,0,0.1);
                padding: 15px;
                font-family: 'Microsoft JhengHei', Arial, sans-serif;
                overflow-y: auto;
                font-size: 14px;
            }
            
            .avaya-phone-plugin h3 {
                margin: 0 0 10px 0;
                color: #333;
                text-align: center;
                font-size: 16px;
            }
            
            .avaya-phone-plugin .form-group {
                margin-bottom: 12px;
            }
            
            .avaya-phone-plugin label {
                display: block;
                margin-bottom: 5px;
                color: #555;
                font-weight: 500;
            }
            
            .avaya-phone-plugin input {
                width: 100%;
                padding: 8px 12px;
                border: 1px solid #ddd;
                border-radius: 4px;
                font-size: 14px;
                box-sizing: border-box;
            }
            
            .avaya-phone-plugin .plugin-btn {
                padding: 8px 16px;
                border: none;
                border-radius: 4px;
                cursor: pointer;
                font-size: 14px;
                margin: 2px;
                transition: background-color 0.3s;
            }
            
            .avaya-phone-plugin .login-btn {
                background: #007bff;
                color: white;
                width: 100%;
            }
            
            .avaya-phone-plugin .login-btn:hover {
                background: #0056b3;
            }
            
            .avaya-phone-plugin .logout-btn {
                background: #dc3545;
                color: white;
            }
            
            .avaya-phone-plugin .logout-btn:hover {
                background: #c82333;
            }
            
            .avaya-phone-plugin .call-btn {
                background: #28a745;
                color: white;
                width: 100%;
                margin-top: 5px;
            }
            
            .avaya-phone-plugin .call-btn:hover {
                background: #218838;
            }
            
            .avaya-phone-plugin .hangup-btn {
                background: #dc3545;
                color: white;
            }
            
            .avaya-phone-plugin .hangup-btn:hover {
                background: #c82333;
            }
            
            .phone-header {
                display: flex;
                justify-content: space-between;
                align-items: center;
                margin-bottom: 20px;
                padding-bottom: 10px;
                border-bottom: 1px solid #eee;
            }
            
            .phone-controls {
                space-y: 15px;
            }
            
            .dial-pad {
                margin-bottom: 15px;
            }
            
            .call-controls {
                text-align: center;
                margin-bottom: 15px;
            }
            
            .status-display {
                background: #f8f9fa;
                padding: 10px;
                border-radius: 4px;
                border: 1px solid #e9ecef;
            }
            
            .status-item {
                margin: 5px 0;
                font-size: 14px;
            }
            
            .error-message {
                background: #f8d7da;
                color: #721c24;
                padding: 10px;
                border-radius: 4px;
                border: 1px solid #f5c6cb;
                margin-top: 10px;
            }
        `;
        
        document.head.appendChild(style);
    }
    
    bindEvents() {
        const loginBtn = this.container.querySelector('#loginBtn');
        const logoutBtn = this.container.querySelector('#logoutBtn');
        const callBtn = this.container.querySelector('#callBtn');
        const holdBtn = this.container.querySelector('#holdBtn');
        const unholdBtn = this.container.querySelector('#unholdBtn');
        const hangupBtn = this.container.querySelector('#hangupBtn');
        
        loginBtn?.addEventListener('click', () => this.login());
        logoutBtn?.addEventListener('click', () => this.logout());
        callBtn?.addEventListener('click', () => this.makeCall());
        holdBtn?.addEventListener('click', () => this.holdCall());
        unholdBtn?.addEventListener('click', () => this.unholdCall());
        hangupBtn?.addEventListener('click', () => this.hangupCall());
        
        // Enter key support
        this.container.querySelector('#extension')?.addEventListener('keypress', (e) => {
            if (e.key === 'Enter') this.login();
        });
        
        this.container.querySelector('#password')?.addEventListener('keypress', (e) => {
            if (e.key === 'Enter') this.login();
        });
        
        this.container.querySelector('#dial-number')?.addEventListener('keypress', (e) => {
            if (e.key === 'Enter') this.makeCall();
        });
    }
    
    async login() {
        const extension = this.container.querySelector('#extension').value;
        const password = this.container.querySelector('#password').value;
        
        if (!extension || !password) {
            this.showError('請輸入分機號碼和密碼');
            return;
        }
        
        try {
            // 第一步：授權登入 (License API)
            console.log('正在申請授權...');
            const licenseResponse = await fetch('/api/license/login', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ userId: password }) // 使用密碼作為 userId/agentId
            });

            if (!licenseResponse.ok) {
                const errorText = await licenseResponse.text();
                throw new Error('授權失敗: ' + errorText);
            }

            const licenseResult = await licenseResponse.text();
            if (licenseResult.includes('成功') || licenseResult.includes('Login successful')) {
                console.log('授權成功');
                
                // 第二步：CTI 登入
                const ctiResponse = await fetch('/api/unified-phone/login', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ extension: extension, password: 'Avaya123!' })
                });
                
                const ctiResult = await ctiResponse.text();
                console.log('CTI 登入結果:', ctiResult);
                
                // 第三步：Agent 登入
                const agentResponse = await fetch('/api/agent/login', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({
                        extension: extension,
                        agentId: password
                    })
                });
                
                const agentResult = await agentResponse.text();
                console.log('Agent 登入結果:', agentResult);
                
                if (agentResult.includes('成功') || agentResult.includes('Login successful')) {
                    this.isLoggedIn = true;
                    this.currentExtension = extension;
                    this.showPhoneInterface();
                    this.hideError();
                    this.updateStatus('已登入');
                } else {
                    this.showError(agentResult || 'Agent 登入失敗');
                }
            } else {
                this.showError(licenseResult || '授權失敗');
            }
        } catch (error) {
            this.showError('登入失敗: ' + error.message);
        }
    }
    
    async logout() {
        try {
            const response = await fetch(`/api/unified-phone/cleanup?ext=${this.currentExtension}`);
            this.isLoggedIn = false;
            this.currentExtension = null;
            this.showLoginInterface();
            this.hideError();
        } catch (error) {
            this.showError('登出失敗: ' + error.message);
        }
    }
    
    async makeCall() {
        const number = this.container.querySelector('#dial-number').value;
        if (!number) {
            this.showError('請輸入電話號碼');
            return;
        }
        
        try {
            const response = await fetch(`/api/unified-phone/dial?ext=${this.currentExtension}&number=${number}`, {
                method: 'GET'
            });
            const result = await response.text();
            
            if (response.ok && (result.includes('成功') || result.includes('successful'))) {
                this.updateStatus('撥號中');
                this.hideError();
            } else {
                this.showError(result || '撥號失敗');
            }
        } catch (error) {
            this.showError('撥號失敗: ' + error.message);
        }
    }
    
    async holdCall() {
        try {
            const response = await fetch(`/api/unified-phone/hold?ext=${this.currentExtension}`);
            const result = await response.text();
            
            if (response.ok) {
                this.updateStatus('保留中');
                this.hideError();
            } else {
                this.showError(result || '保留失敗');
            }
        } catch (error) {
            this.showError('保留失敗: ' + error.message);
        }
    }
    
    async unholdCall() {
        try {
            const response = await fetch(`/api/unified-phone/unhold?ext=${this.currentExtension}`);
            const result = await response.text();
            
            if (response.ok) {
                this.updateStatus('通話中');
                this.hideError();
            } else {
                this.showError(result || '取消保留失敗');
            }
        } catch (error) {
            this.showError('取消保留失敗: ' + error.message);
        }
    }
    
    async hangupCall() {
        try {
            const response = await fetch(`/api/unified-phone/hangup?ext=${this.currentExtension}`);
            const result = await response.text();
            
            if (response.ok) {
                this.updateStatus('閒置');
                this.container.querySelector('#dial-number').value = '';
                this.hideError();
            } else {
                this.showError(result || '掛斷失敗');
            }
        } catch (error) {
            this.showError('掛斷失敗: ' + error.message);
        }
    }
    
    showLoginInterface() {
        this.container.querySelector('#login-section').style.display = 'block';
        this.container.querySelector('#phone-section').style.display = 'none';
    }
    
    showPhoneInterface() {
        this.container.querySelector('#login-section').style.display = 'none';
        this.container.querySelector('#phone-section').style.display = 'block';
        this.container.querySelector('#current-extension').textContent = this.currentExtension;
    }
    
    updateStatus(status) {
        this.container.querySelector('#phone-status').textContent = status;
    }
    
    showError(message) {
        const errorDiv = this.container.querySelector('#error-message');
        errorDiv.textContent = message;
        errorDiv.style.display = 'block';
    }
    
    hideError() {
        this.container.querySelector('#error-message').style.display = 'none';
    }
    
    // 公共方法：獲取當前狀態
    getStatus() {
        return {
            isLoggedIn: this.isLoggedIn,
            extension: this.currentExtension,
            status: this.container.querySelector('#phone-status')?.textContent || '未知'
        };
    }
    
    // 公共方法：設置回調函數
    onStatusChange(callback) {
        this.statusChangeCallback = callback;
    }
}

// 全域輔助函數
window.createAvayaPhonePlugin = function(containerId, options) {
    return new AvayaPhonePlugin(containerId, options);
};