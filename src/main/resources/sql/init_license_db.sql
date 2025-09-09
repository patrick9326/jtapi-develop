-- 授權系統數據庫初始化腳本
-- 在 LicenseDB 數據庫中執行此腳本

USE LicenseDB;

-- 1. 創建 LicenseConfiguration 表（如果不存在）
IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='LicenseConfiguration' AND xtype='U')
BEGIN
    CREATE TABLE LicenseConfiguration (
        configKey NVARCHAR(255) PRIMARY KEY,
        configValue NVARCHAR(MAX),
        description NVARCHAR(500),
        lastUpdated DATETIME2 DEFAULT GETDATE()
    );
    PRINT '✅ LicenseConfiguration 表已創建';
END
ELSE
BEGIN
    PRINT '⚠️ LicenseConfiguration 表已存在';
END

-- 2. 插入初始配置數據
MERGE LicenseConfiguration AS target
USING (VALUES 
    ('MAX_CONCURRENT_USERS', '30', '最大併發用戶數量限制'),
    ('LICENSE_EXPIRY_DATE', '2026-09-05T13:00:00', '授權系統到期時間'),
    ('LICENSE_ENABLED', 'true', '是否啟用授權檢查')
) AS source (configKey, configValue, description)
ON target.configKey = source.configKey
WHEN MATCHED THEN 
    UPDATE SET 
        configValue = source.configValue,
        description = source.description,
        lastUpdated = GETDATE()
WHEN NOT MATCHED THEN
    INSERT (configKey, configValue, description, lastUpdated)
    VALUES (source.configKey, source.configValue, source.description, GETDATE());

PRINT '✅ 授權配置數據已初始化/更新';

-- 3. 檢查其他必要的表是否存在
IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='Users' AND xtype='U')
BEGIN
    PRINT '⚠️ Users 表不存在，請確保用戶系統正常';
END

IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='Roles' AND xtype='U')
BEGIN
    PRINT '⚠️ Roles 表不存在，請確保角色系統正常';
END

IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='ActiveSession' AND xtype='U')
BEGIN
    PRINT '⚠️ ActiveSession 表不存在，請確保會話系統正常';
END

-- 4. 顯示當前配置狀態
SELECT 
    configKey as '配置項',
    configValue as '配置值',
    description as '說明',
    lastUpdated as '最後更新時間'
FROM LicenseConfiguration
ORDER BY configKey;

PRINT '🎉 授權系統數據庫初始化完成！';