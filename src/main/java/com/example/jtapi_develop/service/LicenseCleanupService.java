package com.example.jtapi_develop.service;

import com.example.jtapi_develop.entity.ActiveSession;
import com.example.jtapi_develop.repository.ActiveSessionRepository;
import com.example.jtapi_develop.AgentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class LicenseCleanupService {

    private static final Logger logger = LoggerFactory.getLogger(LicenseCleanupService.class);
    
    // 定義超時時間（秒），例如超過 46 秒沒有心跳就視為過期
    private static final long SESSION_TIMEOUT_SECONDS = 61;

    @Autowired
    private ActiveSessionRepository activeSessionRepository;
    
    @Autowired
    private AgentService agentService;

    // fixedRate=60000 代表每 15 秒執行一次這個任務
    @Scheduled(fixedRate = 15000)
    public void cleanupExpiredSessions() {
        logger.info("Running scheduled license cleanup task...");
        
        LocalDateTime timeoutThreshold = LocalDateTime.now().minusSeconds(SESSION_TIMEOUT_SECONDS);
        
        List<ActiveSession> expiredSessions = activeSessionRepository.findAllByLastHeartbeatTimeBefore(timeoutThreshold);
        
        if (!expiredSessions.isEmpty()) {
            logger.warn("Found {} expired sessions to clean up.", expiredSessions.size());
            for (ActiveSession session : expiredSessions) {
                String userId = session.getUserId();
                String sessionId = session.getSessionId();
                String extension = session.getExtension();
                
                logger.warn("Removing expired session for user: {}, Session ID: {}, Extension: {}", userId, sessionId, extension);
                
                // 在刪除授權之前，先嘗試從分機登出 agent
                logoutAgentFromExtension(extension, userId);
                
                // 刪除過期的授權記錄
                activeSessionRepository.delete(session);
            }
        } else {
            logger.info("No expired sessions found.");
        }
    }
    
    /**
     * 根據 extension 登出對應的 agent
     * @param extension 分機號碼
     * @param userId 用戶ID（用於日誌記錄）
     */
    private void logoutAgentFromExtension(String extension, String userId) {
        try {
            if (extension != null && !extension.trim().isEmpty()) {
                logger.info("Attempting to logout agent from extension: {} for user: {}", extension, userId);
                
                // 調用 AgentService 的登出方法
                String result = agentService.agentLogout(extension);
                logger.info("Agent logout result for extension {} (user {}): {}", extension, userId, result);
                
            } else {
                logger.debug("No extension information available for user: {}, skipping agent logout", userId);
            }
            
        } catch (Exception e) {
            logger.error("Error occurred while trying to logout agent from extension {} for user {}: {}", 
                        extension, userId, e.getMessage());
            // 不拋出異常，讓授權清理繼續進行
        }
    }
}