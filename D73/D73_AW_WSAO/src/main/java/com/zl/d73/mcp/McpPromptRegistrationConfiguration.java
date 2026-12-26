package com.zl.d73.mcp;

import com.zl.d73.mcp.McpAuthContextBridge;
import com.zl.d73.mcp.McpPromptArgumentPolicy;
import com.zl.d73.prompt.model.PromptScenes;
import com.zl.d73.prompt.PromptTemplateService;
import com.zl.d73.prompt.model.PromptTemplateEntity;
import com.zl.d73.prompt.model.TemplateVariable;
import io.modelcontextprotocol.server.McpServerFeatures.SyncPromptSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.GetPromptRequest;
import io.modelcontextprotocol.spec.McpSchema.GetPromptResult;
import io.modelcontextprotocol.spec.McpSchema.Prompt;
import io.modelcontextprotocol.spec.McpSchema.PromptArgument;
import io.modelcontextprotocol.spec.McpSchema.PromptMessage;
import io.modelcontextprotocol.spec.McpSchema.Role;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * R01｜代次归属：本代新增主源码件（§6.3 件3，≤4 件约束内）。
 * 判据来源：§4 裁决一（三键闸 enabled+exposure.enabled+exposure.prompts）、裁决三
 * （Prompt 正文唯一通道 resolveEnabledRoleTemplate+render；单条 user message；未声明键
 * 前置拒绝稳定词）；D-02 甲（暴露集恰 1 枚：equipment_technical_engineer）。
 * 判据补强（sdk-probe 实测）：P2 未知 name SDK 兜底=-32602 "Invalid prompt name"
 * （推翻任务书 METHOD_NOT_FOUND 预测）——本件 handler 拒绝形态与其逐字同形（R2-4）；
 * P5b 裸 RTE 泄漏红线——catch 纪律与件2一致；P6 正取单 user message 形态冻结。
 * 关联实物锚：PromptTemplateService.java:153/176（resolve 三炸点均 IAE；render 未声明键
 * 二次防线）；McpPromptArgumentPolicy.java（本代件4 唯一过滤器）；
 * autoconfig ObjectProvider&lt;List&lt;SyncPromptSpecification&gt;&gt; 收集形（F07）。
 *
 * <p>Prompt 面注册装配：装配期经既有权威解析实体一次（fail-fast：scene 未开放/
 * 模板缺失/停用 → 启动即炸，禁带病声明 capability=true）；运行期每次请求 fresh resolve +
 * 声明集过滤 + render。service 缺席（非 tool 轨/无 DB 切片）→ 空列表诚实降级，
 * capability.prompt=true 与零注册的错配状态由装配断言族显式取证（§15-4）。</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {
        "spring.ai.mcp.server.enabled",
        "app.mcp.exposure.enabled",
        "app.mcp.exposure.prompts"
}, havingValue = "true")
public class McpPromptRegistrationConfiguration {

    /** 本代唯一暴露 scene（D-02 甲；PromptScenes 常量直取，禁字面量复制）。 */
    static final String EXPOSED_SCENE = PromptScenes.EQUIPMENT_TECHNICAL_ENGINEER;

    /** 诊断观测面（只读计数，禁参与判定）。 */
    public static final AtomicLong PROMPT_GET_DENIED_COUNT = new AtomicLong();
    public static final AtomicLong PROMPT_GET_UNAVAILABLE_COUNT = new AtomicLong();

    @Bean
    List<SyncPromptSpecification> d73McpPromptSpecifications(
            ObjectProvider<PromptTemplateService> serviceProvider) {
        PromptTemplateService service = serviceProvider.getIfAvailable();
        if (service == null) {
            return List.of(); // 诚实降级（空注册）；由装配断言族取证，禁伪装的 capability 兑现
        }
        PromptTemplateEntity entity = service.resolveEnabledRoleTemplate(EXPOSED_SCENE); // 装配 fail-fast
        List<PromptArgument> arguments = new ArrayList<>();
        for (TemplateVariable variable : entity.getVariables()) {
            arguments.add(new PromptArgument(variable.name(), variable.description(),
                    variable.required()));
        }
        Prompt meta = new Prompt(EXPOSED_SCENE, entity.getDescription(), List.copyOf(arguments));
        return List.of(new SyncPromptSpecification(meta,
                (exchange, request) -> renderPrompt(exchange, request, service)));
    }

    /** handler 主体（static 包可见：裸基座测试直调同一代码路径）。 */
    static GetPromptResult renderPrompt(McpSyncServerExchange exchange, GetPromptRequest request,
                                        PromptTemplateService service) {
        String name = request == null ? null : request.name();
        try {
            McpAuthContextBridge.restoreFrom(exchange); // 裁决二成对
            if (!EXPOSED_SCENE.equals(name)) {
                throw unknownPrompt(name); // SDK 注册表先挡后的双保险（同形 P2）
            }
            PromptTemplateEntity entity = service.resolveEnabledRoleTemplate(EXPOSED_SCENE);
            McpPromptArgumentPolicy.Outcome outcome = McpPromptArgumentPolicy.filterDeclared(
                    entity.getVariables(), request.arguments());
            if (!outcome.rejected().isEmpty()) {
                // 裁决三：未声明键前置拒绝——稳定词 + 仅键名（零值零堆栈）；族=-32602 对齐 P2
                PROMPT_GET_DENIED_COUNT.incrementAndGet();
                throw McpError.builder(McpSchema.ErrorCodes.INVALID_PARAMS)
                        .message("Invalid prompt arguments: "
                                + McpPromptArgumentPolicy.REJECT_STABLE_WORD)
                        .data(outcome.rejected())
                        .build();
            }
            String rendered = service.render(entity, outcome.allowed());
            return new GetPromptResult(entity.getDescription(), List.of(
                    new PromptMessage(Role.USER, new TextContent(rendered))));
        } catch (McpError expected) {
            throw expected; // P4b 透传纪律
        } catch (IllegalArgumentException notRegistered) {
            // scene 未开放/模板缺失/停用——与未注册同形（R2-4：禁外显"停用"差异信息）
            PROMPT_GET_DENIED_COUNT.incrementAndGet();
            throw unknownPrompt(name);
        } catch (RuntimeException unexpected) {
            // P5b 红线：渲染链任何 RTE 的 message 禁入帧
            PROMPT_GET_UNAVAILABLE_COUNT.incrementAndGet();
            throw McpError.builder(McpSchema.ErrorCodes.INTERNAL_ERROR)
                    .message("Prompt render unavailable")
                    .build();
        } finally {
            com.zl.d73.access.AuthContextHolder.clear();
        }
    }

    /** 未知/不可得 prompt 的协议层唯一拒绝形态（逐字对齐 P2 SDK 内置兜底）。 */
    static McpError unknownPrompt(String name) {
        return McpError.builder(McpSchema.ErrorCodes.INVALID_PARAMS)
                .message("Invalid prompt name")
                .data("Prompt not found: " + name)
                .build();
    }
}
