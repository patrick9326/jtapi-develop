package com.example.jtapi_develop;

import com.example.jtapi_develop.repository.MonitorPermissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/monitor")
public class MonitorController {
    
    @Autowired
    private MonitorService monitorService;
    
    @Autowired
    private MonitorPermissionRepository monitorPermissionRepository;
    
    /**
     * 獲取用戶可監聽的分機列表
     * POST /api/monitor/permissions?supervisorId=2420
     */
    @PostMapping("/permissions")
    public List<String> getMonitorPermissions(@RequestParam String supervisorId) {
        return monitorPermissionRepository.findTargetExtensionsBySupervisorIdNative(supervisorId);
    }
    
    /**
     * 查詢可監聽的通話
     * POST /api/monitor/available-calls?supervisorExtension=1001
     */
    @PostMapping("/available-calls")
    public String getAvailableCalls(@RequestParam String supervisorExtension) {
        return monitorService.getAvailableCalls(supervisorExtension);
    }
    
    /**
     * 開始監聽通話 (Silent Monitor)
     * POST /api/monitor/start?supervisorExtension=1001&targetExtension=1420
     */
    @PostMapping("/start")
    public String startMonitoring(@RequestParam String supervisorExtension,
                                 @RequestParam String targetExtension) {
        return monitorService.startMonitoring(supervisorExtension, targetExtension);
    }
    
    /**
     * 停止監聽通話
     * POST /api/monitor/stop?supervisorExtension=1001
     */
    @PostMapping("/stop")
    public String stopMonitoring(@RequestParam String supervisorExtension) {
        return monitorService.stopMonitoring(supervisorExtension);
    }
    
    /**
     * 闖入通話 (Barge-in)
     * POST /api/monitor/barge-in?supervisorExtension=1001&targetExtension=1420
     */
    @PostMapping("/barge-in")
    public String bargeInCall(@RequestParam String supervisorExtension,
                             @RequestParam String targetExtension) {
        return monitorService.bargeInCall(supervisorExtension, targetExtension);
    }
    
    /**
     * 教練模式 (只對 Agent 說話，客戶聽不到)
     * POST /api/monitor/coach?supervisorExtension=1001&targetExtension=1420
     */
    @PostMapping("/coach")
    public String coachAgent(@RequestParam String supervisorExtension,
                            @RequestParam String targetExtension) {
        return monitorService.coachAgent(supervisorExtension, targetExtension);
    }
    
    /**
     * 查看監聽狀態
     * POST /api/monitor/status?supervisorExtension=1001
     */
    @PostMapping("/status")
    public String getMonitorStatus(@RequestParam String supervisorExtension) {
        return monitorService.getMonitorStatus(supervisorExtension);
    }
    
    /**
     * 查看所有監聽中的會話
     * POST /api/monitor/all-sessions
     */
    @PostMapping("/all-sessions")
    public String getAllMonitorSessions() {
        return monitorService.getAllMonitorSessions();
    }
    
    /**
     * 掛斷監聽/闖入通話
     * POST /api/monitor/hangup?supervisorExtension=1001
     */
    @PostMapping("/hangup")
    public String hangupMonitorCall(@RequestParam String supervisorExtension) {
        return monitorService.hangupMonitorCall(supervisorExtension);
    }
}