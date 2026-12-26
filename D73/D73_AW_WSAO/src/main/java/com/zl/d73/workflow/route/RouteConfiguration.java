package com.zl.d73.workflow.route;

import com.zl.d73.workflow.mainline.MainlineClock;
import com.zl.d73.workflow.route.IntentRouter;
import com.zl.d73.workflow.route.IntentScorer;
import com.zl.d73.workflow.route.RouteAuthorization;
import com.zl.d73.workflow.route.RouteDecisionJournal;
import com.zl.d73.workflow.route.RouteDecisionRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 路由层装配（DEC-01 甲 ＋ DEC-02 甲）。
 *
 * <p><b>本件存在的唯一理由是把"缺席即可"这件事写清楚</b>：
 * {@link IntentRouter} 不依赖任何端口、仓储、模型客户端，因此在<b>没有数据库、
 * 没有模型凭据、{@code app.access.enabled=false}</b> 的本地形态下也必须能装配出来——
 * 路由判定本身是纯函数，不该被外围件的在否拖累。唯一可选依赖是台账：
 * {@link RouteDecisionRepository} 经 {@link ObjectProvider} 取，缺件时 {@link RouteDecisionJournal}
 * 不产出（{@code null}），调用方按在册先例（{@code AccessGuard} 的可空注入形制）自行判空。</p>
 *
 * <p><b>不改生产入口</b>（DEC-02 甲）：本装配<b>不</b>把路由器接进
 * {@code EquipmentChatService}／controller；入口侧的接管差异表登记在交付物与 §16，
 * 由用户决定是否在后续代次实施。因此本件对既有 e2e／history／SSE 响应面零影响，
 * 回归只需保证"装配可达且默认关闭写面"。</p>
 *
 * <p><b>时钟</b>：优先复用 D66 在册的 {@code mainlineClock} bean（同源单例，
 * 避免同一容器里出现两个时钟实现），缺席才回落 {@link MainlineClock#system()}——
 * 组件内任何时候都不直接调 {@code LocalDateTime.now()}。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@Configuration(proxyBeanMethods = false)
public class RouteConfiguration {

    @Bean
    public IntentScorer intentScorer() {
        return new IntentScorer();
    }

    @Bean
    public RouteAuthorization routeAuthorization() {
        return new RouteAuthorization();
    }

    /** 路由器（零端口依赖，恒可装配；本 bean 的在否与数据库、模型凭据、鉴权开关无关）。 */
    @Bean
    public IntentRouter intentRouter(IntentScorer scorer, RouteAuthorization authorization) {
        return new IntentRouter(scorer, authorization);
    }

    /**
     * 判定入账器（可缺席件）。
     *
     * <p><b>本件<b>不</b>声明 {@code MainlineClock} bean</b>——D66 的
     * {@code MainlineConfiguration#mainlineClock} 已在同一容器里给了唯一时钟 bean，
     * 本代再声明一枚同型 bean 会让所有按类型注入 {@code MainlineClock} 的位点
     * 撞上 {@code NoUniqueBeanDefinitionException}（等于用路由层打穿主链 boot 臂）。
     * 因此这里只<b>消费</b>在册时钟，缺席才回落 {@link MainlineClock#system()}，
     * 容器里同型 bean 数恒为 1（{@code RT-B} 有专项断言）。</p>
     *
     * <p>台账端口不在（无库形态）时本方法返回 {@code null}——沿用 D66 主链对
     * {@code ToolCallLedger} 的可缺件路线，禁为此新建 {@code @ConditionalOnProperty} 开关面。</p>
     */
    @Bean
    public RouteDecisionJournal routeDecisionJournal(ObjectProvider<RouteDecisionRepository> repositoryProvider,
                                                    ObjectProvider<MainlineClock> clockProvider) {
        RouteDecisionRepository repository = repositoryProvider.getIfAvailable();
        if (repository == null) {
            return null;
        }
        MainlineClock clock = clockProvider.getIfAvailable();
        return new RouteDecisionJournal(repository, clock == null ? MainlineClock.system() : clock);
    }
}
