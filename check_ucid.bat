@echo off
echo ================================================
echo         檢查 UCID 是否正確設定
echo ================================================
echo.

echo [1] 檢查 TXT 檔案...
echo.
if exist "recording\txt" (
    echo 找到以下 TXT 檔案:
    dir /b recording\txt\*.txt 2>nul
    echo.

    findstr /C:"UNKNOWN" recording\txt\*.txt >nul 2>&1
    if errorlevel 1 (
        echo [✓] 沒有發現 UNKNOWN 開頭的檔案
    ) else (
        echo [✗] 警告: 發現 UNKNOWN 開頭的檔案!
        dir /b recording\txt\UNKNOWN*.txt 2>nul
    )
) else (
    echo [!] recording\txt 目錄不存在
)

echo.
echo ================================================
echo.

echo [2] 檢查 WAV 檔案...
echo.
if exist "recording\wav" (
    echo 找到以下 WAV 檔案:
    dir /b recording\wav\*.wav 2>nul | findstr /V "remix" | sort /R
    echo.
) else (
    echo [!] recording\wav 目錄不存在
)

echo.
echo ================================================
echo.

echo [3] 最近的通話記錄檔案:
echo.
echo TXT 檔案 (最新 5 個):
dir /b /o-d recording\txt\*.txt 2>nul | head -5
echo.
echo WAV 檔案 (最新 5 個):
dir /b /o-d recording\wav\*.wav 2>nul | findstr /V "remix" | head -5

echo.
echo ================================================
echo 檢查完成!
echo ================================================
pause
