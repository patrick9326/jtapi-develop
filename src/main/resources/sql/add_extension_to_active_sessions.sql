-- 為 active_sessions 表增加 extension 欄位
-- 請在 LicenseDB 資料庫中執行此腳本

USE LicenseDB;

-- 檢查 active_sessions 表是否存在
IF EXISTS (SELECT * FROM sysobjects WHERE name='active_sessions' AND xtype='U')
BEGIN
    -- 檢查 extension 欄位是否已存在
    IF NOT EXISTS (SELECT * FROM syscolumns WHERE id = OBJECT_ID('active_sessions') AND name = 'extension')
    BEGIN
        -- 添加 extension 欄位
        ALTER TABLE active_sessions ADD extension NVARCHAR(20);
        PRINT '✅ 已成功為 active_sessions 表添加 extension 欄位';
    END
    ELSE
    BEGIN
        PRINT '⚠️ extension 欄位已存在於 active_sessions 表中';
    END
END
ELSE
BEGIN
    PRINT '❌ active_sessions 表不存在，請確保系統正常運行';
END

-- 顯示更新後的表結構
IF EXISTS (SELECT * FROM sysobjects WHERE name='active_sessions' AND xtype='U')
BEGIN
    PRINT '📋 active_sessions 表目前的欄位：';
    SELECT 
        COLUMN_NAME as '欄位名稱',
        DATA_TYPE as '資料類型',
        IS_NULLABLE as '可為空',
        CHARACTER_MAXIMUM_LENGTH as '最大長度'
    FROM INFORMATION_SCHEMA.COLUMNS 
    WHERE TABLE_NAME = 'active_sessions'
    ORDER BY ORDINAL_POSITION;
END

PRINT '🎉 資料庫 schema 更新完成！';