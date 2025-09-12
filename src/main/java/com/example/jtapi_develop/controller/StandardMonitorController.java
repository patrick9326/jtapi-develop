package com.example.jtapi_develop.controller;

import com.example.jtapi_develop.service.StandardAvayaMonitorService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/standard-monitor")
public class StandardMonitorController {

    @Autowired
    private StandardAvayaMonitorService monitorService;

    @PostMapping("/start")
    public ResponseEntity<String> startMonitor(@RequestParam String extension) {
        try {
            monitorService.startMonitoringForExtension(extension);
            return ResponseEntity.ok("Successfully started monitoring for extension: " + extension);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Failed to start monitoring: " + e.getMessage());
        }
    }

    @PostMapping("/stop")
    public ResponseEntity<String> stopMonitor(@RequestParam String extension) {
        try {
            monitorService.stopMonitoringForExtension(extension);
            return ResponseEntity.ok("Successfully stopped monitoring for extension: " + extension);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Failed to stop monitoring: " + e.getMessage());
        }
    }
    
    @GetMapping("/status")
    public ResponseEntity<String> getStatus() {
        try {
            int activeMonitors = monitorService.getActiveMonitorsCount();
            return ResponseEntity.ok("Active monitors: " + activeMonitors);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Failed to get status: " + e.getMessage());
        }
    }
}