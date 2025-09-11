-- 創建 MonitorPermissions 資料表（如果不存在）
IF NOT EXISTS (SELECT * FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'MonitorPermissions')
BEGIN
    CREATE TABLE MonitorPermissions (
        supervisor_id NVARCHAR(50) NOT NULL,
        target_extension NVARCHAR(50) NOT NULL,
        created_at DATETIME2 DEFAULT GETDATE(),
        PRIMARY KEY (supervisor_id, target_extension)
    );
    
    PRINT '✅ MonitorPermissions 資料表創建成功';
END
ELSE
BEGIN
    PRINT 'ℹ️ MonitorPermissions 資料表已存在';
END

-- 添加測試資料
IF NOT EXISTS (SELECT * FROM MonitorPermissions WHERE supervisor_id = '2420' AND target_extension = '1420')
BEGIN
    INSERT INTO MonitorPermissions (supervisor_id, target_extension) VALUES ('2420', '1420');
    PRINT '✅ 添加監聽權限: 2420 -> 1420';
END

IF NOT EXISTS (SELECT * FROM MonitorPermissions WHERE supervisor_id = '2420' AND target_extension = '1014')
BEGIN
    INSERT INTO MonitorPermissions (supervisor_id, target_extension) VALUES ('2420', '1014');
    PRINT '✅ 添加監聽權限: 2420 -> 1014';
END

IF NOT EXISTS (SELECT * FROM MonitorPermissions WHERE supervisor_id = '2420' AND target_extension = '1024')
BEGIN
    INSERT INTO MonitorPermissions (supervisor_id, target_extension) VALUES ('2420', '1024');
    PRINT '✅ 添加監聽權限: 2420 -> 1024';
END

-- 驗證結果
SELECT '📋 當前監聽權限配置:' AS Info;
SELECT supervisor_id AS '監督者ID', target_extension AS '目標分機', created_at AS '創建時間'
FROM MonitorPermissions 
ORDER BY supervisor_id, target_extension;