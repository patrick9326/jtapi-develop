package com.example.jtapi_develop.service;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * OpenAI API 服務 - 使用 Azure OpenAI REST API
 *
 * 原本是 Gemini，現已改用 Azure OpenAI GPT-4
 */
@Service
public class OpenAIService {

    private static final Logger logger = LoggerFactory.getLogger(OpenAIService.class);

    // Azure OpenAI REST API 端點
    private static final String AZURE_OPENAI_API_URL_TEMPLATE = "%s/openai/deployments/%s/chat/completions?api-version=%s";

    // 從 application.properties 讀取設定
    @Value("${openai.api.key:}")
    private String apiKey;

    @Value("${openai.api.endpoint:https://nse-ce.openai.azure.com/}")
    private String apiEndpoint;

    @Value("${openai.api.version:2023-07-01-preview}")
    private String apiVersion;

    @Value("${openai.model.name:gpt-4}")
    private String modelName;

    @Value("${openai.enabled:false}")
    private boolean enabled;

    private OkHttpClient httpClient;
    private Gson gson;
    private String effectiveApiKey;

    @PostConstruct
    public void init() {
        if (!enabled) {
            logger.info("OpenAI API 服務已停用 (openai.enabled=false)");
            return;
        }

        // 優先使用環境變數中的 API Key
        effectiveApiKey = System.getenv("OPENAI_API_KEY");
        if (effectiveApiKey == null || effectiveApiKey.trim().isEmpty()) {
            effectiveApiKey = apiKey;
        }

        if (effectiveApiKey == null || effectiveApiKey.trim().isEmpty()) {
            logger.warn("⚠️ OpenAI API Key 未設定，摘要功能將無法使用");
            logger.warn("請設定環境變數 OPENAI_API_KEY 或在 application.properties 中設定 openai.api.key");
            enabled = false;
            return;
        }

        try {
            // 建立 HTTP Client
            httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();

            gson = new Gson();

            logger.info("✅ Azure OpenAI API 服務初始化成功");
            logger.info("   - Endpoint: {}", apiEndpoint);
            logger.info("   - Model: {}", modelName);
            logger.info("   - API Version: {}", apiVersion);
            logger.info("   - API Key: {}...{}",
                effectiveApiKey.substring(0, Math.min(10, effectiveApiKey.length())),
                effectiveApiKey.length() > 10 ? effectiveApiKey.substring(effectiveApiKey.length() - 4) : "");

        } catch (Exception e) {
            logger.error("❌ Azure OpenAI API 初始化失敗: {}", e.getMessage());
            logger.error("錯誤詳情: ", e);
            enabled = false;
        }
    }

