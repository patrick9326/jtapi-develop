package com.example.jtapi_develop.media;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;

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
 * Recording Strategy:
 * - Each Hold/Unhold creates separate WAV files with timestamps and UCID
 * - WavMerger later concatenates all segments with same UCID into a single stereo file
 */
public class TutorialSpeaker implements AudioSink {

    private AudioFormat format;
    private ByteArrayOutputStream wavOutputStream;
    private String codec = Audio.G711U;
    private int packetSize = 20;
    private String mediaContent = "FULL";

    // Azure Speech Transcriber (optional)
    private AzureSpeechTranscriber transcriber;

    // Extension number for file naming
    private String extension;

    // UCID (Universal Call ID) for file naming
    private String ucid;

    // Instance ID for debugging
    private static int instanceCounter = 0;
    private final int instanceId;

    public TutorialSpeaker() {
        // Initialize with correct 16-bit signed PCM format for G.711
        boolean signed = true;
        boolean bigEndian = false; // Little endian for WAV files
        int channels = 1; // Mono
        int sampleSizeInBits = 16; // 16-bit for proper G.711 conversion
        float sampleRate = 8000.0f;

        this.instanceId = ++instanceCounter;
        this.format = new AudioFormat(sampleRate, sampleSizeInBits, channels, signed, bigEndian);
        this.wavOutputStream = new ByteArrayOutputStream();
        System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "]: Initialized with AudioFormat: " + this.format);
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
     * Set the UCID (Universal Call ID) for file naming
     */
    public void setUcid(String ucid) {
        this.ucid = ucid;
        System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "]: UCID set to " + ucid);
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
     * This method is called repeatedly with incoming audio data packets.
     * It converts G.711 to PCM and writes to the in-memory stream.
     * Modified to also forward PCM data to Azure Speech Transcriber (if set).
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

            // Write to WAV file buffer
            if (wavOutputStream != null) {
                wavOutputStream.write(pcmData, 0, pcmData.length);
                bytesWritten = size;
            }

            // *** Azure Speech Integration ***
            // Forward PCM audio to Azure Speech Transcriber (if enabled)
            if (this.transcriber != null) {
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
     * This method is called when the media stream stops (e.g., call ends or Hold).
     * It saves the captured audio data as a WAV file with timestamp and UCID.
     * WavMerger will later merge all segments with the same UCID.
     */
    public void close() throws IOException {
        System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "].close(): Call ended. Preparing to save WAV file.");
        System.out.println(">>> DEBUG: close() called on speaker instance = " + System.identityHashCode(this));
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
                    prefix = "agent_";
                    role = "agent";
                    System.out.println(">>> Using agent prefix for MAIN_STATION_ONLY");
                } else if ("ALL_BUT_MAIN_STATION".equalsIgnoreCase(mediaContent)) {
                    prefix = "customer_";
                    role = "customer";
                    System.out.println(">>> Using customer prefix for ALL_BUT_MAIN_STATION");
                } else {
                    prefix = "audio_";
                    System.out.println(">>> Using default audio_ prefix for: " + mediaContent);
                }

                // Generate timestamp
                SimpleDateFormat dateFormat = new SimpleDateFormat("yyyyMMdd_HHmmss");
                String timestamp = dateFormat.format(new Date());

                // Build filename with UCID, timestamp, and extension
                String filename = prefix + timestamp;

                // *** DEBUG: Check UCID value ***
                System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "].close(): DEBUG - this.ucid value = '" + this.ucid + "'");
                System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "].close(): DEBUG - ucid is null? " + (this.ucid == null));
                if (this.ucid != null) {
                    System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "].close(): DEBUG - ucid is empty? " + this.ucid.isEmpty());
                }

                // Add UCID if available
                if (this.ucid != null && !this.ucid.isEmpty()) {
                    filename += "_UCID-" + this.ucid;
                    System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "].close(): DEBUG - UCID added to filename");
                } else {
                    System.out.println(">>> TutorialSpeaker [Instance #" + instanceId + "].close(): DEBUG - UCID NOT added (null or empty)");
                }

                // Add extension if available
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
                
                // *** 重要：重新初始化 wavOutputStream 避免下次錄音累積舊資料 ***
                wavOutputStream = new ByteArrayOutputStream();
                System.out.println(">>> Audio buffer cleared for next call");

                // *** Remix Feature: DISABLED - 改用 WavMerger 統一處理 Hold/Unhold 的多個片段 ***
                // 註解：原本的即時合併機制只能處理單一對 agent/customer 檔案
                // 現在統一由 WavMerger.mergeCallRecordings() 處理所有同 UCID 的片段
                if (role != null && this.extension != null) {
                    System.out.println(">>> WAV 片段已儲存，將由 WavMerger 在通話結束時統一合併");
                    System.out.println(">>> Role: " + role + ", Extension: " + this.extension + ", UCID: " + this.ucid);
                }

                // 原本的自動合併程式碼已停用：
                /*
                if (role != null && this.extension != null) {
                    String cacheKey = this.extension + "-" + role;
                    audioCache.put(cacheKey, audioData);
                    timestampCache.put(cacheKey, timestamp);

                    // Cache UCID if available
                    if (this.ucid != null && !this.ucid.isEmpty()) {
                        ucidCache.put(cacheKey, this.ucid);
                    }

                    System.out.println(">>> Cached " + role + " audio for extension " + this.extension + " (UCID: " + this.ucid + ")");

                    // Check if we have both agent and customer
                    String agentKey = this.extension + "-agent";
                    String customerKey = this.extension + "-customer";
                    if (audioCache.containsKey(agentKey) && audioCache.containsKey(customerKey)) {
                        System.out.println(">>> Both agent and customer available, creating stereo remix...");

                        // Get UCID from cache (prefer customer's UCID, they should be the same)
                        String cachedUcid = ucidCache.get(customerKey);

                        createStereoRemix(this.extension, audioCache.get(customerKey), audioCache.get(agentKey),
                                        timestampCache.get(customerKey), cachedUcid);

                        // Clear cache after remix
                        audioCache.remove(agentKey);
                        audioCache.remove(customerKey);
                        timestampCache.remove(agentKey);
                        timestampCache.remove(customerKey);
                        ucidCache.remove(agentKey);
                        ucidCache.remove(customerKey);
                        System.out.println(">>> Remix cache cleared for extension " + this.extension);
                    }
                }
                */

            } else {
                System.out.println(">>> No audio data was captured, skipping file save.");
            }
        } catch (Exception e) {
            System.err.println("### ERROR: Failed to save WAV file. ###");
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
