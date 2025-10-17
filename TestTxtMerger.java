public class TestTxtMerger {
    public static void main(String[] args) {
        System.out.println("=== 測試 TxtMerger ===");

        // 測試合併 UCID: 6552, 分機: 1420
        com.example.jtapi_develop.media.TxtMerger.mergeCallTranscripts("6552", "1420");

        System.out.println("\n測試完成！請檢查 recording/txt/ 目錄");
    }
}