    /**
     * 為合併後的通話記錄生成摘要
     *
     * @param mergedTxtFilePath 合併後的 txt 檔案路徑
     * @return 摘要內容，如果失敗則返回 null
     */
    public String generateCallSummary(String mergedTxtFilePath) {
        if (!enabled || httpClient == null) {
            logger.debug("OpenAI API 未啟用，跳過摘要生成");
            return null;
        }

        try {
            // 讀取合併後的 txt 檔案內容
            Path filePath = Paths.get(mergedTxtFilePath);
            if (!Files.exists(filePath)) {
                logger.error("檔案不存在: {}", mergedTxtFilePath);
                return null;
            }

            String transcriptContent = Files.readString(filePath);
            if (transcriptContent == null || transcriptContent.trim().isEmpty()) {
                logger.warn("檔案內容為空: {}", mergedTxtFilePath);
                return null;
            }

            logger.info("📄 開始為通話記錄生成摘要: {}", filePath.getFileName());
            logger.debug("通話記錄長度: {} 字元", transcriptContent.length());

            // 生成摘要
            String summary = generateContent(transcriptContent);

            if (summary != null && !summary.trim().isEmpty()) {
                // 將摘要保存到同一目錄，檔名加上 _summary
                String summaryFileName = filePath.getFileName().toString().replace(".txt", "_summary.txt");
                Path summaryFilePath = filePath.getParent().resolve(summaryFileName);
                Files.writeString(summaryFilePath, summary);
                logger.info("✅ 摘要已保存: {}", summaryFilePath);
                return summary;
            } else {
                logger.warn("⚠️ OpenAI 返回空白摘要");
                return null;
            }

        } catch (Exception e) {
            logger.error("生成摘要時發生錯誤: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * 使用 Azure OpenAI REST API 生成內容
     *
     * @param transcriptContent 通話記錄內容
     * @return 生成的摘要文字
     */
    private String generateContent(String transcriptContent) {
        try {
            // 建立完整的提示詞
            String systemPrompt = buildSystemPrompt();
            String userPrompt = "以下是通話記錄內容：\n\n" + transcriptContent;

            // 移除 endpoint 末尾的斜線（如果有）
            String cleanEndpoint = apiEndpoint.endsWith("/") ? apiEndpoint.substring(0, apiEndpoint.length() - 1) : apiEndpoint;

            // 建立 API 請求 URL
            String apiUrl = String.format(AZURE_OPENAI_API_URL_TEMPLATE, cleanEndpoint, modelName, apiVersion);

            // 建立請求 JSON (Azure OpenAI 格式)
            JsonObject requestBody = new JsonObject();
            JsonArray messages = new JsonArray();

            // System message
            JsonObject systemMessage = new JsonObject();
            systemMessage.addProperty("role", "system");
            systemMessage.addProperty("content", systemPrompt);
            messages.add(systemMessage);

            // User message
            JsonObject userMessage = new JsonObject();
            userMessage.addProperty("role", "user");
            userMessage.addProperty("content", userPrompt);
            messages.add(userMessage);

            requestBody.add("messages", messages);
            requestBody.addProperty("temperature", 0);
            requestBody.addProperty("max_tokens", 500);

            // 建立 HTTP 請求
            RequestBody body = RequestBody.create(
                gson.toJson(requestBody),
                MediaType.parse("application/json; charset=utf-8")
            );

            Request request = new Request.Builder()
                .url(apiUrl)
                .addHeader("api-key", effectiveApiKey)
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build();

            logger.debug("正在呼叫 Azure OpenAI API...");

            // 發送請求
            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    logger.error("Azure OpenAI API 請求失敗: HTTP {}", response.code());
                    if (response.body() != null) {
                        String errorBody = response.body().string();
                        logger.error("錯誤內容: {}", errorBody);
                    }
                    return null;
                }

                // 解析回應 (OpenAI 格式)
                if (response.body() != null) {
                    String responseBody = response.body().string();
                    JsonObject responseJson = gson.fromJson(responseBody, JsonObject.class);

                    // 提取文字內容
                    if (responseJson.has("choices")) {
                        JsonArray choices = responseJson.getAsJsonArray("choices");
                        if (choices.size() > 0) {
                            JsonObject choice = choices.get(0).getAsJsonObject();
                            if (choice.has("message")) {
                                JsonObject message = choice.getAsJsonObject("message");
                                if (message.has("content")) {
                                    String text = message.get("content").getAsString();
                                    logger.debug("Azure OpenAI API 回應長度: {} 字元", text.length());
                                    return text;
                                }
                            }
                        }
                    }
                }

                logger.warn("⚠️ 無法從 Azure OpenAI API 回應中提取文字");
                return null;
            }

        } catch (IOException e) {
            logger.error("呼叫 Azure OpenAI API 時發生網路錯誤: {}", e.getMessage(), e);
            return null;
        } catch (Exception e) {
            logger.error("呼叫 Azure OpenAI API 時發生未預期的錯誤: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * 建立系統提示詞（參考 Python 版本的提示詞）
     *
     * @return 系統提示詞
     */
    private String buildSystemPrompt() {
        return """
                你是一個專業的客服經理和通話分析專家。
                請根據提供的通話記錄（STT轉文字結果）生成一份結構化的通話摘要。

                摘要應包含以下內容：
                1. **通話概述**：簡述此通話的主要目的和情境（1-2句話）
                2. **客戶需求/問題**：列出客戶提出的主要需求或問題（條列式，最多5項）
                3. **客服回應**：總結客服人員的處理方式和提供的解決方案（1-2句話）
                4. **關鍵資訊**：記錄重要的訂單號、產品名稱、價格等關鍵資料（條列式）
                5. **通話結果**：說明問題是否解決、後續行動項目（1-2句話）
                6. **服務品質評估**：評價客服態度和專業度（1句話）

                **重要限制**：
                - 摘要總長度必須嚴格控制在 500-600 字（中文字元）之間
                - 使用精簡、專業的語言
                - 避免冗長的描述，只保留最關鍵的資訊
                - 如果內容過多，優先保留問題、解決方案和結果
                """;
    }

    /**
     * 檢查 OpenAI API 是否可用
     *
     * @return true 如果服務已啟用且已初始化
     */
    public boolean isEnabled() {
        return enabled && httpClient != null;
    }

    /**
     * 測試 Azure OpenAI API 連線
     *
     * @return 測試結果訊息
     */
    public String testConnection() {
        if (!enabled || httpClient == null) {
            return "❌ Azure OpenAI API 未啟用或初始化失敗";
        }

        try {
            String testPrompt = "請用繁體中文回答：你好嗎？（請簡短回答，不超過20字）";

            // 移除 endpoint 末尾的斜線（如果有）
            String cleanEndpoint = apiEndpoint.endsWith("/") ? apiEndpoint.substring(0, apiEndpoint.length() - 1) : apiEndpoint;

            // 建立 API URL
            String apiUrl = String.format(AZURE_OPENAI_API_URL_TEMPLATE, cleanEndpoint, modelName, apiVersion);

            // 建立請求 JSON
            JsonObject requestBody = new JsonObject();
            JsonArray messages = new JsonArray();

            JsonObject userMessage = new JsonObject();
            userMessage.addProperty("role", "user");
            userMessage.addProperty("content", testPrompt);
            messages.add(userMessage);

            requestBody.add("messages", messages);
            requestBody.addProperty("temperature", 0);
            requestBody.addProperty("max_tokens", 50);

            RequestBody body = RequestBody.create(
                gson.toJson(requestBody),
                MediaType.parse("application/json; charset=utf-8")
            );

            Request request = new Request.Builder()
                .url(apiUrl)
                .addHeader("api-key", effectiveApiKey)
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    String responseBody = response.body().string();
                    JsonObject responseJson = gson.fromJson(responseBody, JsonObject.class);

                    if (responseJson.has("choices")) {
                        JsonArray choices = responseJson.getAsJsonArray("choices");
                        if (choices.size() > 0) {
                            JsonObject choice = choices.get(0).getAsJsonObject();
                            if (choice.has("message")) {
                                JsonObject message = choice.getAsJsonObject("message");
                                if (message.has("content")) {
                                    String result = message.get("content").getAsString();
                                    return "✅ Azure OpenAI API 連線測試成功！\n端點: " + apiEndpoint + "\n模型: " + modelName + "\n回應: " + result;
                                }
                            }
                        }
                    }
                }
                return "❌ Azure OpenAI API 連線測試失敗：無法取得回應";
            }
        } catch (Exception e) {
            return "❌ Azure OpenAI API 連線測試失敗: " + e.getMessage();
        }
    }
}
