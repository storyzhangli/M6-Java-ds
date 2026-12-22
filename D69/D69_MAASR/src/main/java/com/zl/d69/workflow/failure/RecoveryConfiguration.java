package com.zl.d69.workflow.failure;

import com.zl.d69.workflow.failure.ChainAttemptLedger;
import com.zl.d69.workflow.failure.MybatisChainAttemptLedger;
import com.zl.d69.workflow.failure.RecoveryPolicy;
import com.zl.d69.workflow.failure.WorkflowRecoveryController;
import com.zl.d69.workflow.failure.mapper.ChainAttemptMapper;
import com.zl.d69.workflow.mainline.MainlineClock;
import com.zl.d69.workflow.mainline.MainlineConfig;
import com.zl.d69.workflow.mainline.WorkflowMainline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 恢复层装配（DEC-09 甲：接真实入口 ＋ 灰度位）。
 *
 * <p><b>灰度位的形制＝bean 在否，而不是运行期开关</b>：本代沿用 D67R2
 * {@code RouteEntryDispatcher.dispatchForeign=false} 的退回法——关闭时<b>不装配</b>
 * {@link WorkflowRecoveryController}，{@code EquipmentChatService} 经
 * {@code ObjectProvider} 取到 {@code null}，整条链的行为与 D67R2 <b>逐字一致</b>。
 * 之所以不在运行期判开关：那会把「是否重试」变成业务代码里的第二个分支，
 * 而恢复语义的正确性只在「结构上不可能无限循环」时才站得住（本仓 S104 类纪律同源）。</p>
 *
 * <p><b>配置键</b>：{@code app.workflow.recovery.enabled}（缺省 {@code true}）。
 * 单 run 预算<b>不另立键</b>——直接取在册 {@code app.workflow.mainline.step-deadline-millis}
 * 乘算得链预算（{@code LoopGuard.chainDeadlineMillis}），避免同一条链出现两个墙钟预算值。</p>
 *
 * <p><b>执行体的取用方式</b>：{@link WorkflowMainline} 经 {@code ObjectProvider}
 * 在<b>调用时</b>解析，而不是装配时。理由有二：① 本装配与 {@code MainlineConfiguration}
 * 同属普通 {@code @Configuration}，用 {@code @ConditionalOnBean} 判在册主链会踩装配顺序
 * 假阴性（本仓条件注解只在自动装配里可靠）；② 主链缺席时这里根本不该被调用，
 * 报错点在调用栈上比在容器启动日志里更贴近事故。</p>
 *
 * <p><b>台账臂的选择与外显</b>：{@link ChainAttemptMapper} 可得则用 MyBatis 臂（真库留痕），
 * 否则退化为内存臂并打 WARN。退化不是静默的——{@link WorkflowRecoveryController#ledgerKind()}
 * 会把实际臂名暴露出来，{@code RecoveryBootTest} 在 boot 臂上断言它必须是
 * {@code MybatisChainAttemptLedger}。本仓 {@code @MapperScan} 的包名命中 0，
 * Mapper 缺 {@code @Mapper} 注解<b>不会</b>有编译或单测症状，只有这条断言能抓到。</p>
 *
 * @author 项目迭代（失败分支、重试与终止）
 */
@Configuration(proxyBeanMethods = false)
public class RecoveryConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(RecoveryConfiguration.class);

    /** 灰度配置键前缀（唯一入口在 {@code application.yml}，禁代码里读第二个键）。 */
    public static final String GRAY_PREFIX = "app.workflow.recovery";

    /**
     * 灰度配置键名（<b>缺省不开</b>：{@code matchIfMissing=false}，须显式写
     * {@code app.workflow.recovery.enabled=true} 才装配）。
     *
     * <p>为什么不是默认开：恢复层的第一动作是<b>向 {@code two_workflow_recovery} 写一行</b>，
     * 而「先入账再决策」意味着这张表缺席时入口会 fail-fast——一个尚未纳入启动期
     * schema 初始化的新表，不该有能力让既有的设备问答入口整体失败。
     * 加上在册契约下重驱恒不放行（144 格全量证明），默认开 today 只增加写面、不改变行为。
     * 待 D69 把建表纳入启动初始化后再评估翻默认。</p>
     */
    public static final String GRAY_KEY = "enabled";

    /**
     * 链尝试台账（MyBatis 臂优先，缺 Mapper 时退化内存臂并留 WARN）。
     *
     * @param mapperProvider 链尝试 Mapper（{@code @Mapper} 注解在位且被扫到才可得）
     */
    @Bean
    public ChainAttemptLedger chainAttemptLedger(ObjectProvider<ChainAttemptMapper> mapperProvider) {
        ChainAttemptMapper mapper = mapperProvider.getIfAvailable();
        if (mapper == null) {
            LOG.warn("链尝试 Mapper 不可得，恢复台账退化为内存臂（判定与上限不受影响，"
                    + "但重驱历史不再跨进程留存；本仓 @MapperScan 命中 0，缺 @Mapper 只在此处显形）");
            return new ChainAttemptLedger.InMemory();
        }
        return new MybatisChainAttemptLedger(mapper);
    }

    /**
     * 恢复控制器（灰度关闭时整体不装配）。
     *
     * @param mainlineProvider 在册主链（调用时解析）
     * @param policyProvider   在册恢复策略（缺则按在册契约表新建标准策略，不注入合成契约）
     * @param ledgerProvider   链尝试台账
     * @param clockProvider    在册时钟（缺则系统时钟；测试侧注入固定时钟，不在生产加开关）
     * @param configProvider   主链配置（单 run 预算的唯一来源）
     */
    @Bean
    @ConditionalOnProperty(prefix = GRAY_PREFIX, name = GRAY_KEY, havingValue = "true",
            matchIfMissing = false)
    public WorkflowRecoveryController workflowRecoveryController(
            ObjectProvider<WorkflowMainline> mainlineProvider,
            ObjectProvider<RecoveryPolicy> policyProvider,
            ObjectProvider<ChainAttemptLedger> ledgerProvider,
            ObjectProvider<MainlineClock> clockProvider,
            ObjectProvider<MainlineConfig> configProvider) {
        MainlineConfig config = configProvider.getIfAvailable(MainlineConfig::new);
        WorkflowRecoveryController controller = new WorkflowRecoveryController(
                request -> mainlineProvider.getObject().run(request),
                policyProvider.getIfAvailable(RecoveryPolicy::standard),
                ledgerProvider.getIfAvailable(),
                clockProvider.getIfAvailable(MainlineClock::system),
                config.getStepDeadlineMillis());
        LOG.info("恢复控制器装配完成：臂={}，重驱上限={}，最坏链步数={}，链预算={}ms，单run预算={}ms",
                controller.ledgerKind(), controller.redriveCap(), controller.chainStepUpperBound(),
                controller.chainDeadlineMillis(), config.getStepDeadlineMillis());
        return controller;
    }
}
