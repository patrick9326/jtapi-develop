package com.example.jtapi_develop.media;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import okhttp3.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * OpenAI 摘要輔助類別 - 供外部進程使用（靜態方法）
 *
 * 由於 Softphone 是外部進程，無法使用 Spring 的依賴注入，
 * 因此提供靜態方法來生成摘要。
 *
 * 原本是 Gemini，現已改用 Azure OpenAI GPT-4
 */
public class OpenAISummaryHelper {

    // Azure OpenAI REST API 端點模板
    private static final String AZURE_OPENAI_API_URL_TEMPLATE = "%s/openai/deployments/%s/chat/completions?api-version=%s";
    private static final String DEFAULT_MODEL = "gpt-4";
    private static final String DEFAULT_ENDPOINT = "https://nse-ce.openai.azure.com";
    private static final String DEFAULT_API_VERSION = "2023-07-01-preview";

    /**
     * 為合併後的通話記錄生成 AI 摘要（靜態方法）
     *
     * @param mergedTxtFilePath 合併後的 txt 檔案路徑
     * @param extension 分機號碼（用於推送摘要到前端）
     */
    public static void generateSummaryIfEnabled(String mergedTxtFilePath, String extension) {
        System.out.println("\n========================================");
        System.out.println("[OpenAI] 🚀 Azure OpenAI 摘要生成流程啟動");
        System.out.println("========================================");

        // 從系統屬性或環境變數讀取設定
        String apiKey = System.getProperty("OPENAI_API_KEY");
        System.out.println("[OpenAI] 🔍 從 System.getProperty 讀取 API Key: " + (apiKey != null && !apiKey.isEmpty() ? "已找到 (長度: " + apiKey.length() + ")" : "未找到"));

        if (apiKey == null || apiKey.trim().isEmpty()) {
            apiKey = System.getenv("OPENAI_API_KEY");
            System.out.println("[OpenAI] 🔍 從環境變數讀取 API Key: " + (apiKey != null && !apiKey.isEmpty() ? "已找到 (長度: " + apiKey.length() + ")" : "未找到"));
        }

        // 讀取 openai.enabled 設定
        String enabledStr = System.getProperty("openai.enabled", "false");
        boolean enabled = "true".equalsIgnoreCase(enabledStr);
        System.out.println("[OpenAI] 🔧 openai.enabled = " + enabledStr + " (boolean: " + enabled + ")");

        if (!enabled) {
            System.out.println("[OpenAI] ⚠️ 摘要功能未啟用 (openai.enabled=false)，跳過摘要生成");
            System.out.println("========================================\n");
            return;
        }

        if (apiKey == null || apiKey.trim().isEmpty()) {
            System.out.println("[OpenAI] ❌ API Key 未設定，跳過摘要生成");
            System.out.println("[OpenAI] 💡 提示: 請確認外部進程啟動時有傳遞 -DOPENAI_API_KEY 參數");
            System.out.println("========================================\n");
            return;
        }

        try {
            System.out.println("[OpenAI] ✅ 所有設定檢查通過，開始生成通話摘要...");
            System.out.println("[OpenAI] 📄 目標檔案: " + mergedTxtFilePath);

            // 讀取合併後的 txt 檔案
            Path filePath = Paths.get(mergedTxtFilePath);
            System.out.println("[OpenAI] 🔍 檢查檔案是否存在: " + filePath);

            if (!Files.exists(filePath)) {
                System.err.println("[OpenAI] ❌ 檔案不存在: " + mergedTxtFilePath);
                System.out.println("========================================\n");
                return;
            }

            System.out.println("[OpenAI] ✅ 檔案存在，開始讀取內容...");
            long fileSize = Files.size(filePath);
            System.out.println("[OpenAI] 📊 檔案大小: " + fileSize + " bytes");

            // 準備摘要檔案路徑
            String summaryFileName = filePath.getFileName().toString().replace(".txt", "_summary.txt");
            Path summaryFilePath = filePath.getParent().resolve(summaryFileName);

            // 檢查摘要檔案是否已存在(避免重複生成)
            if (Files.exists(summaryFilePath)) {
                System.out.println("[OpenAI] ⚠️ 摘要檔案已存在，跳過重複生成: " + summaryFilePath);
                System.out.println("[OpenAI] 📄 摘要檔案大小: " + Files.size(summaryFilePath) + " bytes");

                // 但仍然讀取現有摘要並推送到前端(以防第一次推送失敗)
                if (extension != null && !extension.trim().isEmpty()) {
                    try {
                        String existingSummary = Files.readString(summaryFilePath);
                        System.out.println("[OpenAI] 📤 推送現有摘要到前端 (長度: " + existingSummary.length() + " 字元)");
                        pushSummaryToFrontend(extension, existingSummary, mergedTxtFilePath);
                    } catch (Exception e) {
                        System.err.println("[OpenAI] ❌ 讀取現有摘要失敗: " + e.getMessage());
                    }
                } else {
                    System.out.println("[OpenAI] ⚠️ 分機號碼為空，跳過推送摘要到前端");
                }

                System.out.println("========================================\n");
                return;
            }

            String transcriptContent = Files.readString(filePath);
            if (transcriptContent == null || transcriptContent.trim().isEmpty()) {
                System.err.println("[OpenAI] ⚠️ 檔案內容為空");
                System.out.println("========================================\n");
                return;
            }

            System.out.println("[OpenAI] ✅ 檔案內容讀取成功，長度: " + transcriptContent.length() + " 字元");
            System.out.println("[OpenAI] 📝 內容預覽 (前 200 字元): " + transcriptContent.substring(0, Math.min(200, transcriptContent.length())));

            // 呼叫 Azure OpenAI API 生成摘要
            System.out.println("[OpenAI] 🌐 準備呼叫 Azure OpenAI API...");
            String summary = callOpenAIAPI(apiKey, transcriptContent);

            if (summary != null && !summary.trim().isEmpty()) {
                System.out.println("[OpenAI] ✅ API 返回成功，摘要長度: " + summary.length() + " 字元");

                // 儲存摘要到同一目錄
                Files.writeString(summaryFilePath, summary);

                System.out.println("[OpenAI] 💾 摘要已儲存: " + summaryFilePath);
                System.out.println("[OpenAI] 📄 摘要檔案大小: " + Files.size(summaryFilePath) + " bytes");

                // 推送摘要到前端
                if (extension != null && !extension.trim().isEmpty()) {
                    pushSummaryToFrontend(extension, summary, mergedTxtFilePath);
                } else {
                    System.out.println("[OpenAI] ⚠️ 分機號碼為空，跳過推送摘要到前端");
                }

                System.out.println("========================================\n");
            } else {
                System.err.println("[OpenAI] ⚠️ OpenAI 返回空白摘要");
                System.out.println("========================================\n");
            }

        } catch (Exception e) {
            System.err.println("[OpenAI] ❌ 生成摘要失敗: " + e.getMessage());
            System.err.println("[OpenAI] 🔍 錯誤類型: " + e.getClass().getName());
            e.printStackTrace();
            System.out.println("========================================\n");
        }
    }

