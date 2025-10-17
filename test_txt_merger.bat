@echo off
chcp 65001 >nul
echo ========================================
echo 測試 TxtMerger 時間排序功能
echo ========================================
echo.

echo [1/3] 刪除舊的合併檔案...
del /Q recording\txt\1420_*_6552.txt 2>nul
echo 完成
echo.

echo [2/3] 顯示原始檔案內容（前5行）...
echo.
echo === agent 檔案 ===
type recording\txt\agent_1420_251017_102537_UCID-6552.txt | findstr /N "^" | findstr "^[1-5]:"
echo.
echo === customer 檔案 ===
type recording\txt\customer_1420_251017_102538_UCID-6552.txt | findstr /N "^" | findstr "^[1-5]:"
echo.

echo [3/3] 呼叫合併 API（模擬通話結束）...
echo 請啟動 Spring Boot，然後手動測試合併功能
echo.
echo 或者你可以在下次通話結束時自動測試
echo.
echo ========================================
echo 修改重點說明：
echo ========================================
echo.
echo 1. 現在會讀取所有 agent 和 customer 的內容
echo 2. 解析每一行的時間戳記 [HH:MM:SS.mmm]
echo 3. 按照時間排序後再寫入合併檔案
echo 4. 對話內容會按時間穿插顯示
echo.
echo 預期結果範例：
echo   [10:25:06.686] customer: 下面音響，10點25分。
echo   [10:25:08.361] customer: 10秒。
echo   [10:25:12.798] agent: 第一次。
echo   [10:25:15.295] customer: 下面音響。
echo   [10:25:15.570] agent: 第一次。
echo.
echo ========================================
pause
