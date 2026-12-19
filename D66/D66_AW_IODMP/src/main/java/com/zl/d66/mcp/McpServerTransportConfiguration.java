package com.zl.d66.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;

import com.zl.d66.mcp.CatalogMcpToolSpecFactory;
import com.zl.d66.mcp.EquipmentStatusMcpTool;
import com.zl.d66.mcp.McpAuthContextBridge;
import com.zl.d66.mcp.McpErrorBodySanitizingServlet;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import com.zl.d66.tool.ToolCatalog;
import com.zl.d66.tool.ToolInvokeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * R01｜代次归属：本代新增主源码件（I8；§6.2 件4，D-02 甲 ≤4 件之一；run6 实测修订形态）。
 * 判据来源：§4 裁决一（SDK Servlet 流式面自注册，零新增依赖）/ 裁决六 D-01 甲 /
 * D-03 甲（端点 /api/v1/mcp 落 AuthContextFilter 的 /api/v1/* fail-closed 面，F09）。
 * 关联实物锚：HttpServletStreamableServerTransportProvider extends HttpServlet（F13，A4 javap 复证）；
 * ServletRegistrationBean(T,String...) ctor；McpServerAutoConfiguration#mcpSyncServer
 * 的 ObjectProvider&lt;List&lt;SyncToolSpecification&gt;&gt; 收集口（javap -p 实测，run6 双 server
 * 根因件）——故 server 权威归 autoconfig，本件不再手搓 McpSyncServer。
 *
 * <p><b>run6 两项实测修订（登记 Δ）</b>：
 * ① 手搓 server 与 starter 的 server-common autoconfig 撞出双 {@code McpSyncServer}
 * （它检测到本 transport bean 即自建一枚）→ 本件改注册
 * {@link McpServerFeatures.SyncToolSpecification} bean，装配权交 autoconfig，全上下文
 * server 恒恰 1 枚（测试断言源）。serverInfo 名取 spring.ai.mcp.server.name（yml L48，
 * D-10 甲三处双锁的键位面）。
 * ② securityValidator 对 Host 头做精确比对（DefaultServerTransportSecurityValidator
 * 常量池含 ":*" 通配 token，javap 实测）——非固定端口下 Host 带随机端口，纯 IP/域名
 * 白名单致 421 Misdirected Request → 白名单同列无端口与 ":*" 两种形态。</p>
 *
 * <p>诚实降级态（S1 兼容）：{@code app.tool.enabled=false} 时工具规格 bean 缺席
 * （内层双键闸），autoconfig 仍装配零工具 server——tools/list 空集，拒绝伪造工具面。
 * 正向臂一律双 true 取证（裁决五）。</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.ai.mcp.server.enabled", havingValue = "true")
public class McpServerTransportConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(McpServerTransportConfiguration.class);

    /** 端点与 ServletRegistration urlMapping 及 provider mcpEndpoint 三处一致性判据源（U2）。 */
    public static final String MCP_ENDPOINT = "/api/v1/mcp";

    @Bean
    public HttpServletStreamableServerTransportProvider d66McpServletTransport(
            ObjectMapper objectMapper) {
        McpJsonMapper mapper = new JacksonMcpJsonMapper(objectMapper);
        return HttpServletStreamableServerTransportProvider.builder()
                .jsonMapper(mapper)
                .mcpEndpoint(MCP_ENDPOINT)
                .contextExtractor(new McpAuthContextBridge())
                .securityValidator(DefaultServerTransportSecurityValidator.builder()
                        // 本机白名单：无端口形态 + ":*" 端口通配形态（run6 实测 421 根因修订）
                        .allowedHost("127.0.0.1")
                        .allowedHost("localhost")
                        .allowedHost("127.0.0.1:*")
                        .allowedHost("localhost:*")
                        .allowedOrigin("http://127.0.0.1:9090")
                        .allowedOrigin("http://localhost:9090")
                        .build())
                .build();
    }

    /**
     * Servlet 注册（路径与 provider {@code mcpEndpoint} 逐字符同值，单源 {@link #MCP_ENDPOINT}）。
     *
     * <p><b>D62 既有改造（§14 D-13 甲）</b>：注册对象由「transport provider 本体」改为
     * 「委托本 provider 的 {@link McpErrorBodySanitizingServlet}」。理由：非法帧的 400 响应体是
     * SDK 直接写出的整棵 Throwable JSON，只有位于 SDK 写出点上游且掌控响应对象的层才能改写错误体；
     * transport bean 本身保持不变，autoconfig 仍按该 bean 装配唯一 {@code McpSyncServer}。</p>
     *
     * <p><b>DEC-07 甲追加</b>：注册时把三枚能力声明键（{@code spring.ai.mcp.server
     * .capabilities.resource/prompt/completion}，主 yml L58-62 在册）注入收敛 servlet，
     * 使其能把"未声明能力却被调用"的 method 面由沉默改为确定性 {@code -32601}。
     * 键源与 autoconfig 声明 capabilities 的键源同一，杜绝"文档说关了、拦截器以为开着"的分叉；
     * 缺省值一律取 false（与主 yml 基线同值），因此显式不配也按关态处置。</p>
     */
    @Bean
    public ServletRegistrationBean<McpErrorBodySanitizingServlet>
            d66McpServletRegistration(HttpServletStreamableServerTransportProvider transport,
                    @Value("${spring.ai.mcp.server.capabilities.resource:false}") boolean capResource,
                    @Value("${spring.ai.mcp.server.capabilities.prompt:false}") boolean capPrompt,
                    @Value("${spring.ai.mcp.server.capabilities.completion:false}") boolean capCompletion) {
        // urlMapping 与 mcpEndpoint 同值（MCP_ENDPOINT 单源）。
        LOG.info("d66_mcp_error_body_sanitizer_registered endpoint={} capResource={} capPrompt={} capCompletion={}",
                MCP_ENDPOINT, capResource, capPrompt, capCompletion);
        return new ServletRegistrationBean<>(new McpErrorBodySanitizingServlet(
                transport, capResource, capPrompt, capCompletion), MCP_ENDPOINT);
    }

    /**
     * 工具规格装配层：双键闸（server.enabled ∧ app.tool.enabled）——委托对象缺席时
     * 本 bean 不注册，autoconfig 装配零工具 server（诚实降级，非错误态）。
     *
     * <p><b>run8 实测形态修正（登记 Δ）</b>：autoconfig 收集口为
     * {@code ObjectProvider<List<SyncToolSpecification>>.getIfAvailable()}，其装配范式
     * （同 jar 内 {@code McpServerSpecificationFactoryAutoConfiguration#syncServerTools}
     * 与 {@code ToolCallbackConverterAutoConfiguration#syncTools} 先例）要求 <b>声明类型恰为
     * List&lt;SyncToolSpecification&gt; 的 bean</b>；单枚 record 类型 bean 不被该收集口取到
     * （run8：toolSpec bean 在册而 tools/list=0 实证）。故本 bean 返回 List 包装。</p>
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = {"spring.ai.mcp.server.enabled", "app.tool.enabled"},
            havingValue = "true")
    static class McpToolRegistrationConfiguration {

        /**
         * 改造（§14 D-01 乙／D-02 甲，用户裁决「全部走推荐」）：本 bean 由「硬编码单枚
         * {@link EquipmentStatusMcpTool}」改为「catalog 驱动工厂产集」，MCP server 面由 1 枚
         * 扩为 {@code CatalogMcpToolSpecFactory.EXPOSED_TOOLS} 只读六枚；写面
         * {@code create_ticket_draft}（R4_WRITE_SCOPED／DB_WRITE）由工厂风险档闸在装配期拒装，
         * 故本代 MCP server 面恒零写工具。母版件不再参与注册，保留为形制参照（其 spec 与本件
         * 产物的逐字段等值由 {@code McpSurfaceExpansionTest} 钉住，防两处分叉）。
         */
        @Bean
        public List<McpServerFeatures.SyncToolSpecification> d66EquipmentToolSpecs(
                ToolCatalog catalog, ToolInvokeService service, ObjectMapper objectMapper) {
            McpJsonMapper mapper = new JacksonMcpJsonMapper(objectMapper);
            List<McpServerFeatures.SyncToolSpecification> specs =
                    new CatalogMcpToolSpecFactory(catalog, service, mapper).create();
            LOG.info("d66_mcp_tool_specs_registered endpoint={} count={} writeToolExposed=false",
                    MCP_ENDPOINT, specs.size());
            return specs;
        }
    }
}