    /**
     * 呼叫 Azure OpenAI API
     */
    private static String callOpenAIAPI(String apiKey, String transcriptContent) {
        OkHttpClient client = null;
        try {
            // 建立 HTTP Client
            client = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();

            Gson gson = new Gson();

            // 建立提示詞
            String systemPrompt = buildSystemPrompt();
            String userPrompt = "以下是通話記錄內容：\n\n" + transcriptContent;

            // 從系統屬性讀取設定
            String modelName = System.getProperty("openai.model.name", DEFAULT_MODEL);
            String apiEndpoint = System.getProperty("openai.api.endpoint", DEFAULT_ENDPOINT);
            String apiVersion = System.getProperty("openai.api.version", DEFAULT_API_VERSION);

            // 移除 endpoint 末尾的斜線（如果有）
            String cleanEndpoint = apiEndpoint.endsWith("/") ? apiEndpoint.substring(0, apiEndpoint.length() - 1) : apiEndpoint;

            // 建立 API URL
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
                .addHeader("api-key", apiKey)
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build();

            System.out.println("[OpenAI] 🌐 正在呼叫 Azure OpenAI API (" + modelName + ")...");
            System.out.println("[OpenAI] 📍 端點: " + apiEndpoint);

            // 發送請求
            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    System.err.println("[OpenAI] ❌ API 請求失敗: HTTP " + response.code());
                    if (response.body() != null) {
                        System.err.println("[OpenAI] 錯誤內容: " + response.body().string());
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
                                    System.out.println("[OpenAI] ✅ API 回應成功，摘要長度: " + text.length() + " 字元");
                                    return text;
                                }
                            }
                        }
                    }
                }

                System.err.println("[OpenAI] ⚠️ 無法從 API 回應中提取文字");
                return null;
            }

        } catch (IOException e) {
            System.err.println("[OpenAI] ❌ 網路錯誤: " + e.getMessage());
            return null;
        } catch (Exception e) {
            System.err.println("[OpenAI] ❌ 未預期的錯誤: " + e.getMessage());
            e.printStackTrace();
            return null;
        }
    }

    /**
     * 建立系統提示詞（參考 Python 版本的提示詞）
     */
    private static String buildSystemPrompt() {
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
     * 推送摘要到前端
     *
     * @param extension 分機號碼
     * @param summary 摘要內容
     * @param mergedTxtFilePath 合併後的 txt 檔案路徑 (用於提取 UCID)
     */
    private static void pushSummaryToFrontend(String extension, String summary, String mergedTxtFilePath) {
        OkHttpClient client = null;
        try {
            System.out.println("[OpenAI] 🚀 準備推送摘要到前端...");
            System.out.println("[OpenAI] 📞 分機: " + extension);
            System.out.println("[OpenAI] 📝 摘要長度: " + summary.length() + " 字元");

            // 建立 HTTP Client
            client = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .build();

            com.google.gson.Gson gson = new com.google.gson.Gson();

            // 從檔案路徑提取 UCID (檔名格式: extension_YYMMDD_HHMMSS_UCID.txt)
            String ucid = null;
            try {
                String fileName = new java.io.File(mergedTxtFilePath).getName();
                String[] parts = fileName.replace(".txt", "").split("_");
                if (parts.length >= 4) {
                    ucid = parts[3]; // UCID 在第4個位置
                    System.out.println("[OpenAI] 📋 從檔名提取 UCID: " + ucid);
                }
            } catch (Exception e) {
                System.out.println("[OpenAI] ⚠️ 無法從檔名提取 UCID: " + e.getMessage());
            }

            // 建立請求 JSON
            com.google.gson.JsonObject requestBody = new com.google.gson.JsonObject();
            requestBody.addProperty("extension", extension);
            requestBody.addProperty("summary", summary);
            if (ucid != null) {
                requestBody.addProperty("ucid", ucid);
            }

            // 建立 HTTP 請求
            RequestBody body = RequestBody.create(
                gson.toJson(requestBody),
                MediaType.parse("application/json; charset=utf-8")
            );

            // 使用 localhost 連接主進程
            String apiUrl = "http://localhost:8080/api/unified-phone/push-summary";

            Request request = new Request.Builder()
                .url(apiUrl)
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build();

            System.out.println("[OpenAI] 🌐 正在呼叫推送 API: " + apiUrl);

            // 發送請求
            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    System.err.println("[OpenAI] ❌ 推送摘要失敗: HTTP " + response.code());
                    if (response.body() != null) {
                        System.err.println("[OpenAI] 錯誤內容: " + response.body().string());
                    }
                    return;
                }

                // 解析回應
                if (response.body() != null) {
                    String responseBody = response.body().string();
                    System.out.println("[OpenAI] ✅ 推送成功，伺服器回應: " + responseBody);
                }
            }

        } catch (IOException e) {
            System.err.println("[OpenAI] ❌ 推送摘要時發生網路錯誤: " + e.getMessage());
            e.printStackTrace();
        } catch (Exception e) {
            System.err.println("[OpenAI] ❌ 推送摘要時發生未預期的錯誤: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
