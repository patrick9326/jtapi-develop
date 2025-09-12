# 🎯 Avaya JTAPI 標準監聽服務 - 使用指南

## 📋 概述

本系統基於 **Avaya JTAPI 開發指南** 重構，提供穩定、標準化的電話監聽服務。主要特色：

- ✅ **標準 JTAPI 架構**: 使用 `CallListenerAdapter` 和 `ProviderListenerAdapter`
- ✅ **事件驅動設計**: 真正的事件監聽而非輪詢檢查
- ✅ **單一 Provider 管理**: 統一的連線管理和狀態追蹤
- ✅ **完整生命週期**: 正確的初始化、連線、監聽和清理
- ✅ **標準監聽功能**: Silent Monitor、Barge-in、Coach Mode

## 🏗️ 系統架構

```
StandardAvayaMonitorService          # 核心監聽服務
├── ProviderListenerImpl            # Provider 狀態監聽
├── CallListenerImpl                # 通話事件監聽
└── 連線管理和事件廣播

StandardMonitorOperationService     # 監聽操作服務  
├── Silent Monitor                  # 靜默監聽
├── Barge-in                       # 闖入通話
└── Coach Mode                     # 教練模式

StandardMonitorController           # REST API 控制層
└── 統一的監聽管理介面
```

## 🚀 快速開始

### 1. 配置設定

編輯 `application-avaya-monitor.properties`:

```properties
# Avaya AES Server 設定
avaya.aes.server=YOUR_AES_SERVER_IP
avaya.cti.user=YOUR_CTI_USER
avaya.cti.password=YOUR_CTI_PASSWORD

# 要監聽的分機
avaya.monitor.default.extensions=1420,1421,1422,1423
```

### 2. 啟動服務

```bash
# 使用特定配置啟動
java -jar your-app.jar --spring.profiles.active=avaya-monitor

# 或在 application.properties 中設定
spring.profiles.active=avaya-monitor
```

### 3. 初始化監聽服務

```bash
# 初始化標準監聽服務
curl -X POST http://localhost:8080/api/standard-monitor/initialize
```

### 4. 開始監聽分機

```bash
# 🎯 根據監督者權限自動監聽 (推薦)
curl -X POST "http://localhost:8080/api/standard-monitor/start-by-supervisor?supervisorId=2420"

# 單一分機監聽
curl -X POST "http://localhost:8080/api/standard-monitor/start-extension?extension=1420"

# 批量監聽
curl -X POST http://localhost:8080/api/standard-monitor/start-extensions \
  -H "Content-Type: application/json" \
  -d '{"extensions": ["1420", "1421", "1422"]}'
```

## 📡 API 參考

### 🔧 服務管理

#### 初始化服務
```http
POST /api/standard-monitor/initialize
```

**回應範例:**
```json
{
  "success": true,
  "message": "監聽服務初始化中...",
  "timestamp": 1640995200000
}
```

#### 查詢服務狀態
```http
GET /api/standard-monitor/status
```

**回應範例:**
```json
{
  "success": true,
  "providerReady": true,
  "monitoredExtensions": ["1420", "1421"],
  "activeMonitorSessions": 0,
  "providerState": "IN_SERVICE",
  "timestamp": 1640995200000
}
```

#### 健康檢查
```http
GET /api/standard-monitor/health
```

### 📞 分機監聽

#### 開始監聽單一分機
```http
POST /api/standard-monitor/start-extension?extension=1420
```

#### 停止監聽單一分機
```http
POST /api/standard-monitor/stop-extension?extension=1420
```

#### 批量開始監聽
```http
POST /api/standard-monitor/start-extensions
Content-Type: application/json

{
  "extensions": ["1420", "1421", "1422"]
}
```

#### 批量停止監聽
```http
POST /api/standard-monitor/stop-extensions
Content-Type: application/json

{
  "extensions": ["1420", "1421", "1422"]
}
```

#### 根據監督者權限開始監聽 ⭐
```http
POST /api/standard-monitor/start-by-supervisor?supervisorId=2420
```

**回應範例:**
```json
{
  "success": true,
  "message": "監督者 2420 的監聽啟動結果:\n- 1420: 監聽啟動成功\n- 1421: 監聽啟動成功\n\n總結: 成功監聽 2/2 個分機",
  "supervisorId": "2420",
  "timestamp": 1640995200000
}
```

#### 根據監督者權限停止監聽 ⭐
```http
POST /api/standard-monitor/stop-by-supervisor?supervisorId=2420
```

#### 查詢監督者監聽狀態 ⭐
```http
GET /api/standard-monitor/supervisor-status?supervisorId=2420
```

**回應範例:**
```json
{
  "success": true,
  "supervisorId": "2420",
  "providerReady": true,
  "authorizedExtensions": ["1420", "1421"],
  "authorizedCount": 2,
  "monitoringExtensions": ["1420"],
  "monitoringCount": 1,
  "notMonitoringExtensions": ["1421"],
  "notMonitoringCount": 1,
  "timestamp": 1640995200000
}
```

#### 停止所有監聽
```http
POST /api/standard-monitor/stop-all
```

## 🎯 監聽操作 (進階功能)

### 靜默監聽 (Silent Monitor)

**特色**: 監督者可以聽到通話但通話雙方不會察覺  
**權限**: 自動檢查資料庫中的監聽權限

```http
POST /api/monitor-operations/silent-monitor
Content-Type: application/json

{
  "supervisorExtension": "2420",
  "targetExtension": "1420"
}
```

### 闖入通話 (Barge-in)

**特色**: 監督者加入通話，形成三方通話  
**權限**: 自動檢查資料庫中的監聽權限

