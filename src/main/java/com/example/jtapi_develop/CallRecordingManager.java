package com.example.jtapi_develop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ConcurrentHashMap;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/**
 * Call Recording Manager - Manages "One Line One File" recording sessions
 *
 * This service manages recording sessions for each line (L1/L2/L3) independently.
 * Key features:
 * - Each line maintains its own PCM file throughout the call
 * - Hold/Resume does not create new files
 * - Final WAV conversion happens when recording stops
 * - Supports multiple concurrent recordings per extension
 */
@Service
public class CallRecordingManager {

    private static final Logger logger = LoggerFactory.getLogger(CallRecordingManager.class);

    // Active recording sessions: key = lineId (e.g., "1420_L1")
    private final ConcurrentHashMap<String, CallRecordingSession> activeSessions = new ConcurrentHashMap<>();

    // Base directory for recordings
    private static final String RECORDING_BASE_DIR = "recording";
    private static final String TEMP_DIR = RECORDING_BASE_DIR + "/tmp";
    private static final String WAV_DIR = RECORDING_BASE_DIR + "/wav";

    /**
     * Start a new recording session for a specific line
     *
     * @param extension Extension number (e.g., "1420")
     * @param lineId Line identifier (e.g., "1420_L1")
     * @param recordingId Unique recording session ID
     * @return The absolute path to the PCM file
     */
    public String startRecording(String extension, String lineId, String recordingId) {
        logger.info("Starting recording: extension={}, lineId={}, recordingId={}", extension, lineId, recordingId);

        // Check if already recording
        if (activeSessions.containsKey(lineId)) {
            logger.warn("Line {} is already recording. Stopping previous session first.", lineId);
            stopAndSaveRecording(lineId, activeSessions.get(lineId).getRecordingId());
        }

        try {
            // Create temporary directory for this line
            Path lineDir = Paths.get(TEMP_DIR, lineId);
            Files.createDirectories(lineDir);

            // PCM file path: recording/tmp/{lineId}/audio.pcm
            Path pcmFilePath = lineDir.resolve("audio.pcm");

            // *** CRITICAL FIX: Force delete old PCM file with retry mechanism ***
            // This prevents new call audio from being appended to old call's PCM data
            if (Files.exists(pcmFilePath)) {
                logger.info("Found existing PCM file: {} ({} bytes). Attempting to delete...",
                    pcmFilePath.toAbsolutePath(), Files.size(pcmFilePath));

                boolean deleted = false;
                int maxRetries = 5;

                for (int i = 0; i < maxRetries && !deleted; i++) {
                    try {
                        Files.delete(pcmFilePath);
                        deleted = true;
                        logger.info("Successfully deleted old PCM file on attempt {}", i + 1);
                    } catch (IOException deleteEx) {
                        logger.warn("Attempt {} to delete PCM file failed: {}. Retrying in 200ms...",
                            i + 1, deleteEx.getMessage());

                        // Wait before retry (file might be locked by Softphone process)
                        try {
                            Thread.sleep(200);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            logger.error("Interrupted while waiting to retry file deletion");
                            break;
                        }

                        // On last attempt, try to force delete by calling System.gc()
                        if (i == maxRetries - 2) {
                            logger.warn("Forcing garbage collection to release file handles...");
                            System.gc();
                            try {
                                Thread.sleep(300);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    }
                }

                // Final verification: Check if file still exists
                if (Files.exists(pcmFilePath)) {
                    long fileSize = Files.size(pcmFilePath);
                    logger.error("CRITICAL: Failed to delete old PCM file after {} retries! " +
                        "File still exists with {} bytes. New audio will be APPENDED to old audio!",
                        maxRetries, fileSize);

                    // Last resort: Try to truncate the file to 0 bytes
                    try {
                        Files.write(pcmFilePath, new byte[0]);
                        logger.warn("Truncated old PCM file to 0 bytes as fallback");
                    } catch (IOException truncateEx) {
                        logger.error("Failed to truncate file: {}", truncateEx.getMessage());
                    }
                } else {
                    logger.info("Old PCM file successfully deleted. Starting with clean file.");
                }
            } else {
                logger.info("No existing PCM file found. Starting with clean file.");
            }

            // Create recording session
            CallRecordingSession session = new CallRecordingSession(
                extension,
                lineId,
                recordingId,
                pcmFilePath.toFile()
            );

            activeSessions.put(lineId, session);

            logger.info("Recording session created: lineId={}, pcmFile={}", lineId, pcmFilePath.toAbsolutePath());
            return pcmFilePath.toAbsolutePath().toString();

        } catch (IOException e) {
            logger.error("Failed to start recording for line {}", lineId, e);
            return null;
        }
    }

    /**
     * Stop recording and convert PCM to WAV
     *
     * @param lineId Line identifier
     * @param recordingId Recording session ID
     */
    public void stopAndSaveRecording(String lineId, String recordingId) {
        logger.info("Stopping recording: lineId={}, recordingId={}", lineId, recordingId);

        CallRecordingSession session = activeSessions.remove(lineId);
        if (session == null) {
            logger.warn("No active recording session found for line {}", lineId);
            return;
        }

        try {
            // Close any open streams
            session.closeStreams();

            File tempAudioFile = session.getTempAudioFile();
            if (!tempAudioFile.exists() || tempAudioFile.length() == 0) {
                logger.warn("PCM file is empty or missing: {}", tempAudioFile.getAbsolutePath());
                return;
            }

            logger.info("Converting PCM to WAV: {} ({} bytes)", tempAudioFile.getName(), tempAudioFile.length());

            // Read entire PCM file
            byte[] pcmData = Files.readAllBytes(tempAudioFile.toPath());

            // Convert PCM to WAV
            AudioFormat format = new AudioFormat(
                8000.0f,  // sample rate
                16,       // sample size in bits
                1,        // channels (mono)
                true,     // signed
                false     // little endian
            );

            ByteArrayInputStream bais = new ByteArrayInputStream(pcmData);
            AudioInputStream audioInputStream = new AudioInputStream(
                bais,
                format,
                pcmData.length / format.getFrameSize()
            );

            // Create WAV directory if needed
            Path wavDir = Paths.get(WAV_DIR);
            Files.createDirectories(wavDir);

            // Generate WAV filename: {lineId}_{recordingId}.wav
            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
            String wavFileName = lineId + "_" + timestamp + ".wav";
            File wavFile = wavDir.resolve(wavFileName).toFile();

            // Write WAV file
            AudioSystem.write(audioInputStream, AudioFileFormat.Type.WAVE, wavFile);

            logger.info("WAV file saved successfully: {} ({} bytes)", wavFile.getAbsolutePath(), wavFile.length());

            // Clean up temporary PCM file
            audioInputStream.close();
            Files.deleteIfExists(tempAudioFile.toPath());

            // Clean up temporary directory if empty
            Path lineTempDir = tempAudioFile.toPath().getParent();
            if (lineTempDir != null && Files.list(lineTempDir).count() == 0) {
                Files.deleteIfExists(lineTempDir);
            }

        } catch (Exception e) {
            logger.error("Failed to save recording for line {}", lineId, e);
        }
    }

    /**
     * Pause recording for a specific line (e.g., during Hold)
     */
    public void pauseRecording(String lineId) {
        CallRecordingSession session = activeSessions.get(lineId);
        if (session != null) {
            logger.info("Pausing recording for line {}", lineId);
            // The actual pause is handled by TutorialSpeaker
            // This method is for tracking purposes
        }
    }

    /**
     * Resume recording for a specific line (e.g., after Un-Hold)
     */
    public void resumeRecording(String lineId) {
        CallRecordingSession session = activeSessions.get(lineId);
        if (session != null) {
            logger.info("Resuming recording for line {}", lineId);
            // The actual resume is handled by TutorialSpeaker
            // This method is for tracking purposes
        }
    }

    /**
     * Check if a line is currently recording
     */
    public boolean isRecording(String lineId) {
        return activeSessions.containsKey(lineId);
    }

    /**
     * Get the PCM file path for a specific line
     */
    public String getPcmFilePath(String lineId) {
        CallRecordingSession session = activeSessions.get(lineId);
        if (session != null) {
            return session.getTempAudioFile().getAbsolutePath();
        }
        return null;
    }

    /**
     * Stop all active recordings
     */
    public void stopAllRecordings() {
        logger.info("Stopping all recordings...");
        activeSessions.keySet().forEach(lineId -> {
            CallRecordingSession session = activeSessions.get(lineId);
            if (session != null) {
                stopAndSaveRecording(lineId, session.getRecordingId());
            }
        });
    }

    /**
     * Inner class to represent a recording session
     */
    public static class CallRecordingSession {
        private final String extension;
        private final String lineId;
        private final String recordingId;
        private final File tempAudioFile;
        private final long startTime;

        public CallRecordingSession(String extension, String lineId, String recordingId, File tempAudioFile) {
            this.extension = extension;
            this.lineId = lineId;
            this.recordingId = recordingId;
            this.tempAudioFile = tempAudioFile;
            this.startTime = System.currentTimeMillis();
        }

        public String getExtension() {
            return extension;
        }

        public String getLineId() {
            return lineId;
        }

        public String getRecordingId() {
            return recordingId;
        }

        public File getTempAudioFile() {
            return tempAudioFile;
        }

        public long getStartTime() {
            return startTime;
        }

        public void closeStreams() {
            // Placeholder for any stream cleanup if needed
            // The actual PCM stream is managed by TutorialSpeaker
        }
    }
}
