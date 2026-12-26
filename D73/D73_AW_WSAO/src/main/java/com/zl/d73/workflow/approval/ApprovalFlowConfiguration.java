package com.zl.d73.workflow.approval;

import com.zl.d73.prompt.model.PromptScenes;
import com.zl.d73.tool.approval.TicketApprovalService;
import com.zl.d73.tool.draft.TicketApprovalRepository;
import com.zl.d73.tool.draft.TicketDraftRepository;
import com.zl.d73.workflow.approval.ApprovalResumeOutcome;
import com.zl.d73.workflow.approval.ApprovalSuspensionService;
import com.zl.d73.workflow.mainline.MainlineClock;
import com.zl.d73.workflow.mainline.MainlineRequest;
import com.zl.d73.workflow.mainline.MainlineResult;
import com.zl.d73.workflow.mainline.WorkflowMainline;
import com.zl.d73.workflow.resume.ApprovalPreflightReader;
import com.zl.d73.workflow.resume.ApprovalResumeOutbox;
import com.zl.d73.workflow.resume.AssociationAxisExecutor;
import com.zl.d73.workflow.resume.ResumeDispatcher;
import com.zl.d73.workflow.resume.ResumeExecution;
import com.zl.d73.workflow.resume.ResumeTaskPolicy;
import com.zl.d73.workflow.resume.ResumeTaskRepository;
import com.zl.d73.workflow.resume.TicketApprovalPreflightReader;
import com.zl.d73.workflow.state.WorkflowStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 审批与暂停恢复的容器装配（形制对齐同仓 {@code RecoveryConfiguration}，DEC-01 甲）。
 *
 * <p><b>灰度键</b>：{@code app.workflow.approval.enabled}，{@code matchIfMissing=false}。
 * 缺件不开是本主题的硬要求——恢复动作会写状态轴、也会触发一次新的主链执行，
 * 未显式打开就装配出来，等于让「无人授权的自动化」在默认配置下上线（DEC-06 甲 的容器侧落点）。
 * 本键在 {@code application.yml} 里<b>不预先写入</b>（在册 {@code app.workflow.*} 在 yml
 * 命中 0，D66～D68 同形制），因此启动期日志不会出现本件，属预期。</p>
 *
 * <p><b>缺件策略</b>：审批服务或状态仓储缺失 → <b>快速失败</b>（抛
 * {@code AP_FLOW_WIRING_INCOMPLETE}）。这与 {@code RecoveryConfiguration} 的
 * 「台账缺件退化为内存臂」刻意不同：恢复台账缺件只丢历史，判定仍正确；而本主题缺掉
 * 审批服务或状态轴后仍返回「已恢复」，是纯粹的假绿。主链缺失则<b>允许</b>降级为
 * 空续链口并 WARN——此时恢复动作仍留下可核对的关联行，只是不再往下跑，
 * {@link ApprovalResumeOutcome#resumed()} 会如实为 {@code false}。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@Configuration(proxyBeanMethods = false)
public class ApprovalFlowConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(ApprovalFlowConfiguration.class);

    /** 灰度配置键前缀（唯一入口，禁代码里读第二个键）。 */
    public static final String GRAY_PREFIX = "app.workflow.approval";

    /** 灰度配置键名。 */
    public static final String GRAY_KEY = "enabled";

    /**
     * 续链场景（在册 {@code WorkflowMainline#SUPPORTED_SCENES} 之内的固定值）。
     *
     * <p>关联状态行与审批记录都不存场景列，故续链只能取固定权威值：工单批准后的答复
     * 面向报修人，取客服场景。若日后需要按原请求场景续跑，须新增关联轴（属跨代契约变更，
     * 本轮不做，登记 §16 C 组）。</p>
     */
    public static final String RESUME_SCENE = PromptScenes.EQUIPMENT_CUSTOMER_SERVICE;

    /**
     * 续链的当轮消息（<b>固定文案，非用户原文</b>）。
     *
     * <p>本主题的纪律是「不存不必要的敏感 Prompt」：审批与恢复都不把原始提问搬进新 run，
     * 因此续链以一条固定指令进入主链，历史上下文由主链自身的 {@code CONTEXT_LOAD} 段取回。</p>
     */
    public static final String RESUME_MESSAGE = "人工审批已通过，请按在册工单结论继续处理该设备问题";

    /**
     * 挂起核验与恢复编排服务。
     *
     * <p><b>R2 装配的三件套</b>：前置只读口 {@code ApprovalPreflightReader}、同事务提交口
     * {@code ApprovalResumeOutbox}、恢复派发器 {@code ResumeDispatcher}。三者与恢复任务仓储、
     * 草稿／审批两张在册仓储<b>齐备</b>才走 canonical 七参构造；任一缺件即退化为 R1 四参构造，
     * 并在结果轴上强制显形 {@code AP_FLOW_TASK_NOT_PERSISTED}——<b>不静默</b>装作恢复承诺已入库。</p>
     *
     * @param approvalServiceProvider 在册审批服务（权限／幂等／时效与审计双载体的唯一权威）
     * @param stateRepositoryProvider 在册状态仓储（关联行 {@code draft_id} 的落点）
     * @param clockProvider           在册主链时钟（DEC-10 甲：禁件内自取系统时间）
     * @param mainlineProvider        在册主链（续链执行体，可缺件降级）
     * @param taskRepositoryProvider  R2 恢复任务仓储（缺件即降级，不阻断启动）
     * @param draftRepositoryProvider 在册草稿仓储（前置只读用）
     * @param approvalRepositoryProvider 在册审批仓储（写前重复探测用）
     * @param transactionManagerProvider 容器事务管理器（outbox 的原子边界来源，缺位即直通并 WARN）
     */
    @Bean
    @ConditionalOnProperty(prefix = GRAY_PREFIX, name = GRAY_KEY, havingValue = "true",
            matchIfMissing = false)
    public ApprovalSuspensionService approvalSuspensionService(
            ObjectProvider<TicketApprovalService> approvalServiceProvider,
            ObjectProvider<WorkflowStateRepository> stateRepositoryProvider,
            ObjectProvider<MainlineClock> clockProvider,
            ObjectProvider<WorkflowMainline> mainlineProvider,
            ObjectProvider<ResumeTaskRepository> taskRepositoryProvider,
            ObjectProvider<TicketDraftRepository> draftRepositoryProvider,
            ObjectProvider<TicketApprovalRepository> approvalRepositoryProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
        TicketApprovalService approvalService = approvalServiceProvider.getIfAvailable();
        WorkflowStateRepository stateRepository = stateRepositoryProvider.getIfAvailable();
        if (approvalService == null || stateRepository == null) {
            throw new IllegalStateException("AP_FLOW_WIRING_INCOMPLETE: 灰度已开但审批服务或状态仓储缺失"
                    + "（approvalService=" + (approvalService == null ? "缺" : "在册")
                    + "，stateRepository=" + (stateRepository == null ? "缺" : "在册")
                    + "）——本主题缺件不得装作能恢复");
        }
        MainlineClock clock = clockProvider.getIfAvailable(MainlineClock::system);
        WorkflowMainline mainline = mainlineProvider.getIfAvailable();
        ApprovalSuspensionService.ApprovalContinuation continuation = mainlineContinuation(mainline);
        ResumeTaskRepository tasks = taskRepositoryProvider.getIfAvailable();
        TicketDraftRepository drafts = draftRepositoryProvider.getIfAvailable();
        TicketApprovalRepository approvals = approvalRepositoryProvider.getIfAvailable();
        if (tasks == null || drafts == null || approvals == null) {
            ApprovalSuspensionService degraded = new ApprovalSuspensionService(approvalService,
                    stateRepository, clock, continuation);
            LOG.warn("审批恢复编排降级装配（R1 形制）：三件套缺件（恢复任务仓储={}，草稿仓储={}，"
                    + "审批仓储={}）——批准臂不落恢复任务，结果轴恒带 {}",
                    tasks == null ? "缺" : "在册", drafts == null ? "缺" : "在册",
                    approvals == null ? "缺" : "在册",
                    ApprovalResumeOutcome.REASON_TASK_NOT_PERSISTED);
            return degraded;
        }
        ApprovalPreflightReader reader = new TicketApprovalPreflightReader(drafts, approvals);
        // 事务口必须是容器给的真事务管理器：本件是 new 出来的普通对象，@Transactional 注解
        // 在没有代理的情况下不会生效（R2 实测纠偏，理由见 ApprovalResumeOutbox 类注）。
        PlatformTransactionManager txManager = transactionManagerProvider.getIfAvailable();
        ApprovalResumeOutbox outbox = txManager == null
                ? new ApprovalResumeOutbox(approvalService, tasks, clock,
                        ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                : new ApprovalResumeOutbox(approvalService, tasks, clock,
                        ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, new TransactionTemplate(txManager));
        if (txManager == null) {
            LOG.warn("容器无 PlatformTransactionManager：审批与恢复任务写不原子，"
                    + "批准臂退化为直通（生产装配禁止此形态）");
        }
        ResumeExecution execution = new AssociationAxisExecutor(stateRepository, clock, continuation);
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks, execution, clock);
        ApprovalSuspensionService service = new ApprovalSuspensionService(approvalService,
                stateRepository, clock, continuation, reader, outbox, dispatcher);
        LOG.info("审批恢复编排装配完成：臂={}，续链场景={}，关联行节点={}，灰度键={}.{}=true，"
                        + "任务表=two_approval_resume_task，上限={}，同事务提交={}",
                mainline == null ? "降级（无主链，resumed 恒 false）" : "在册主链",
                RESUME_SCENE, ApprovalSuspensionService.ASSOCIATION_NODE.code(), GRAY_PREFIX,
                GRAY_KEY, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, outbox.transactional() ? "已启用" : "直通");
        return service;
    }

    /**
     * 生产续链口：审批通过后真的再跑一次主链（DEC-04 甲 的新 run 语义）。
     *
     * <p>续链用<b>新 runId</b>（{@code MainlineRequest.newRunId()}，逐字过在册
     * {@code RUN_ID_PATTERN}），因此不消耗 D68 的链级 attempt 预算，也不与挂起 run
     * 抢同一行状态（{@code uk_two_workflow_state_run}）。</p>
     */
    private static ApprovalSuspensionService.ApprovalContinuation mainlineContinuation(
            WorkflowMainline mainline) {
        if (mainline == null) {
            LOG.warn("主链不可得，续链口降级为空实现：恢复仍写关联行，但 resumed 恒为 false"
                    + "（code=AP_FLOW_RESUME_NOT_CONTINUED）");
            return ApprovalSuspensionService.noContinuation();
        }
        return (tenantId, userId, draftId, sessionId, associationRunId, traceId) -> {
            MainlineRequest request = MainlineRequest.of(MainlineRequest.newRunId(), tenantId, userId,
                    userId, sessionId == null ? MainlineRequest.NO_SESSION : sessionId, traceId,
                    RESUME_SCENE, RESUME_MESSAGE, List.of());
            MainlineResult result = mainline.run(request);
            return result == null || result.runId() == null ? "" : result.runId();
        };
    }
}