```http
POST /api/monitor-operations/barge-in
Content-Type: application/json

{
  "supervisorExtension": "2420", 
  "targetExtension": "1420"
}
```

### 教練模式 (Coach Mode)

**特色**: 只有 Agent 能聽到監督者，客戶聽不到  
**權限**: 自動檢查資料庫中的監聽權限

```http
POST /api/monitor-operations/coach-mode
Content-Type: application/json

{
  "supervisorExtension": "2420",
  "targetExtension": "1420"
}
```

### 停止監聽操作

```http
POST /api/monitor-operations/stop
Content-Type: application/json

{
  "supervisorExtension": "2420",
  "targetExtension": "1420"  // 可選，不提供則停止所有
}
```

## 📊 事件和通知

### SSE 事件流

監聽服務會透過 SSE 廣播以下事件:

#### Provider 狀態事件
```javascript
{
  "type": "provider_status",
  "status": "connected|disconnected", 
  "message": "Provider 連線成功",
  "timestamp": 1640995200000
}
```

#### 通話狀態事件
```javascript
{
  "type": "call_status",
  "extension": "1420",
  "status": "active|ended|ringing|connected|disconnected",
  "callId": "Call_12345",
  "timestamp": 1640995200000
}
```

#### 監聽操作事件
```javascript
{
  "eventType": "silent_monitor_started|barge_in_started|coach_mode_started|monitor_operation_stopped",
  "sessionId": "1001->1420-1640995200000",
  "supervisorExtension": "1001",
  "targetExtension": "1420", 
  "monitorType": "SILENT_MONITOR",
  "timestamp": 1640995200000
}
```

### JavaScript 客戶端範例

```javascript
// 連接 SSE 事件流
const eventSource = new EventSource('/api/sse/connect?extension=1001');

// 監聽 Provider 狀態
eventSource.addEventListener('provider_status', function(event) {
  const data = JSON.parse(event.data);
  console.log('Provider 狀態:', data.status);
  updateProviderStatus(data.status);
});

// 監聽通話事件  
eventSource.addEventListener('call_status_change', function(event) {
  const data = JSON.parse(event.data);
  console.log('通話狀態變化:', data);
  updateCallDisplay(data.extension, data.status);
});

// 監聽監聽操作事件
eventSource.addEventListener('monitor_event', function(event) {
  const data = JSON.parse(event.data);
  console.log('監聽操作:', data.eventType);
  updateMonitorDisplay(data);
});
```

## 🛠️ 故障排除

### 常見問題

#### 1. Provider 連線失敗
```
錯誤: Provider 連線失敗
原因: AES Server 地址或認證資訊不正確
解決: 檢查 avaya.aes.server, avaya.cti.user, avaya.cti.password 設定
```

#### 2. 分機監聽啟動失敗
```
錯誤: 監聽分機失敗: Address not found
原因: 分機號碼不存在或未註冊
解決: 確認分機號碼正確且已在 Avaya 系統中註冊
```

#### 3. 監聽操作無效
```
錯誤: 監聽操作失敗  
原因: 目標分機沒有活躍通話
解決: 確保目標分機有進行中的通話才執行監聽操作
```

### 除錯模式

啟用詳細日誌:

```properties
logging.level.com.example.jtapi_develop.service=DEBUG
logging.level.javax.telephony=DEBUG
```

### 監控指令

```bash
# 查看服務狀態
curl http://localhost:8080/api/standard-monitor/health

# 查看活躍監聽會話
curl http://localhost:8080/api/monitor-operations/active-sessions

# 重新初始化服務
curl -X POST http://localhost:8080/api/standard-monitor/initialize
```

## 🔄 與原系統比較

| 特色 | 原系統 | 標準系統 |
|-----|--------|----------|
| 架構 | 功能代碼 (`#99`, `#98`) | 標準 JTAPI API |
| 事件處理 | 輪詢檢查 | 事件監聽器 |
| Provider 管理 | 多個獨立 Provider | 單一統一 Provider |  
| 狀態管理 | 本地快取 | Avaya Server 狀態 |
| 錯誤處理 | 基本重試 | 完整生命週期管理 |
| 可維護性 | 中等 | 高 |
| 穩定性 | 中等 | 高 |

## 🚀 升級路徑

### 1. 測試新系統

```bash
# 平行運行測試
java -jar app.jar --server.port=8081 --spring.profiles.active=avaya-monitor
```

### 2. 逐步遷移

1. 先測試基本監聽功能
2. 驗證事件接收正常
3. 測試監聽操作功能
4. 完全切換到新系統

### 3. 備份舊系統

保留原始 `MonitorService.java` 作為備份，需要時可快速回滾。

## 📝 開發指南

### 擴展監聽功能

1. 在 `StandardMonitorOperationService` 中新增方法
2. 在 `CallListenerImpl` 中處理新的事件類型  
3. 在 Controller 中提供對應的 API 端點
4. 更新事件廣播邏輯

### 自訂事件處理

```java
@Override
public void callActive(CallEvent event) {
    Call call = event.getCall();
    
    // 自訂邏輯
    if (isImportantCall(call)) {
        sendAlertNotification(call);
    }
    
    // 標準處理
    broadcastCallStatusChange(extensionNumber, "active", call);
}
```

## 🎉 總結

標準 Avaya JTAPI 監聽服務提供了：

- 📈 **更高穩定性**: 遵循 JTAPI 標準實作
- 🔧 **更易維護**: 清晰的架構和完整的文件
- ⚡ **更好效能**: 事件驅動而非輪詢機制
- 🛡️ **更強錯誤處理**: 完整的生命週期管理
- 📊 **完整監控**: 詳細的狀態追蹤和事件通知

建議在測試環境充分驗證後，逐步遷移到新的標準系統。