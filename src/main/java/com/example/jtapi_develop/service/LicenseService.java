package com.example.jtapi_develop.service;

import com.example.jtapi_develop.entity.ActiveSession;
import com.example.jtapi_develop.entity.LicenseConfiguration;
import com.example.jtapi_develop.entity.Role;
import com.example.jtapi_develop.entity.User;
import com.example.jtapi_develop.repository.ActiveSessionRepository;
import com.example.jtapi_develop.repository.LicenseConfigurationRepository;
import com.example.jtapi_develop.repository.RoleRepository;
import com.example.jtapi_develop.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import jakarta.annotation.PostConstruct;
import java.util.Optional;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;

@Service
public class LicenseService {

    // 配置鍵常量
    private static final String CONFIG_MAX_CONCURRENT_USERS = "MAX_CONCURRENT_USERS";
    private static final String CONFIG_LICENSE_EXPIRY_DATE = "LICENSE_EXPIRY_DATE";
    private static final String CONFIG_LICENSE_ENABLED = "LICENSE_ENABLED";
    
    // 默認值
    private static final int DEFAULT_MAX_CONCURRENT_USERS = 20;

    @Autowired
    private ActiveSessionRepository activeSessionRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private RoleRepository roleRepository;
    
    @Autowired
    private LicenseConfigurationRepository licenseConfigRepository;

