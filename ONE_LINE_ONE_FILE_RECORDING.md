# One Line One File Recording - 使用說明

## 概述

這個錄音系統實現了「一條線路，一個檔案，Hold 期間不切分」的功能。每條線路（L1/L2/L3）在整個通話期間維持一個連續的 PCM 檔案，Hold/Resume 時不會創建新檔案。

## 核心特性

1. **直接寫入硬碟**：使用 `FileOutputStream` 以 Append 模式直接寫入 PCM 檔案
2. **Hold 期間不切分**：Hold 時暫停寫入，Resume 時繼續寫入同一檔案
3. **線路獨立管理**：每條線路（L1/L2/L3）有自己的錄音會話和檔案
4. **自動轉換**：錄音結束後自動將 PCM 轉換為 WAV 格式

## 系統架構

### 1. TutorialSpeaker (媒體處理層)
- **位置**: `src/main/java/com/example/jtapi_develop/media/TutorialSpeaker.java`
- **功能**:
  - 接收來自 DMCC 的 G.711 音訊數據
  - 轉換為 16-bit PCM 格式
  - 直接寫入硬碟的 PCM 檔案（Append 模式）
  - 支援 pause/resume 控制

- **關鍵方法**:
  ```java
  startRecording(String lineId, String recordingId, String pcmFilePath)
  pauseRecording()
  resumeRecording()
  stopRecording()
  ```

### 2. CallRecordingManager (會話管理層)
- **位置**: `src/main/java/com/example/jtapi_develop/CallRecordingManager.java`
- **功能**:
  - 管理多個線路的錄音會話
  - 創建臨時 PCM 檔案目錄
  - 錄音結束後轉換 PCM 為 WAV
  - 清理臨時檔案

### 3. RecordingController (API 層)
- **位置**: `src/main/java/com/example/jtapi_develop/RecordingController.java`
- **功能**:
  - 提供 RESTful API 控制錄音
  - 支援 start/stop/pause/resume 操作
  - 查詢錄音狀態

## 檔案結構

```
recording/
├── tmp/                    # 臨時目錄（錄音中）
│   ├── 1420_L1/
│   │   └── audio.pcm      # 線路 L1 的 PCM 檔案
│   ├── 1420_L2/
│   │   └── audio.pcm      # 線路 L2 的 PCM 檔案
│   └── 1420_L3/
│       └── audio.pcm      # 線路 L3 的 PCM 檔案
└── wav/                    # 最終 WAV 檔案
    ├── 1420_L1_20250113_143052.wav
    ├── 1420_L2_20250113_143155.wav
    └── 1420_L3_20250113_143301.wav
```

## API 使用說明

### 1. 開始錄音

**端點**: `POST /api/recording/start`

**請求體**:
```json
{
  "extension": "1420",
  "lineId": "1420_L1",
  "recordingId": "rec_20250113_001"
}
```

**回應**:
```json
{
  "status": "success",
  "message": "Recording started",
  "lineId": "1420_L1",
  "pcmFilePath": "C:\\jtapi-develop\\recording\\tmp\\1420_L1\\audio.pcm"
}
```

**測試命令**:
```bash
curl -X POST http://localhost:8080/api/recording/start \
  -H "Content-Type: application/json" \
  -d "{\"extension\":\"1420\",\"lineId\":\"1420_L1\",\"recordingId\":\"rec_001\"}"
```

### 2. 暫停錄音（Hold）

**端點**: `POST /api/recording/pause`

**請求體**:
```json
{
  "lineId": "1420_L1"
}
```

**測試命令**:
```bash
curl -X POST http://localhost:8080/api/recording/pause \
  -H "Content-Type: application/json" \
  -d "{\"lineId\":\"1420_L1\"}"
```

### 3. 恢復錄音（Resume）

**端點**: `POST /api/recording/resume`

**請求體**:
```json
{
  "lineId": "1420_L1"
}
```

**測試命令**:
```bash
curl -X POST http://localhost:8080/api/recording/resume \
  -H "Content-Type: application/json" \
  -d "{\"lineId\":\"1420_L1\"}"
```

### 4. 停止錄音

**端點**: `POST /api/recording/stop`

**請求體**:
```json
{
  "lineId": "1420_L1",
  "recordingId": "rec_20250113_001"
}
```

