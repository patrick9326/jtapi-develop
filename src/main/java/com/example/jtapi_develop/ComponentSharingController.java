package com.example.jtapi_develop;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 組件共享控制器 - 專門為跨域JS組件共享提供服務
 */
@RestController
@CrossOrigin(origins = "*")
public class ComponentSharingController {

    /**
     * 提供跨域訪問的JS組件
     * GET /avaya-phone-web-component-v2.js
     */
    @GetMapping(value = "/avaya-phone-web-component-v2.js", produces = "application/javascript")
    public ResponseEntity<String> getWebComponent() {
        try {
            Resource resource = new ClassPathResource("static/avaya-phone-web-component-v2.js");
            String content = StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, "application/javascript; charset=utf-8")
                    .header(HttpHeaders.CACHE_CONTROL, "public, max-age=86400")
                    .header("Access-Control-Allow-Origin", "*")
                    .header("Access-Control-Allow-Methods", "GET, OPTIONS")
                    .header("Access-Control-Allow-Headers", "*")
                    .body(content);

        } catch (IOException e) {
            return ResponseEntity.notFound().build();
        }
    }

    /**
     * 組件使用說明
     * GET /component-usage-guide
     */
    @GetMapping(value = "/component-usage-guide", produces = "text/plain; charset=utf-8")
    public String getUsageGuide() {
        StringBuilder guide = new StringBuilder();
        guide.append("=== Avaya Phone Web Component 使用指南 ===\n\n");
        guide.append("📦 組件引入方式:\n");
        guide.append("在您的HTML頁面中加入以下代碼:\n\n");
        guide.append("<script src=\"http://您的伺服器IP:8080/avaya-phone-web-component-v2.js\"></script>\n\n");
        guide.append("📝 使用範例:\n");
        guide.append("<!DOCTYPE html>\n");
        guide.append("<html>\n");
        guide.append("<head>\n");
        guide.append("    <title>我的電話系統</title>\n");
        guide.append("</head>\n");
        guide.append("<body>\n");
        guide.append("    <!-- 引入組件 -->\n");
        guide.append("    <script src=\"http://您的伺服器IP:8080/avaya-phone-web-component-v2.js\"></script>\n\n");
        guide.append("    <!-- 使用組件 -->\n");
        guide.append("    <avaya-phone-v2></avaya-phone-v2>\n");
        guide.append("</body>\n");
        guide.append("</html>\n\n");
        guide.append("🔧 配置說明:\n");
        guide.append("1. 將 '您的伺服器IP' 替換為實際的伺服器地址\n");
        guide.append("2. 確保您的伺服器端口為 8080 (或相應端口)\n");
        guide.append("3. 組件將自動載入並提供完整的電話功能\n\n");
        guide.append("🌐 內網使用:\n");
        guide.append("- 此組件已配置CORS支援，可在內網環境中跨域使用\n");
        guide.append("- 無需額外配置，直接引用即可\n");
        guide.append("- 組件包含完整的電話控制、多線管理、監聽等功能\n\n");
        guide.append("📞 功能特性:\n");
        guide.append("- 完整的IP電話控制界面\n");
        guide.append("- 多線路管理\n");
        guide.append("- 來電監聽功能\n");
        guide.append("- 實時事件通知 (SSE)\n");
        guide.append("- 幽靈電話檢測與清除\n");
        guide.append("- UUI數據處理\n\n");
        guide.append("❗ 注意事項:\n");
        guide.append("- 組件需要與後端API服務連接才能正常工作\n");
        guide.append("- 確保網頁能夠訪問後端API服務 (通常是同一台伺服器)\n");
        guide.append("- 建議在內網環境中使用以確保安全性\n");

        return guide.toString();
    }

    /**
     * 檢查組件可用性
     * GET /component-health-check
     */
    @GetMapping("/component-health-check")
    public ResponseEntity<String> healthCheck() {
        try {
            Resource resource = new ClassPathResource("static/avaya-phone-web-component-v2.js");
            if (resource.exists()) {
                return ResponseEntity.ok()
                        .header("Access-Control-Allow-Origin", "*")
                        .body("✅ Avaya Phone Web Component 可用\n組件大小: " + resource.contentLength() + " bytes\n狀態: 正常");
            } else {
                return ResponseEntity.ok()
                        .header("Access-Control-Allow-Origin", "*")
                        .body("❌ 組件文件未找到");
            }
        } catch (IOException e) {
            return ResponseEntity.ok()
                    .header("Access-Control-Allow-Origin", "*")
                    .body("❌ 檢查組件時發生錯誤: " + e.getMessage());
        }
    }
}