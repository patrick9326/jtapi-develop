@echo off
chcp 65001 >nul
echo ========================================
echo DMCC 問題診斷腳本
echo ========================================
echo.

echo [檢查 1/5] 檢查 DmccRecordingService.class 是否存在...
if exist "target\classes\com\example\jtapi_develop\DmccRecordingService.class" (
    echo ✅ DmccRecordingService.class 存在
) else (
    echo ❌ DmccRecordingService.class 不存在！
    echo    請執行: mvnw.cmd clean compile
    pause
    exit /b 1
)
echo.

echo [檢查 2/5] 檢查 Softphone.class 是否存在...
if exist "target\classes\com\example\jtapi_develop\dmcc\Softphone.class" (
    echo ✅ Softphone.class 存在
) else (
    echo ❌ Softphone.class 不存在！
    echo    請執行: mvnw.cmd clean compile
    pause
    exit /b 1
)
echo.

echo [檢查 3/5] 檢查 dmcc-lib 目錄...
if exist "dmcc-lib" (
    echo ✅ dmcc-lib 目錄存在
    echo    內容:
    dir /B dmcc-lib\*.jar 2>nul
    if %ERRORLEVEL% NEQ 0 (
        echo    ⚠️  警告: dmcc-lib 目錄中沒有 JAR 檔案
    )
) else (
    echo ❌ dmcc-lib 目錄不存在！
    pause
    exit /b 1
)
echo.

echo [檢查 4/5] 測試 Classpath 建構...
echo    以下是會用於啟動外部進程的 Classpath:
echo.
echo target\classes;
for %%f in (dmcc-lib\*.jar) do echo %%f;
echo.

echo [檢查 5/5] 檢查 Spring Boot 是否正在運行...
tasklist /FI "IMAGENAME eq java.exe" /FO CSV 2>nul | find /I "java.exe" >nul
if %ERRORLEVEL% EQU 0 (
    echo ✅ 偵測到 Java 進程正在運行
    echo.
    echo    進程列表:
    tasklist /FI "IMAGENAME eq java.exe" /FO TABLE
) else (
    echo ⚠️  沒有偵測到 Java 進程
)
echo.

echo ========================================
echo 診斷完成！
echo ========================================
echo.
echo 如果所有檢查都通過，請執行以下步驟:
echo.
echo 1. 重新編譯: mvnw.cmd clean compile
echo 2. 啟動應用: mvnw.cmd spring-boot:run
echo 3. 等待看到: "DMCC Heartbeat scheduler started."
echo 4. 測試登入: http://localhost:8080/api/agent/login?extension=1420^&agentId=2420
echo 5. 查看控制台是否出現 "[DMCC]" 開頭的訊息
echo.
pause