**回應**:
```json
{
  "status": "success",
  "message": "Recording stopped and saved",
  "lineId": "1420_L1"
}
```

**測試命令**:
```bash
curl -X POST http://localhost:8080/api/recording/stop \
  -H "Content-Type: application/json" \
  -d "{\"lineId\":\"1420_L1\",\"recordingId\":\"rec_001\"}"
```

### 5. 查詢錄音狀態

**端點**: `GET /api/recording/status?lineId=1420_L1`

**回應**:
```json
{
  "status": "success",
  "lineId": "1420_L1",
  "isRecording": true,
  "pcmFilePath": "C:\\jtapi-develop\\recording\\tmp\\1420_L1\\audio.pcm"
}
```

**測試命令**:
```bash
curl -X GET "http://localhost:8080/api/recording/status?lineId=1420_L1"
```

### 6. 停止所有錄音

**端點**: `POST /api/recording/stop-all`

**測試命令**:
```bash
curl -X POST http://localhost:8080/api/recording/stop-all
```

## 使用流程

### 情境 1: 單線路通話（無 Hold）

```
1. 來電響鈴 → 摘機接聽
2. 開始錄音: POST /api/recording/start
   - lineId: "1420_L1"
   - 創建: recording/tmp/1420_L1/audio.pcm
3. 通話中...
   - PCM 數據持續寫入 audio.pcm
4. 掛斷
5. 停止錄音: POST /api/recording/stop
   - 轉換: recording/wav/1420_L1_20250113_143052.wav
   - 清理: recording/tmp/1420_L1/audio.pcm
```

### 情境 2: 單線路通話（含 Hold/Resume）

```
1. 來電響鈴 → 摘機接聽
2. 開始錄音: POST /api/recording/start
   - lineId: "1420_L1"
   - 創建: recording/tmp/1420_L1/audio.pcm
3. 通話中...（0-30秒）
   - PCM 數據寫入 audio.pcm
4. Hold 按鈕
5. 暫停錄音: POST /api/recording/pause
   - 停止寫入，但檔案保持開啟
6. Hold 期間...（30-60秒）
   - 不寫入數據
7. Resume 按鈕
8. 恢復錄音: POST /api/recording/resume
   - 繼續寫入同一檔案 audio.pcm
9. 通話中...（60-90秒）
   - PCM 數據繼續寫入 audio.pcm（Append）
10. 掛斷
11. 停止錄音: POST /api/recording/stop
    - 轉換: recording/wav/1420_L1_20250113_143052.wav
    - WAV 檔案包含 0-30秒 + 60-90秒 的連續音訊
    - Hold 期間（30-60秒）沒有數據，呈現靜音
```

### 情境 3: 多線路通話（L1 + L2 同時）

```
1. L1 來電 → 摘機接聽
2. 開始錄音 L1: POST /api/recording/start
   - lineId: "1420_L1"
   - 創建: recording/tmp/1420_L1/audio.pcm
3. L1 通話中...
4. L2 來電 → 按 L2 接聽（L1 自動 Hold）
5. 暫停錄音 L1: POST /api/recording/pause
6. 開始錄音 L2: POST /api/recording/start
   - lineId: "1420_L2"
   - 創建: recording/tmp/1420_L2/audio.pcm
7. L2 通話中...（L1 Hold）
8. 按 L1 切回（L2 自動 Hold）
9. 暫停錄音 L2: POST /api/recording/pause
10. 恢復錄音 L1: POST /api/recording/resume
11. L1 通話繼續...（L2 Hold）
12. L1 掛斷
13. 停止錄音 L1: POST /api/recording/stop
    - 轉換: recording/wav/1420_L1_20250113_143052.wav
14. 切換到 L2
15. 恢復錄音 L2: POST /api/recording/resume
16. L2 通話繼續...
17. L2 掛斷
18. 停止錄音 L2: POST /api/recording/stop
    - 轉換: recording/wav/1420_L2_20250113_143155.wav
```

## 與 Softphone 整合

如果您使用的是 DMCC Softphone（外部進程模式），需要在 Softphone 的 MediaControlListener 中調用這些 API：

