package cn.workpanel.shared.api;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import java.nio.charset.StandardCharsets;

/** 统一二进制附件/导出下载响应构造：禁止缓存、强制下载并附带 nosniff 安全响应头。 */
public final class FileResponses {
    private FileResponses() { }

    public static ResponseEntity<byte[]> download(byte[] bytes, MediaType contentType, String filename) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
            .contentType(contentType)
            .body(bytes);
    }
}
