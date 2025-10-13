package com.example.jtapi_develop.media;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.ConcurrentHashMap;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import com.avaya.api.media.audio.Audio;
import com.avaya.api.media.channels.AudioSink;
import com.avaya.mvcs.media.audio.Codec;
import com.avaya.mvcs.media.audio.ConversionTool;

// Import Azure Speech Transcriber
import com.example.jtapi_develop.dmcc.AzureSpeechTranscriber;

/**
 * A corrected version of TutorialSpeaker that functions as a WAV file recorder.
 * It no longer attempts to play audio, preventing system errors, and uses the correct
 * 16-bit audio format for G.711 data.
 *
 * Modified to support Azure Speech-to-Text integration:
 * - Can optionally forward PCM audio to AzureSpeechTranscriber for real-time transcription
 * - Audio is simultaneously saved to WAV file and sent to Azure (if transcriber is set)
 *
 * One Line One File Recording Mode:
 * - Uses FileOutputStream to write directly to disk (Append mode)
 * - Supports pause/resume during Hold without creating new files
 * - Each line (L1/L2/L3) maintains a continuous PCM file throughout the call
 */
public class TutorialSpeaker implements AudioSink {

    private AudioFormat format;
    private String codec = Audio.G711U;
    private int packetSize = 20;
    private String mediaContent = "FULL";

    // Azure Speech Transcriber (optional)
    private AzureSpeechTranscriber transcriber;

    // Extension number for line identification
    private String extension;

    // *** One Line One File Recording Mode ***
    private FileOutputStream pcmStream;         // Direct disk write stream
    private String currentLineId;               // Current line ID (e.g., "1420_L1")
    private String currentRecordingId;          // Current recording session ID
    private boolean isRecording = false;        // Recording state
    private boolean isPaused = false;           // Pause state (for Hold)
    private String currentPcmFilePath;          // Current PCM file path

    // Legacy mode: for backward compatibility (only used when not in line recording mode)
    private ByteArrayOutputStream wavOutputStream;
    private static final ConcurrentHashMap<String, byte[]> audioCache = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> timestampCache = new ConcurrentHashMap<>();

    public TutorialSpeaker() {
        // Initialize with correct 16-bit signed PCM format for G.711
        boolean signed = true;
        boolean bigEndian = false; // Little endian for WAV files
        int channels = 1; // Mono
        int sampleSizeInBits = 16; // 16-bit for proper G.711 conversion
        float sampleRate = 8000.0f;

        this.format = new AudioFormat(sampleRate, sampleSizeInBits, channels, signed, bigEndian);
        this.wavOutputStream = new ByteArrayOutputStream();
        System.out.println(">>> TutorialSpeaker: Initialized with AudioFormat: " + this.format);
    }

    /**
     * Set the audio codec and packet size.
     */
    public void setCodec(String codec, int packetSize) {
        System.out.println(">>> TutorialSpeaker: Setting codec to " + codec + ", packetSize to " + packetSize);
        this.codec = codec;
        this.packetSize = packetSize;
    }

    /**
     * Set the media content mode to determine file naming.
     */
    public void setMediaContent(String mediaContent) {
        this.mediaContent = mediaContent;
        System.out.println(">>> TutorialSpeaker: Media content set to " + mediaContent);
    }

    /**
     * Set the extension number for remix feature
     */
    public void setExtension(String extension) {
        this.extension = extension;
        System.out.println(">>> TutorialSpeaker: Extension set to " + extension);
    }

    /**
     * Set the Azure Speech Transcriber for real-time speech-to-text
     * @param transcriber The AzureSpeechTranscriber instance to use
     */
    public void setTranscriber(AzureSpeechTranscriber transcriber) {
        this.transcriber = transcriber;
        if (transcriber != null) {
            System.out.println(">>> TutorialSpeaker: Azure Speech Transcriber enabled for role: " + transcriber.getRole());
        }
    }