```java
// 在 MediaStartEvent 中
public void mediaStarted(MediaStartEvent startEvent) {
    // 現有的 audio.start() 邏輯...

    // 取得 TutorialSpeaker 實例
    if (speaker instanceof TutorialSpeaker) {
        TutorialSpeaker tutorialSpeaker = (TutorialSpeaker) speaker;

        // 調用 startRecording
        String lineId = extension + "_L1"; // 根據實際線路決定
        String recordingId = "rec_" + System.currentTimeMillis();
        String pcmFilePath = "C:\\jtapi-develop\\recording\\tmp\\" + lineId + "\\audio.pcm";

        tutorialSpeaker.startRecording(lineId, recordingId, pcmFilePath);
    }
}

// 在 MediaStopEvent 中
public void mediaStopped(MediaStopEvent stopEvent) {
    // 現有的 audio.stop() 邏輯...

    // TutorialSpeaker.close() 會自動處理暫停
    // 不需要額外處理
}
```

## 重要注意事項

1. **MediaStopEvent ≠ 掛斷**
   - MediaStopEvent 可能是 Hold、轉接、會議等操作
   - 因此 TutorialSpeaker.close() 只暫停，不關閉檔案
   - 只有明確調用 stopRecording() 才會關閉檔案並轉換為 WAV

2. **檔案路徑必須是絕對路徑**
   - CallRecordingManager 提供的路徑已經是絕對路徑
   - 不需要手動轉換

3. **線路 ID 命名規則**
   - 格式: `{extension}_{lineNumber}`
   - 例如: `1420_L1`, `1420_L2`, `1420_L3`

4. **並發安全**
   - CallRecordingManager 使用 ConcurrentHashMap
   - 可以安全處理多線路並發錄音

5. **錯誤處理**
   - 如果 PCM 檔案為空，不會生成 WAV
   - 轉換失敗時會記錄錯誤日誌

## 測試步驟

### 1. 啟動應用程式

```bash
./mvnw.cmd spring-boot:run
```

### 2. 測試基本錄音

```bash
# 開始錄音
curl -X POST http://localhost:8080/api/recording/start \
  -H "Content-Type: application/json" \
  -d "{\"extension\":\"1420\",\"lineId\":\"1420_L1\",\"recordingId\":\"test_001\"}"

# 查詢狀態
curl -X GET "http://localhost:8080/api/recording/status?lineId=1420_L1"

# 停止錄音
curl -X POST http://localhost:8080/api/recording/stop \
  -H "Content-Type: application/json" \
  -d "{\"lineId\":\"1420_L1\",\"recordingId\":\"test_001\"}"

# 檢查 WAV 檔案
dir recording\wav\
```

### 3. 測試 Pause/Resume

```bash
# 開始錄音
curl -X POST http://localhost:8080/api/recording/start \
  -H "Content-Type: application/json" \
  -d "{\"extension\":\"1420\",\"lineId\":\"1420_L1\",\"recordingId\":\"test_002\"}"

# 暫停錄音
curl -X POST http://localhost:8080/api/recording/pause \
  -H "Content-Type: application/json" \
  -d "{\"lineId\":\"1420_L1\"}"

# 恢復錄音
curl -X POST http://localhost:8080/api/recording/resume \
  -H "Content-Type: application/json" \
  -d "{\"lineId\":\"1420_L1\"}"

# 停止錄音
curl -X POST http://localhost:8080/api/recording/stop \
  -H "Content-Type: application/json" \
  -d "{\"lineId\":\"1420_L1\",\"recordingId\":\"test_002\"}"
```

## 未來改進方向

1. **自動與 UnifiedPhone 整合**
   - 監聽 Hold/Resume 事件自動調用 pause/resume
   - 監聽 Hangup 事件自動調用 stop

2. **支援多聲道混音**
   - 將 TX 和 RX 合併為立體聲 WAV
   - 左聲道 = RX（對方），右聲道 = TX（本地）

3. **支援其他音訊格式**
   - MP3 壓縮
   - OGG Vorbis

4. **錄音元數據管理**
   - 記錄通話時長、參與者、Hold 次數等
   - 儲存到資料庫

5. **即時監聽**
   - WebSocket 串流
   - 即時播放正在錄音的音訊

## 技術細節

### PCM 格式規格

- **取樣率**: 8000 Hz
- **位元深度**: 16-bit
- **聲道**: 單聲道 (Mono)
- **編碼**: Signed Little Endian
- **每秒位元率**: 128 kbps

