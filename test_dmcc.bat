@echo off
echo ========================================
echo DMCC 錄音功能測試腳本
echo ========================================
echo.

echo 1. 測試分機登入（會自動啟動DMCC錄音）
curl -X POST "http://localhost:8080/api/unified-phone/login-secure" ^
  -H "Content-Type: application/json" ^
  -d "{\"extension\": \"1420\", \"password\": \"1234\"}"
echo.
echo.

echo 2. 等待5秒...
timeout /t 5 /nobreak > nul

echo 3. 檢查DMCC錄音狀態
curl -X POST "http://localhost:8080/api/unified-phone/dmcc-status?extension=1420"
echo.
echo.

echo 4. 檢查已登入用戶狀態
curl -X POST "http://localhost:8080/api/unified-phone/extension-status"
echo.
echo.

echo 5. 手動測試DMCC錄音啟動
curl -X POST "http://localhost:8080/api/unified-phone/start-dmcc-recording?extension=1420&password=1234"
echo.
echo.

echo ========================================
echo 測試完成！
echo 請檢查後台CMD輸出是否有DMCC相關日誌
echo ========================================
pause