package com.zl.d71.tool.config;

import com.zl.d71.tool.ToolCatalog;
import com.zl.d71.tool.ToolInvokeService;
import com.zl.d71.tool.callback.CatalogToolCallbackProvider;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 模型面工具挂载装配（ §4 裁决二末段、§11 A6、§17.4 已授权 L2 面）。
 *
 * <p><b>双闸串联，默认全关</b>：本 Bean 只在
 * {@code app.tool.enabled=true} <b>且</b> {@code app.tool.model-facing=true} 时存在
 * （D-02 甲——单独回退位，护「默认零差异」承诺）。两键必须<b>同时</b>为 true：
 * 工具子系统自身没装配时挂载无意义，装配了但未显式授权模型面也不挂载。</p>
 *
 * <p>这里用<b>单条</b> {@code @ConditionalOnProperty(name = {"enabled", "model-facing"})}
 * 而非两条注解叠写：多 name 即 all-match 语义（Spring Boot 在册行为），而同一元素上
 * 重复写 {@code @ConditionalOnProperty} 不可靠（注解不可重复 → 第二枚被静默丢弃，
 * 表现为「关了一个键仍然挂载」这种最难查的漏闸）。判据实测见
 * </p>
 *
 * <p><b>为什么返回具体类型</b>：{@code DeepSeekAiChatService} 的可选注入口需要调用
 * {@link CatalogToolCallbackProvider#beginChain()}（链轴起点＝每次模型请求的 options
 * 构造点）。若 Bean 以 {@code ToolCallbackProvider} 接口类型声明，按具体类型的
 * setter 注入会退化为需先实例化才能定型的匹配，语义不稳定；故此处以具体类型暴露，
 * 同时它仍是容器内<b>唯一</b>的 provider Bean（I10/T-L 计数守卫）。</p>
 *
 * <p><b>不动既有装配文件</b>：与 {@code ToolRegistrationGuard} 同一纪律——
 * {@code ToolAssemblyConfiguration} 不在本轮授权改动面内（§17.4），本类是唯一的
 * 新装配通道，且它只产出一枚 Bean，不改变工具子系统的任何既有装配顺序。</p>
 */
@Configuration(proxyBeanMethods = false)
public class ToolCallbackConfiguration {

    /**
     * 契约背书的挂载集 Provider（默认不存在＝模型侧零工具，与 D53 终态逐字段一致）。
     *
     * <p>构造期即完成三件自证（见该类产品注释）：权威集只取 catalog、逐枚 schema
     * 摘要对账、挂载名集与契约名集相等——任一不成立即启动失败（fail-fast，
     * 禁"挂载静默降级成空集"）。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.tool", name = {"enabled", "model-facing"},
            havingValue = "true")
    public CatalogToolCallbackProvider catalogToolCallbackProvider(ToolCatalog catalog,
                                                                  ToolInvokeService service) {
        return new CatalogToolCallbackProvider(catalog, service);
    }

    /** 供 T-L 计数守卫引用的类型锚点（禁在其他位置声明第二枚 Provider）。 */
    static Class<? extends ToolCallbackProvider> providerType() {
        return CatalogToolCallbackProvider.class;
    }
}
