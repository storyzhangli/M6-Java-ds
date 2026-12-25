package com.zl.d72.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d72.tool.ToolCatalog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具目录加载器：读 classpath:tool-catalog/**，逐件解析并计 SHA256（KP10 契约冻结可核）。
 *
 * <p>资源缺失/JSON 非法=启动失败（目录即契约，禁静默降级）。产出
 * {@link LoadedCatalog}：目录根 + 每工具 schema JsonNode 与摘要，供
 * {@link ToolCatalog} 构造期交叉校验。</p>
 */
public final class ToolCatalogLoader {

    public static final String CATALOG_RESOURCE = "tool-catalog/tool-catalog.json";
    public static final String MATRIX_RESOURCE = "tool-catalog/permission-side-effect-matrix.json";

    private final ObjectMapper mapper = new ObjectMapper();

    /** 加载结果：目录 JSON、矩阵 JSON、schema 资源映射（键=toolName）。 */
    public record LoadedCatalog(JsonNode root, JsonNode matrix,
                                Map<String, JsonNode> schemas,
                                Map<String, String> schemaSha256,
                                String catalogSha256) {
    }

    public LoadedCatalog load() {
        try {
            byte[] catalogBytes = readAll(CATALOG_RESOURCE);
            JsonNode root = mapper.readTree(catalogBytes);
            JsonNode matrix = mapper.readTree(readAll(MATRIX_RESOURCE));
            Map<String, JsonNode> schemas = new LinkedHashMap<>();
            Map<String, String> schemaSha = new LinkedHashMap<>();
            for (JsonNode tool : root.path("tools")) {
                String toolName = tool.path("toolName").asText();
                // 契约键名=schemaRef（tool-catalog.json 冻结口径）；schemaResource 为兼容别名
                String schemaResource = tool.path("schemaRef")
                        .asText(tool.path("schemaResource").asText());
                // classpath:... 前缀剥离后逐件读取（加载期校验存在性，Q8 同族纪律）
                String resource = schemaResource.replace("classpath:", "");
                byte[] schemaBytes = readAll(resource);
                schemas.put(toolName, mapper.readTree(schemaBytes));
                schemaSha.put(toolName, sha256Hex(schemaBytes));
            }
            return new LoadedCatalog(root, matrix, schemas, schemaSha, sha256Hex(catalogBytes));
        } catch (IOException e) {
            throw new IllegalStateException("TOOL_CATALOG_LOAD_FAILED: 工具目录资源缺失或非法: " + e.getMessage(), e);
        }
    }

    private byte[] readAll(String resource) throws IOException {
        try (InputStream in = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("classpath 资源不存在: " + resource);
            }
            return in.readAllBytes();
        }
    }

    /** 与仓内 RerankCallLedger.sha256Hex 同式（F13）。 */
    public static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 字符串摘要（台账 argsSha256 用，UTF-8 无 BOM 字节面）。 */
    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }
}
