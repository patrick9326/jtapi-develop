package com.example.jtapi_develop.service;

import com.example.jtapi_develop.SseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.telephony.*;
import javax.telephony.events.*;
import javax.telephony.callcontrol.events.*;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class StandardAvayaMonitorService {

    private static final Logger logger = LoggerFactory.getLogger(StandardAvayaMonitorService.class);

    private final Provider provider;
    private final SseService sseService;
    private final Map<String, CallObserver> activeMonitors = new ConcurrentHashMap<>();
    private final Map<String, String> extensionStatus = new ConcurrentHashMap<>();

    @Autowired
    public StandardAvayaMonitorService(Provider provider, SseService sseService) {
        this.provider = provider;
        this.sseService = sseService;
        initializeProvider();
    }

    private void initializeProvider() {
        try {
            provider.addProviderListener(new ProviderListener() {
                @Override
                public void providerInService(ProviderEvent event) {
                    logger.info("JTAPI Provider is IN_SERVICE.");
                }

                @Override
                public void providerOutOfService(ProviderEvent event) {
                    logger.error("JTAPI Provider is OUT_OF_SERVICE. Please check AES connection.");
                }

                @Override
                public void providerEventTransmissionEnded(ProviderEvent event) {}
                
                @Override
                public void providerShutdown(ProviderEvent event) {
                    logger.warn("JTAPI Provider has SHUTDOWN.");
                }
            });
        } catch (Exception e) {
            logger.error("Failed to add provider listener.", e);
        }
    }

    public void startMonitoringForExtension(String extension) throws Exception {
        if (provider.getState() != Provider.IN_SERVICE) {
            throw new IllegalStateException("Provider is not in service. Cannot start monitoring.");
        }
        if (activeMonitors.containsKey(extension)) {
            logger.warn("Monitoring for extension {} is already active.", extension);
            return;
        }

        Address address = provider.getAddress(extension);
        
        // 檢查是否已有監聽器
        CallObserver[] existingObservers = address.getCallObservers();
        if (existingObservers != null && existingObservers.length > 0) {
            logger.info("CallObserver already exists for extension {}, skipping.", extension);
            return;
        }

        CallObserver observer = new AvayaCallObserver(extension);
        address.addCallObserver(observer);

        activeMonitors.put(extension, observer);
        updateAndSendEvent(extension, "IDLE", "Monitoring started");
        logger.info("Successfully added CallObserver for extension: {}", extension);
    }

    public void stopMonitoringForExtension(String extension) throws Exception {
        if (!activeMonitors.containsKey(extension)) {
            logger.warn("No active monitor found for extension {}.", extension);
            return;
        }

        Address address = provider.getAddress(extension);
        CallObserver observer = activeMonitors.get(extension);
        address.removeCallObserver(observer);

        activeMonitors.remove(extension);
        extensionStatus.remove(extension);
        logger.info("Successfully removed CallObserver for extension: {}", extension);
    }

    @Async
    public void updateAndSendEvent(String extension, String status, String message) {
        extensionStatus.put(extension, status);
        String eventData = String.format("{\"extension\":\"%s\", \"status\":\"%s\", \"message\":\"%s\"}",
                extension, status, message);
        sseService.sendEvent(extension, "status_change", eventData);
        logger.info("SSE Event Sent -> {}: {}", extension, eventData);
    }

    public int getActiveMonitorsCount() {
        return activeMonitors.size();
    }

    public Map<String, CallObserver> getActiveMonitors() {
        return new ConcurrentHashMap<>(activeMonitors);
    }

    private class AvayaCallObserver implements CallObserver {
        private final String extension;

        public AvayaCallObserver(String extension) {
            this.extension = extension;
        }

        @Override
        public void callChangedEvent(CallEv[] eventList) {
            for (CallEv event : eventList) {
                processCallEvent(event);
            }
        }

        private void processCallEvent(CallEv event) {
            try {
                String eventClassName = event.getClass().getSimpleName();
                logger.debug("Extension {} received event: {}", extension, eventClassName);

                // 處理不同類型的事件
                if (event instanceof ConnAlertingEv) {
                    updateAndSendEvent(extension, "RINGING", "Phone is ringing");
                } else if (event instanceof ConnConnectedEv) {
                    updateAndSendEvent(extension, "TALKING", "Call connected");
                } else if (event instanceof ConnDisconnectedEv) {
                    // 檢查是否還有其他活躍的連線
                    Call call = event.getCall();
                    Connection[] connections = call.getConnections();
                    boolean hasActiveConnection = false;
                    
                    if (connections != null) {
                        for (Connection conn : connections) {
                            if (conn.getState() != Connection.DISCONNECTED) {
                                hasActiveConnection = true;
                                break;
                            }
                        }
                    }
                    
                    if (!hasActiveConnection) {
                        updateAndSendEvent(extension, "IDLE", "Call ended");
                    }
                } else if (event instanceof CallCtlTermConnHeldEv) {
                    updateAndSendEvent(extension, "HELD", "Call held");
                } else if (event instanceof CallCtlTermConnTalkingEv) {
                    updateAndSendEvent(extension, "TALKING", "Call active");
                } else if (event instanceof TermConnRingingEv) {
                    updateAndSendEvent(extension, "RINGING", "Phone ringing");
                }

            } catch (Exception e) {
                logger.error("Error processing call event for extension {}: {}", extension, e.getMessage());
            }
        }
    }
}