### WAV 格式規格

- **容器**: RIFF WAV
- **音訊格式**: PCM
- **取樣率**: 8000 Hz
- **位元深度**: 16-bit
- **聲道**: 單聲道 (Mono)

### Append 模式寫入

```java
// Append 模式：後續寫入會接續在檔案末尾
FileOutputStream fos = new FileOutputStream(file, true);

// 第一次寫入: [Data1]
// 第二次寫入: [Data1][Data2]
// 第三次寫入: [Data1][Data2][Data3]
```

## 故障排除

### 問題 1: PCM 檔案為空

**可能原因**:
- 沒有收到 MediaStartEvent
- TutorialSpeaker.write() 沒有被調用
- isPaused 狀態錯誤

**解決方法**:
- 檢查 Softphone 是否正確註冊
- 確認 MediaControlListener 是否添加
- 查看日誌確認 write() 是否被調用

### 問題 2: WAV 檔案無法播放

**可能原因**:
- PCM 數據損壞
- 音訊格式不匹配

**解決方法**:
- 檢查 PCM 檔案大小是否合理
- 使用 Audacity 嘗試匯入 RAW PCM 數據
- 參數: 8000 Hz, 16-bit, Mono, Signed Little Endian

### 問題 3: Hold 後音訊切分了

**可能原因**:
- 沒有正確調用 pause/resume API
- Softphone 的 close() 方法關閉了檔案串流

**解決方法**:
- 確認 TutorialSpeaker.close() 的新邏輯生效
- 檢查是否正確識別 One Line One File 模式
- 查看 pcmStream 是否為 null

## 重要修復：音訊污染問題 (2025-10-13)

### 問題描述

**症狀**: 新通話的錄音檔案開頭包含舊通話的音訊片段。

### 根本原因

當為某條線路（例如 `1420_L1`）開始新的錄音會話時，系統執行以下步驟：

1. `CallRecordingManager.startRecording()` 被調用
2. 在第 69 行（舊版），`Files.deleteIfExists(pcmFilePath)` 嘗試刪除舊的 `audio.pcm` 檔案
3. **關鍵問題**: 如果 Softphone 外部進程仍持有該檔案的檔案句柄，在 Windows 上刪除會靜默失敗
4. `TutorialSpeaker.startRecording()` 以 `FileOutputStream(pcmFile, true)`（APPEND 模式）打開檔案
5. 由於檔案未被刪除，新的音訊數據被**追加**到舊音訊數據後面
6. 結果：最終的 WAV 檔案包含 `[舊通話音訊][新通話音訊]`

### 為什麼會發生

- **Windows 檔案鎖定**: Windows 阻止刪除正在被其他進程使用的檔案
- **非同步進程清理**: Softphone 外部進程（DMCC）可能尚未釋放檔案句柄
- **缺少驗證**: 原始代碼沒有驗證刪除操作是否成功就繼續執行

### 解決方案實現

#### 修復位置
**檔案**: `c:\jtapi-develop\src\main\java\com\example\jtapi_develop\CallRecordingManager.java`
**方法**: `startRecording(String extension, String lineId, String recordingId)`
**行數**: 68-127

#### 修復策略
實現了**帶有備用方案的強健重試機制**，確保在新錄音開始前清理舊的 PCM 檔案：

```java
// *** 關鍵修復：帶有重試機制的強制刪除舊 PCM 檔案 ***
if (Files.exists(pcmFilePath)) {
    boolean deleted = false;
    int maxRetries = 5;

    for (int i = 0; i < maxRetries && !deleted; i++) {
        try {
            Files.delete(pcmFilePath);
            deleted = true;
        } catch (IOException deleteEx) {
            // 重試前等待 200ms（檔案可能被鎖定）
            Thread.sleep(200);

            // 在第 4 次嘗試時，強制垃圾回收
            if (i == maxRetries - 2) {
                System.gc();
                Thread.sleep(300);
            }
        }
    }

    // 最終驗證
    if (Files.exists(pcmFilePath)) {
        // 最後手段：將檔案截斷為 0 位元組
        Files.write(pcmFilePath, new byte[0]);
    }
}
```

#### 修復特性

