package com.zl.d66.tool.web;

import com.zl.d66.common.Result;
import com.zl.d66.tool.ToolCatalogService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 目录只读端点（交付物 1 的 HTTP 面；无写端点，KP7/H3）。
 *
 * <p>app.tool.enabled=false 时 ToolCatalogService Bean 缺席→本控制器不注册
 * （404，主链路零差异）。/api/v1/* 路径在 access.enabled=true 时由
 * AuthContextFilter 统一鉴权（F16），本类零额外身份逻辑。</p>
 */
@RestController
@RequestMapping("/api/v1/tools")
@ConditionalOnBean(ToolCatalogService.class)
public class ToolCatalogController {

    private final ToolCatalogService catalogService;

    public ToolCatalogController(ToolCatalogService catalogService) {
        this.catalogService = catalogService;
    }

    /** 目录摘要（含逐件 SHA256，KP10 可核验）。 */
    @GetMapping("/catalog")
    public Result<Map<String, Object>> catalog() {
        return Result.success(catalogService.describe());
    }

    /** 单工具 JSON Schema（未注册→4041 复用 ResultCode.DOCUMENT_NOT_FOUND? 否：4001+TOOL_UNKNOWN）。 */
    @GetMapping("/{name}/schema")
    public Result<Object> schema(@PathVariable("name") String name) {
        var schema = catalogService.schema(name);
        if (schema == null) {
            return Result.fail(4001, "TOOL_UNKNOWN: 未注册工具 " + name);
        }
        return Result.success(schema);
    }
}
