package com.zl.d68.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d68.tool.ToolCatalog;
import com.zl.d68.tool.ToolDefinitionSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 目录查询/自描述服务（交付物 1 的运行时读取面；无状态、只读）。
 */
public final class ToolCatalogService {

    private final ToolCatalog catalog;

    public ToolCatalogService(ToolCatalog catalog) {
        this.catalog = catalog;
    }

    /** 目录摘要：版本 + 双哈希 + 逐工具视图（端点 GET /api/v1/tools/catalog）。 */
    public Map<String, Object> describe() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("catalogVersion", catalog.catalogVersion());
        out.put("catalogSha256", catalog.catalogSha256());
        List<Map<String, Object>> tools = new ArrayList<>();
        for (ToolDefinitionSpec spec : catalog.list()) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("toolName", spec.toolName());
            t.put("title", spec.title());
            t.put("riskLevel", spec.riskLevel().name());
            t.put("sideEffect", spec.sideEffect().name());
            t.put("dataAvailability", spec.dataAvailability());
            t.put("timeoutMillis", spec.timeoutMillis());
            t.put("maxResultItems", spec.maxResultItems());
            t.put("allowedFields", spec.allowedFields());
            t.put("requiredFields", spec.requiredFields());
            t.put("schemaSha256", catalog.schemaSha256(spec.toolName()));
            tools.add(t);
        }
        out.put("tools", tools);
        out.put("policy", catalog.policyNode());
        out.put("matrixVersion", catalog.matrixNode().path("matrixVersion").asText());
        return out;
    }

    /** 单工具 schema（端点 GET /api/v1/tools/{name}/schema；未注册返回 null）。 */
    public JsonNode schema(String toolName) {
        return catalog.schemaOf(toolName);
    }

    public ToolCatalog catalog() {
        return catalog;
    }
}
