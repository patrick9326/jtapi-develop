@echo off
chcp 65001 >nul
echo ========================================
echo DMCC 外部進程模式 - 快速測試腳本
echo ========================================
echo.

echo [步驟 1/4] 編譯專案...
call mvnw.cmd clean compile
if %ERRORLEVEL% NEQ 0 (
    echo ❌ 編譯失敗！
    pause
    exit /b 1
)
echo ✅ 編譯成功
echo.

echo [步驟 2/4] 檢查必要目錄...
if not exist "dmcc-lib" (
    echo ❌ dmcc-lib 目錄不存在！
    pause
    exit /b 1
)
echo ✅ dmcc-lib 目錄存在
echo.

if not exist "target\classes" (
    echo ❌ target\classes 目錄不存在！
    pause
    exit /b 1
)
echo ✅ target\classes 目錄存在
echo.

echo [步驟 3/4] 清理舊的心跳檔案...
if exist "%TEMP%\dmcc_heartbeat" (
    del /Q "%TEMP%\dmcc_heartbeat\*.hb" 2>nul
    echo ✅ 已清理舊的心跳檔案
) else (
    echo ℹ️  心跳目錄不存在（正常）
)
echo.

echo [步驟 4/4] 啟動 Spring Boot 應用程式...
echo.
echo ========================================
echo 📝 啟動後請執行以下測試：
echo ========================================
echo.
echo 1. 開啟瀏覽器訪問：
echo    http://localhost:8080/api/agent/login?extension=1420^&agentId=2420
echo.
echo 2. 觀察控制台輸出，應該看到：
echo    [DMCC] 🎯 開始為分機 1420 啟動雙軌錄音 (外部進程模式)
echo    [DMCC-customer] ✅ 外部進程啟動成功！PID: xxxxx
echo    [DMCC-agent] ✅ 外部進程啟動成功！PID: xxxxx
echo.
echo 3. 打開工作管理員 (Ctrl+Shift+Esc)
echo    應該看到 3 個 java.exe 進程
echo.
echo 4. 撥打測試電話到 1420
echo.
echo 5. 測試完成後，登出：
echo    http://localhost:8080/api/agent/logout?extension=1420
echo.
echo ========================================
echo.

start "Spring Boot - DMCC 外部進程模式" mvnw.cmd spring-boot:run

echo.
echo ✅ Spring Boot 已在新視窗啟動
echo.
echo 按任意鍵開啟測試 URL...
pause >nul

start http://localhost:8080/api/agent/login?extension=1420^&agentId=2420

echo.
echo 測試腳本執行完成！
echo 請查看 Spring Boot 視窗的輸出
pause