    /**
     * Start recording to a specific PCM file (One Line One File mode)
     * @param lineId Line identifier (e.g., "1420_L1")
     * @param recordingId Recording session identifier
     * @param pcmFilePath Absolute path to the PCM file to write
     */
    public void startRecording(String lineId, String recordingId, String pcmFilePath) {
        System.out.println(">>> TutorialSpeaker.startRecording()");
        System.out.println("    Line ID: " + lineId);
        System.out.println("    Recording ID: " + recordingId);
        System.out.println("    PCM File: " + pcmFilePath);

        try {
            // Close any existing stream
            if (pcmStream != null) {
                System.out.println(">>> Closing existing PCM stream before starting new recording");
                pcmStream.close();
            }

            // Create parent directory if needed
            File pcmFile = new File(pcmFilePath);
            File parentDir = pcmFile.getParentFile();
            if (parentDir != null && !parentDir.exists()) {
                parentDir.mkdirs();
                System.out.println(">>> Created directory: " + parentDir.getAbsolutePath());
            }

            // Open FileOutputStream in APPEND mode
            this.pcmStream = new FileOutputStream(pcmFile, true);
            this.currentLineId = lineId;
            this.currentRecordingId = recordingId;
            this.currentPcmFilePath = pcmFilePath;
            this.isRecording = true;
            this.isPaused = false;

            System.out.println(">>> Recording started. File stream opened in APPEND mode.");
            System.out.println(">>> File size before recording: " + pcmFile.length() + " bytes");

        } catch (IOException e) {
            System.err.println("### ERROR: Failed to start recording: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Pause recording (e.g., during Hold)
     */
    public void pauseRecording() {
        if (isRecording && !isPaused) {
            this.isPaused = true;
            System.out.println(">>> TutorialSpeaker.pauseRecording(): Line " + currentLineId + " recording PAUSED");
        }
    }

    /**
     * Resume recording (e.g., after Un-Hold)
     */
    public void resumeRecording() {
        if (isRecording && isPaused) {
            this.isPaused = false;
            System.out.println(">>> TutorialSpeaker.resumeRecording(): Line " + currentLineId + " recording RESUMED");
        }
    }

    /**
     * Stop recording and close the stream (but don't delete the file)
     */
    public void stopRecording() {
        System.out.println(">>> TutorialSpeaker.stopRecording()");
        try {
            if (pcmStream != null) {
                pcmStream.flush();
                pcmStream.close();

                File pcmFile = new File(currentPcmFilePath);
                System.out.println(">>> PCM stream closed. Final file size: " + pcmFile.length() + " bytes");

                pcmStream = null;
            }

            this.isRecording = false;
            this.isPaused = false;
            System.out.println(">>> Recording stopped for line: " + currentLineId);

        } catch (IOException e) {
            System.err.println("### ERROR: Failed to stop recording: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Check if currently recording
     */
    public boolean isRecording() {
        return isRecording;
    }

    /**
     * Check if recording is paused
     */
    public boolean isPaused() {
        return isPaused;
    }

    /**
     * Get current line ID
     */
    public String getCurrentLineId() {
        return currentLineId;
    }

    /**
     * This method is called repeatedly with incoming audio data packets.
     * It converts G.711 to PCM and writes to disk stream or memory buffer.
     * Modified to support both One Line One File mode and legacy mode.
     * Also forwards PCM data to Azure Speech Transcriber (if set).
     */
    public int write(ByteBuffer src) throws IOException {
        int bytesWritten = 0;
        try {
            Codec sourceCodec = Codec.getCodec(getCodec(), getPacketSize());
            byte[] sounddata = new byte[sourceCodec.getPacketSizeInBytes()];
            int size = Math.min(sounddata.length, src.remaining());
            src.get(sounddata, 0, size);

            // Convert G.711 to 16-bit PCM
            byte[] pcmData = new byte[size * 2]; // 16-bit = 2 bytes per sample
            if (Audio.G711U.equals(getCodec())) {
                ConversionTool.ulaw2pcm16(sounddata, 0, pcmData, 0, size, false);
            } else if (Audio.G711A.equals(getCodec())) {
                ConversionTool.alaw2pcm16(sounddata, 0, pcmData, 0, size, false);
            } else {
                // For other codecs, just copy the data
                System.arraycopy(sounddata, 0, pcmData, 0, size);
                pcmData = sounddata;
            }

            // *** One Line One File Mode: Write to disk stream (Append mode) ***
            if (pcmStream != null && isRecording && !isPaused) {
                pcmStream.write(pcmData, 0, pcmData.length);
                bytesWritten = size;
            }
            // *** Legacy Mode: Write to memory buffer ***
            else if (wavOutputStream != null) {
                wavOutputStream.write(pcmData, 0, pcmData.length);
                bytesWritten = size;
            }

            // *** Azure Speech Integration ***
            // Forward PCM audio to Azure Speech Transcriber (if enabled)
            if (this.transcriber != null && !isPaused) {
                // Make a copy to avoid buffer reuse issues
                byte[] audioChunk = new byte[pcmData.length];
                System.arraycopy(pcmData, 0, audioChunk, 0, pcmData.length);
                this.transcriber.writeAudio(audioChunk);
            }

        } catch (Exception e) {
            System.out.println("Recording error: " + e.getMessage());
        }
        return bytesWritten;
    }

    /**
     * This method is called when the media stream stops (e.g., MediaStopEvent).
     *
     * In One Line One File mode:
     * - Does NOT close pcmStream (keeps it open for next MediaStartEvent)
     * - Only pauses recording temporarily
     * - The stream will be closed when stopRecording() is explicitly called
     *
     * In Legacy mode:
     * - Saves captured audio data from memory as WAV file
     * - Performs remix if both TX/RX are available
     */
    public void close() throws IOException {
        System.out.println(">>> TutorialSpeaker.close(): Media stopped event received.");

        // *** One Line One File Mode: Just pause, don't close the stream ***
        if (pcmStream != null && isRecording) {
            System.out.println(">>> One Line One File mode: Pausing recording (stream remains open)");
            this.isPaused = true;
            // DO NOT close pcmStream here - it will be closed by stopRecording()
            return;
        }

        // *** Legacy Mode: Save to WAV file ***
        System.out.println(">>> Legacy mode: Preparing to save WAV file.");
        System.out.println(">>> Current mediaContent setting: '" + mediaContent + "'");

        try {
            if (wavOutputStream != null && wavOutputStream.size() > 0) {

                byte[] audioData = wavOutputStream.toByteArray();
                ByteArrayInputStream bais = new ByteArrayInputStream(audioData);

                // Create an AudioInputStream from our captured data and the CORRECT format.
                AudioInputStream audioInputStream = new AudioInputStream(bais, format, audioData.length / format.getFrameSize());

                // Determine file prefix based on media content setting
                String prefix;
                String role = null;
                if ("MAIN_STATION_ONLY".equalsIgnoreCase(mediaContent)) {
                    prefix = "tx_";
                    role = "TX";
                    System.out.println(">>> Using TX prefix for MAIN_STATION_ONLY");
                } else if ("ALL_BUT_MAIN_STATION".equalsIgnoreCase(mediaContent)) {
                    prefix = "rx_";
                    role = "RX";
                    System.out.println(">>> Using RX prefix for ALL_BUT_MAIN_STATION");
                } else {
                    prefix = "audio_";
                    System.out.println(">>> Using default audio_ prefix for: " + mediaContent);
                }

                // Generate timestamp
                SimpleDateFormat dateFormat = new SimpleDateFormat("yyyyMMdd_HHmmss");
                String timestamp = dateFormat.format(new Date());

                // Add extension to filename if available
                String filename = prefix + timestamp;
                if (this.extension != null && !this.extension.isEmpty()) {
                    filename += "_" + this.extension;
                }
                filename += ".wav";

                // Define the output file path with prefix and timestamp
                File outputFile = new File("recording/wav/" + filename);
                System.out.println(">>> Saving " + audioData.length + " bytes of audio to: " + outputFile.getAbsolutePath());

                // Write the WAV file. This method automatically adds the required WAV header.
                AudioSystem.write(audioInputStream, AudioFileFormat.Type.WAVE, outputFile);

                System.out.println(">>> WAV file saved successfully!");

                // Clean up streams.
                audioInputStream.close();
                wavOutputStream.close();

                // *** Remix Feature: Cache audio data and create remix if both TX/RX available ***
                if (role != null && this.extension != null) {
                    String cacheKey = this.extension + "-" + role;
                    audioCache.put(cacheKey, audioData);
                    timestampCache.put(cacheKey, timestamp);
                    System.out.println(">>> Cached " + role + " audio for extension " + this.extension);

                    // Check if we have both TX and RX
                    String txKey = this.extension + "-TX";
                    String rxKey = this.extension + "-RX";
                    if (audioCache.containsKey(txKey) && audioCache.containsKey(rxKey)) {
                        System.out.println(">>> Both TX and RX available, creating stereo remix...");
                        createStereoRemix(this.extension, audioCache.get(rxKey), audioCache.get(txKey),
                                        timestampCache.get(rxKey));

                        // Clear cache after remix
                        audioCache.remove(txKey);
                        audioCache.remove(rxKey);
                        timestampCache.remove(txKey);
                        timestampCache.remove(rxKey);
                        System.out.println(">>> Remix cache cleared for extension " + this.extension);
                    }
                }

            } else {
                System.out.println(">>> No audio data was captured, skipping file save.");
            }
        } catch (Exception e) {
            System.err.println("### ERROR: Failed to save WAV file. ###");
            e.printStackTrace();
        }
    }

    /**
     * Creates a stereo WAV file with RX on left channel and TX on right channel
     */
    private void createStereoRemix(String extension, byte[] rxData, byte[] txData, String timestamp) {
        try {
            System.out.println(">>> Creating stereo remix for extension " + extension);

            // Use the shorter length to avoid index out of bounds
            int minLength = Math.min(rxData.length, txData.length);
            int samples = minLength / 2; // 16-bit = 2 bytes per sample

            // Create stereo audio data: interleave RX (left) and TX (right)
            byte[] stereoData = new byte[samples * 4]; // 2 channels × 2 bytes per sample
            ByteBuffer rxBuffer = ByteBuffer.wrap(rxData).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer txBuffer = ByteBuffer.wrap(txData).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer stereoBuffer = ByteBuffer.wrap(stereoData).order(ByteOrder.LITTLE_ENDIAN);

            for (int i = 0; i < samples; i++) {
                short rxSample = rxBuffer.getShort();
                short txSample = txBuffer.getShort();
                stereoBuffer.putShort(rxSample); // Left channel (RX)
                stereoBuffer.putShort(txSample); // Right channel (TX)
            }

            // Create stereo audio format
            AudioFormat stereoFormat = new AudioFormat(
                8000.0f,  // sample rate
                16,       // sample size in bits
                2,        // channels (stereo)
                true,     // signed
                false     // little endian
            );

            // Create audio input stream
            ByteArrayInputStream bais = new ByteArrayInputStream(stereoData);
            AudioInputStream stereoStream = new AudioInputStream(
                bais,
                stereoFormat,
                stereoData.length / stereoFormat.getFrameSize()
            );

            // Save to file with "remix_" prefix and extension
            File remixFile = new File("recording/wav/remix_" + timestamp + "_" + extension + ".wav");
            AudioSystem.write(stereoStream, AudioFileFormat.Type.WAVE, remixFile);

            System.out.println(">>> Stereo remix saved: " + remixFile.getAbsolutePath());
            System.out.println(">>> Remix details: " + samples + " samples, left=RX, right=TX");

            stereoStream.close();

        } catch (Exception e) {
            System.err.println("### ERROR: Failed to create stereo remix. ###");
            e.printStackTrace();
        }
    }

    /** Return the status of the Speaker */
    public boolean isOpen() {
        return true;
    }

    /** Gets the codec of the Audio RTP Stream being used by the Speaker. */
    public String getCodec() {
        return codec;
    }

    /** Gets the packetSize of the Audio RTP Stream being used by the Speaker. */
    public int getPacketSize() {
        return packetSize;
    }
}