1. **重試迴圈（5 次嘗試）**
   - 最多嘗試刪除檔案 5 次
   - 每次嘗試之間等待 200ms，讓外部進程有機會釋放檔案句柄

2. **觸發垃圾回收**
   - 在第 4 次嘗試時，調用 `System.gc()` 強制清理任何懸掛的 Java 檔案句柄
   - GC 後額外等待 300ms，讓作業系統處理檔案解鎖

3. **備用截斷方案**
   - 如果所有重試後刪除仍失敗，**將檔案截斷為 0 位元組**
   - 這確保即使檔案無法刪除，也不會包含舊音訊數據
   - 使用 `Files.write(pcmFilePath, new byte[0])` 即使在鎖定的檔案上也能工作

4. **全面的日誌記錄**
   - 記錄刪除嘗試前的檔案大小
   - 記錄每次重試嘗試和失敗原因
   - 記錄最終結果（成功/失敗/截斷）
   - 使用 SLF4J logger 進行生產就緒的日誌記錄

#### 測試程序

要驗證修復是否有效：

1. **開始第一次通話**
   ```bash
   curl "http://localhost:8080/api/unified-phone/dial?ext=1420&number=1014"
   ```
   - 讓它錄音 10 秒
   - 掛斷

2. **立即開始第二次通話**（1 秒內）
   ```bash
   curl "http://localhost:8080/api/unified-phone/dial?ext=1420&number=1024"
   ```
   - 讓它錄音 10 秒
   - 掛斷

3. **檢查 WAV 檔案**
   - 打開 `recording/wav/` 資料夾
   - 在音訊編輯器中打開第二個 WAV 檔案
   - **預期結果**: 只包含第二次通話的音訊
   - **舊行為**: 會包含 [第一次通話音訊][第二次通話音訊]

#### 日誌輸出示例

**成功刪除（快速清理）**:
```
[INFO] Starting recording: extension=1420, lineId=1420_L1, recordingId=call-20251013-140500
[INFO] Found existing PCM file: recording/tmp/1420_L1/audio.pcm (45600 bytes). Attempting to delete...
[INFO] Successfully deleted old PCM file on attempt 1
[INFO] Old PCM file successfully deleted. Starting with clean file.
```

**延遲刪除（檔案鎖定）**:
```
[INFO] Found existing PCM file: recording/tmp/1420_L1/audio.pcm (45600 bytes). Attempting to delete...
[WARN] Attempt 1 to delete PCM file failed: The process cannot access the file.... Retrying in 200ms...
[WARN] Attempt 2 to delete PCM file failed: The process cannot access the file.... Retrying in 200ms...
[INFO] Successfully deleted old PCM file on attempt 3
[INFO] Old PCM file successfully deleted. Starting with clean file.
```

**備用截斷（持續鎖定）**:
```
[ERROR] CRITICAL: Failed to delete old PCM file after 5 retries! File still exists with 45600 bytes...
[WARN] Truncated old PCM file to 0 bytes as fallback
[INFO] Recording session created: lineId=1420_L1, pcmFile=recording/tmp/1420_L1/audio.pcm
```

### 相關代碼引用

- **[CallRecordingManager.java:51-146](CallRecordingManager.java#L51-L146)**: 修復的 `startRecording()` 方法
- **[TutorialSpeaker.java:122-158](TutorialSpeaker.java#L122-L158)**: 以 APPEND 模式打開檔案（第 144 行）
- **[CallRecordingManager.java:148-163](CallRecordingManager.java#L148-L163)**: `stopAndSaveRecording()` 將 PCM 轉換為 WAV

### 預防未來問題

此修復確保：
1. 新通話總是從乾淨的 PCM 檔案開始（已刪除或截斷為 0 位元組）
2. 不可能發生舊通話音訊污染
3. 系統優雅地處理 Windows 檔案鎖定
4. 詳細的日誌有助於調試任何邊緣情況

### 構建與部署

```bash
# 編譯變更
./mvnw.cmd clean compile

# 運行 Spring Boot 應用程式
start "Spring Boot - Audio Fix" ./mvnw.cmd spring-boot:run
```

---
**修復日期**: 2025-10-13
**修復作者**: Claude Code Assistant
**問題**: One Line One File 錄音模式中的音訊污染
**狀態**: ✅ 已修復

## 聯絡與支援

如有問題或建議，請聯絡開發團隊。
