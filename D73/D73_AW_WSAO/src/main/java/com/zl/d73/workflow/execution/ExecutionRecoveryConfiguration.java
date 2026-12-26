package com.zl.d73.workflow.execution;

import com.zl.d73.workflow.execution.ExecutionRecordRepository;
import com.zl.d73.workflow.execution.ExecutionRecoveryService;
import com.zl.d73.workflow.execution.MybatisExecutionRecordRepository;
import com.zl.d73.workflow.mainline.MainlineClock;
import com.zl.d73.workflow.mainline.mapper.MainlineStepMapper;
import com.zl.d73.workflow.resume.ResumeTaskPolicy;
import com.zl.d73.workflow.run.mapper.TwoWorkflowRunMapper;
import com.zl.d73.workflow.state.WorkflowStateRepository;
import com.zl.d73.workflow.state.mapper.TwoWorkflowStateMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 执行记录面的灰度装配（ 代新增，形制沿用 {@code workflow/failure/RecoveryConfiguration}）。
 *
 * <p><b>配置键</b>：{@code app.workflow.execution.enabled}（{@code matchIfMissing=false}，
 * 即<b>缺键＝不装配</b>）。默认关的理由比 D68 更硬：本代服务会<b>真写库</b>（把陈旧未完成行
 * 推到 {@code EXPIRED}）。一个默认开、没人显式调用、又没有灰度位的写面，等于把
 * "升级即改写历史执行记录"设成默认行为。</p>
 *
 * <p><b>刻意不用 {@code @ConditionalOnBean}</b>：本仓已实测过这条死路——
 * {@code RecoveryConfiguration} L32-L36 逐字记录"普通 {@code @Configuration} 上用
 * {@code @ConditionalOnBean} 判在册 bean 会踩装配顺序假阴性（条件注解只在自动装配里可靠）"。
 * 故本类依赖一律经 {@code ObjectProvider} 取用：Mapper 缺席即在装配点 fail-fast
 * （开灰度＝声明"三轨 Mapper 都在册"，缺席就该炸），
 * 不出现"静默少装一个 bean、调用时才 {@code NoSuchBeanDefinition}"的中间态。</p>
 *
 * <p><b>零调度、零钩子</b>（DEC-05 甲）：本装配<b>不</b>注册 {@code @Scheduled}、
 * <b>不</b>实现 {@code ApplicationRunner}/{@code CommandLineRunner}、
 * <b>不</b>监听 {@code ApplicationReadyEvent}。恢复动作只能被显式调用。
 * 依据是实测而非偏好：本仓 {@code @EnableScheduling} 只挂在
 * {@code VectorIndexSchedulingConfiguration} 上，其条件键
 * {@code app.vector-index.reconcile-enabled=${VECTOR_INDEX_RECONCILE_ENABLED:false}} 实值为
 * {@code false}——把"重启自动恢复"寄托在 {@code @Scheduled} 上会静默失效并制造假绿。</p>
 *
 * <p><b>阈值单源</b>：{@link #STALE_MILLIS_SOURCE} 直接取
 * {@code ResumeTaskPolicy.CLAIM_LEASE_MILLIS}（900 秒租约，在册常量），本包不写任何时间字面量。
 * 语义吻合点：该常量表达"认领者已失联、行上进度不可信"，与本轮"进程重启后线程消失"是同一事实的
 * 两个视角。此选择作为可复核项进入结项汇报，非本代新增裁量。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
@Configuration(proxyBeanMethods = false)
public class ExecutionRecoveryConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(ExecutionRecoveryConfiguration.class);

    /** 灰度前缀（与 {@code app.workflow.recovery} 各自独立，互不带动）。 */
    public static final String GRAY_PREFIX = "app.workflow.execution";

    /** 灰度键（完整键＝{@code app.workflow.execution.enabled}）。 */
    public static final String GRAY_KEY = "enabled";

    /** 完整灰度键（供证据件与测试引用，禁第二处拼装）。 */
    public static final String GRAY_FULL_KEY = GRAY_PREFIX + "." + GRAY_KEY;

    /** 陈旧阈值来源（回读在册常量；本包零时间字面量）。 */
    public static final long STALE_MILLIS_SOURCE = ResumeTaskPolicy.CLAIM_LEASE_MILLIS;

    /**
     * 执行记录读仓储（三轨 Mapper 必须齐备）。
     *
     * @param stateProvider 状态轴 Mapper（{@code two_workflow_state}）
     * @param stepProvider  步序轴 Mapper（{@code two_mainline_step}）
     * @param runProvider   运行台账 Mapper（{@code two_workflow_run}）
     * @param clockProvider 在册时钟（缺则系统钟；测试侧注入固定钟，不在生产加开关）
     */
    @Bean
    @ConditionalOnProperty(prefix = GRAY_PREFIX, name = GRAY_KEY, havingValue = "true",
            matchIfMissing = false)
    public ExecutionRecordRepository executionRecordRepository(
            ObjectProvider<TwoWorkflowStateMapper> stateProvider,
            ObjectProvider<MainlineStepMapper> stepProvider,
            ObjectProvider<TwoWorkflowRunMapper> runProvider,
            ObjectProvider<MainlineClock> clockProvider) {
        ExecutionRecordRepository repository = new MybatisExecutionRecordRepository(
                stateProvider.getObject(), stepProvider.getObject(), runProvider.getObject(),
                clockProvider.getIfAvailable(MainlineClock::system), STALE_MILLIS_SOURCE);
        LOG.info("执行记录读仓储装配完成：阈值={}ms（来源=ResumeTaskPolicy.CLAIM_LEASE_MILLIS）",
                STALE_MILLIS_SOURCE);
        return repository;
    }

    /**
     * 执行记录恢复服务（读端口与在册写端口 {@code WorkflowStateRepository} 都必须可得）。
     *
     * @param recordProvider  本代读端口
     * @param stateProvider   D65 冻结端口（唯一 CAS 写入口，本代不改其形）
     * @param clockProvider   在册时钟
     */
    @Bean
    @ConditionalOnProperty(prefix = GRAY_PREFIX, name = GRAY_KEY, havingValue = "true",
            matchIfMissing = false)
    public ExecutionRecoveryService executionRecoveryService(
            ObjectProvider<ExecutionRecordRepository> recordProvider,
            ObjectProvider<WorkflowStateRepository> stateProvider,
            ObjectProvider<MainlineClock> clockProvider) {
        ExecutionRecoveryService service = new ExecutionRecoveryService(
                recordProvider.getObject(), stateProvider.getObject(),
                clockProvider.getIfAvailable(MainlineClock::system));
        LOG.info("执行记录恢复服务装配完成：批量上限={}，阈值={}ms（无调度、无启动钩子，须显式调用）",
                ExecutionRecoveryService.SCAN_LIMIT_MAX, STALE_MILLIS_SOURCE);
        return service;
    }
}