    /**
     * 初始化授權配置（如果不存在則創建默認配置）
     */
    @PostConstruct
    public void initializeLicenseConfiguration() {
        try {
            // 初始化最大併發用戶數配置
            if (!licenseConfigRepository.existsByConfigKey(CONFIG_MAX_CONCURRENT_USERS)) {
                LicenseConfiguration maxUsersConfig = new LicenseConfiguration(
                    CONFIG_MAX_CONCURRENT_USERS, 
                    String.valueOf(DEFAULT_MAX_CONCURRENT_USERS), 
                    "最大併發用戶數量限制"
                );
                licenseConfigRepository.save(maxUsersConfig);
                System.out.println("已創建默認最大用戶數配置：" + DEFAULT_MAX_CONCURRENT_USERS);
            }
            
            // 初始化授權到期時間配置（默認設置為2026年9月5日）
            if (!licenseConfigRepository.existsByConfigKey(CONFIG_LICENSE_EXPIRY_DATE)) {
                LicenseConfiguration expiryConfig = new LicenseConfiguration(
                    CONFIG_LICENSE_EXPIRY_DATE, 
                    "2026-09-05T13:00:00", 
                    "授權系統到期時間"
                );
                licenseConfigRepository.save(expiryConfig);
                System.out.println("已創建默認授權到期時間配置：2026-09-05 13:00:00");
            }
            
            // 初始化授權啟用狀態配置
            if (!licenseConfigRepository.existsByConfigKey(CONFIG_LICENSE_ENABLED)) {
                LicenseConfiguration enabledConfig = new LicenseConfiguration(
                    CONFIG_LICENSE_ENABLED, 
                    "true", 
                    "是否啟用授權檢查"
                );
                licenseConfigRepository.save(enabledConfig);
                System.out.println("已創建默認授權啟用狀態配置：true");
            }
            
            System.out.println("授權配置初始化完成");
        } catch (Exception e) {
            System.err.println("初始化授權配置時發生錯誤: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 從數據庫獲取最大併發用戶數
     */
    private int getMaxConcurrentUsers() {
        return licenseConfigRepository.findByConfigKey(CONFIG_MAX_CONCURRENT_USERS)
                .map(LicenseConfiguration::getIntValue)
                .orElse(DEFAULT_MAX_CONCURRENT_USERS);
    }
    
    /**
     * 檢查授權是否已過期
     */
    private boolean isLicenseExpired() {
        Optional<LicenseConfiguration> expiryConfig = licenseConfigRepository.findByConfigKey(CONFIG_LICENSE_EXPIRY_DATE);
        if (expiryConfig.isPresent()) {
            LocalDateTime expiryDate = expiryConfig.get().getDateTimeValue();
            if (expiryDate != null) {
                return LocalDateTime.now().isAfter(expiryDate);
            }
        }
        return false; // 如果沒有配置到期時間，則認為未過期
    }
    
    /**
     * 檢查是否啟用授權檢查
     */
    private boolean isLicenseEnabled() {
        return licenseConfigRepository.findByConfigKey(CONFIG_LICENSE_ENABLED)
                .map(LicenseConfiguration::getBooleanValue)
                .orElse(true);
    }

    /**
     * 更新一個授權的心跳時間
     * @param sessionId 要更新的 session ID
     */
    public void updateHeartbeat(String sessionId) {
        Optional<ActiveSession> sessionOptional = activeSessionRepository.findById(sessionId);
        if (sessionOptional.isPresent()) {
            ActiveSession session = sessionOptional.get();
            session.setLastHeartbeatTime(LocalDateTime.now());
            activeSessionRepository.save(session);
        }
    }
  
    /**
     * 嘗試為使用者取得一個授權 (登入)
     * @param userId 使用者 ID
     * @return 如果成功，返回一個新的 session ID；如果失敗，返回 null
     */
    public String acquireLicense(String userId) {
        return acquireLicense(userId, null);
    }
    
    /**
     * 嘗試為使用者取得一個授權 (登入)
     * @param userId 使用者 ID
     * @param extension 分機號碼 (可選)
     * @return 如果成功，返回一個新的 session ID；如果失敗，返回 null
     */
    public String acquireLicense(String userId, String extension) {
        try {
            // 1. 檢查授權系統是否啟用
            if (!isLicenseEnabled()) {
                System.out.println("授權系統已停用，拒絕登入：" + userId);
                return null;
            }
            
            // 2. 檢查授權是否已過期
            if (isLicenseExpired()) {
                System.out.println("授權系統已過期，拒絕登入：" + userId);
                return null;
            }
            
            // 3. 獲取用戶角色
            Optional<User> userOpt = userRepository.findById(userId);
            if (!userOpt.isPresent()) {
                System.out.println("用戶不存在：" + userId);
                return null; // 用戶不存在
            }
            
            User user = userOpt.get();
            String userRole = user.getRoleName();
            
            // 4. 獲取角色設定
            Optional<Role> roleOpt = roleRepository.findById(userRole);
            if (!roleOpt.isPresent()) {
                System.out.println("角色不存在：" + userRole);
                return null; // 角色不存在
            }
            
            Role role = roleOpt.get();
            long currentUsers = activeSessionRepository.count();
            
            // 5. 檢查是否可以登入（使用數據庫配置的最大用戶數）
            if (canUserLogin(userRole, role, currentUsers)) {
                String sessionId = UUID.randomUUID().toString();
                ActiveSession newSession = new ActiveSession(sessionId, userId, userRole, extension, LocalDateTime.now(), LocalDateTime.now());
                activeSessionRepository.save(newSession);
                
                System.out.println("用戶登入成功：" + userId + "，會話ID：" + sessionId + "，當前用戶數：" + (currentUsers + 1) + "/" + getMaxConcurrentUsers());
                return sessionId;
            } else {
                System.out.println("超過最大用戶數限制，拒絕登入：" + userId + "，當前用戶數：" + currentUsers + "/" + getMaxConcurrentUsers());
                return null;
            }
        } catch (Exception e) {
            System.err.println("獲取授權時發生錯誤：" + e.getMessage());
            e.printStackTrace();
            return null;
        }
    }
    
    /**
     * 檢查用戶是否可以登入
     */
    private boolean canUserLogin(String userRole, Role role, long currentUsers) {
        int maxConcurrentUsers = getMaxConcurrentUsers(); // 使用數據庫配置
        
        List<ActiveSession> sessions = activeSessionRepository.findAll();
        long directorCount = sessions.stream().filter(s -> "director".equals(s.getUserRole())).count();
        long staffCount = sessions.stream().filter(s -> "staff".equals(s.getUserRole())).count();
        
        Role directorRole = roleRepository.findById("director").orElse(null);
        int guaranteedForDirector = (directorRole != null) ? directorRole.getGuaranteedLicenses() : 2;
        
        if ("director".equals(userRole)) {
            // Director 可以無限使用，但受到總體限制
            return currentUsers < maxConcurrentUsers;
        } else {
            // Staff 的可用名額 = 總名額 - 已使用的 Director 名額
            // 但 Director 至少要保留 guaranteedForDirector 個名額
            long maxStaffSlots = maxConcurrentUsers - Math.max(directorCount, guaranteedForDirector);
            return staffCount < maxStaffSlots && currentUsers < maxConcurrentUsers;
        }
    }

    /**
     * 釋放一個授權 (登出)
     * @param sessionId 要釋放的 session ID
     */
    public void releaseLicense(String sessionId) {
        activeSessionRepository.deleteById(sessionId);
    }
    
    /**
     * 獲取用戶角色
     */
    public String getUserRole(String userId) {
        return userRepository.findById(userId)
                .map(User::getRoleName)
                .orElse("staff"); // 預設為 staff
    }
    
    /**
     * 檢查會話是否有效（用於自動登出檢查）
     */
    public boolean isSessionValid(String sessionId) {
        try {
            // 1. 檢查授權系統是否啟用
            if (!isLicenseEnabled()) {
                return false;
            }
            
            // 2. 檢查授權是否已過期
            if (isLicenseExpired()) {
                return false;
            }
            
            // 3. 檢查會話是否存在
            Optional<ActiveSession> sessionOpt = activeSessionRepository.findById(sessionId);
            if (!sessionOpt.isPresent()) {
                return false;
            }
            
            ActiveSession session = sessionOpt.get();
            
            // 4. 檢查會話是否超時（假設10分鐘無心跳就超時）
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime lastHeartbeat = session.getLastHeartbeatTime();
            if (lastHeartbeat != null && now.isAfter(lastHeartbeat.plusMinutes(10))) {
                // 會話超時，自動清理
                activeSessionRepository.deleteById(sessionId);
                return false;
            }
            
            return true;
        } catch (Exception e) {
            System.err.println("檢查會話狀態時發生錯誤：" + e.getMessage());
            return false;
        }
    }
    
    /**
     * 獲取用戶的會話ID（根據用戶ID）
     */
    public String getSessionIdByUserId(String userId) {
        List<ActiveSession> sessions = activeSessionRepository.findAll();
        return sessions.stream()
                .filter(s -> userId.equals(s.getUserId()))
                .map(ActiveSession::getSessionId)
                .findFirst()
                .orElse(null);
    }
    
    // ===== 管理功能方法 =====
    
    /**
     * 更新最大併發用戶數
     */
    public boolean updateMaxConcurrentUsers(int maxUsers) {
        try {
            Optional<LicenseConfiguration> configOpt = licenseConfigRepository.findByConfigKey(CONFIG_MAX_CONCURRENT_USERS);
            if (configOpt.isPresent()) {
                LicenseConfiguration config = configOpt.get();
                config.setConfigValue(String.valueOf(maxUsers));
                licenseConfigRepository.save(config);
                System.out.println("已更新最大併發用戶數為：" + maxUsers);
                return true;
            }
            return false;
        } catch (Exception e) {
            System.err.println("更新最大併發用戶數失敗：" + e.getMessage());
            return false;
        }
    }
    
    /**
     * 更新授權到期時間
     */
    public boolean updateLicenseExpiryDate(LocalDateTime expiryDate) {
        try {
            Optional<LicenseConfiguration> configOpt = licenseConfigRepository.findByConfigKey(CONFIG_LICENSE_EXPIRY_DATE);
            if (configOpt.isPresent()) {
                LicenseConfiguration config = configOpt.get();
                config.setConfigValue(expiryDate.toString());
                licenseConfigRepository.save(config);
                System.out.println("已更新授權到期時間為：" + expiryDate);
                return true;
            }
            return false;
        } catch (Exception e) {
            System.err.println("更新授權到期時間失敗：" + e.getMessage());
            return false;
        }
    }
    
    /**
     * 設置授權系統啟用狀態
     */
    public boolean setLicenseEnabled(boolean enabled) {
        try {
            Optional<LicenseConfiguration> configOpt = licenseConfigRepository.findByConfigKey(CONFIG_LICENSE_ENABLED);
            if (configOpt.isPresent()) {
                LicenseConfiguration config = configOpt.get();
                config.setConfigValue(String.valueOf(enabled));
                licenseConfigRepository.save(config);
                System.out.println("已設置授權系統狀態為：" + (enabled ? "啟用" : "停用"));
                return true;
            }
            return false;
        } catch (Exception e) {
            System.err.println("設置授權系統狀態失敗：" + e.getMessage());
            return false;
        }
    }
    
    /**
     * 獲取完整的授權狀態資訊
     */
    public String getLicenseStatus() {
        try {
            StringBuilder status = new StringBuilder();
            status.append("=== 授權系統狀態 ===\n");
            
            // 基本配置信息
            int maxUsers = getMaxConcurrentUsers();
            boolean enabled = isLicenseEnabled();
            boolean expired = isLicenseExpired();
            
            status.append("系統狀態: ").append(enabled ? "啟用" : "停用").append("\n");
            status.append("授權狀態: ").append(expired ? "已過期" : "有效").append("\n");
            status.append("最大併發用戶數: ").append(maxUsers).append("\n");
            
            // 到期時間
            Optional<LicenseConfiguration> expiryConfig = licenseConfigRepository.findByConfigKey(CONFIG_LICENSE_EXPIRY_DATE);
            if (expiryConfig.isPresent()) {
                LocalDateTime expiryDate = expiryConfig.get().getDateTimeValue();
                status.append("授權到期時間: ").append(expiryDate != null ? expiryDate : "未設置").append("\n");
            }
            
            // 當前用戶統計
            long currentUsers = activeSessionRepository.count();
            List<ActiveSession> sessions = activeSessionRepository.findAll();
            long directorCount = sessions.stream().filter(s -> "director".equals(s.getUserRole())).count();
            long staffCount = sessions.stream().filter(s -> "staff".equals(s.getUserRole())).count();
            
            status.append("\n=== 當前用戶統計 ===\n");
            status.append("總用戶數: ").append(currentUsers).append("/").append(maxUsers).append("\n");
            status.append("Director 用戶: ").append(directorCount).append("\n");
            status.append("Staff 用戶: ").append(staffCount).append("\n");
            
            // 配置更新時間
            status.append("\n=== 配置更新時間 ===\n");
            for (LicenseConfiguration config : licenseConfigRepository.findAll()) {
                status.append(config.getConfigKey()).append(": ").append(config.getLastUpdated()).append("\n");
            }
            
            return status.toString();
        } catch (Exception e) {
            return "獲取授權狀態失敗：" + e.getMessage();
        }
    }
}