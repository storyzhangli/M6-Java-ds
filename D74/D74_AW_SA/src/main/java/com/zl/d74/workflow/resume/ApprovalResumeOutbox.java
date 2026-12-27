package com.zl.d74.workflow.resume;

import com.zl.d74.tool.approval.TicketApprovalResult;
import com.zl.d74.tool.approval.TicketApprovalService;
import com.zl.d74.workflow.approval.ApprovalFlowDecision;
import com.zl.d74.workflow.approval.ApprovalFlowEvent;
import com.zl.d74.workflow.approval.ApprovalSuspensionService;
import com.zl.d74.workflow.mainline.MainlineClock;
import com.zl.d74.workflow.resume.ResumeDispatcher;
import com.zl.d74.workflow.resume.ResumeTaskPolicy;
import com.zl.d74.workflow.resume.ResumeTaskRecord;
import com.zl.d74.workflow.resume.ResumeTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

import java.time.LocalDateTime;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 审批提交与恢复任务的<b>同事务边界</b>（P1-02 第 4、5 条）。
 *
 * <p><b>它解决的是 R1 留下的那条中间态</b>：R1 的 {@code applyApproval} 里，
 * {@code approvalService.approve(...)} 一返回，审批行<b>已经提交</b>（写路径自带
 * {@code @Transactional}），随后才写关联状态轴与调续链。若此刻进程退出或恢复写失败，
 * 库面就是「APPROVED，但没有任何地方记着还欠一次恢复」——不可查、不可重试、不可审计。</p>
 *
 * <p><b>做法（R2 实测纠偏后的形制）</b>：事务边界由构造期注入的
 * {@link TransactionOperations} <b>显式执行</b>，而不是在方法上贴一枚
 * {@code @Transactional}。原因在本仓可复现：本件在
 * {@code ApprovalFlowConfiguration} 里是 {@code new} 出来的普通对象，<b>不是 Spring bean，
 * 没有代理</b>，声明式注解在此根本不生效——注释说自己原子而实际不原子，比不写更坏。
 * 显式注入后「有没有真事务」成为可断言的事实（{@link #transactional()}），
 * 并能在 boot 臂里用真 {@code PlatformTransactionManager} 跑出一次真实回滚。</p>
 *
 * <p><b>事务内的两笔</b>：在册 {@code TicketApprovalWriter#persist} 的
 * {@code @Transactional}（默认 REQUIRED 传播）并入本事务，任务行 INSERT 也在其中，
 * 于是「审批生效」与「恢复承诺」<b>原子提交</b>：任务插不进去，审批就回滚，
 * 库里不会留下无人认领的 APPROVED。二者同库（ai_db 单数据源，实测），
 * 故<b>不</b>需要跨库最终一致方案，也<b>不</b>引入消息中间件（P1-02 第 6 条的如实回答）。</p>
 *
 * <p><b>刻意不放进事务的东西</b>：关联状态轴写与主链续跑在事务<b>之外</b>由
 * {@link ResumeDispatcher} 执行——把它们塞进同一事务会造成「恢复失败连坐回滚审批」，
 * 而 P1-03 第 5 条明确要求<b>恢复失败不得回滚已成功的审批事实</b>。
 * JSONL 台账（{@code TicketApprovalWriter} 内 {@code ledger.write}）是文件侧载体，
 * 不参与数据库回滚，该边界如实登记在风险清单，不在本件伪造「原子」承诺。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public class ApprovalResumeOutbox {

    private static final Logger LOG = LoggerFactory.getLogger(ApprovalResumeOutbox.class);

    private final TicketApprovalService approvalService;
    private final ResumeTaskRepository tasks;
    private final MainlineClock clock;
    private final int maxAttempts;
    private final TransactionOperations transaction;

    /** canonical 构造：带真事务边界（boot 与生产装配必须走此口）。 */
    public ApprovalResumeOutbox(TicketApprovalService approvalService, ResumeTaskRepository tasks,
                                MainlineClock clock, int maxAttempts,
                                TransactionOperations transaction) {
        if (approvalService == null || tasks == null || clock == null || transaction == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 审批服务、任务仓储、时钟与事务口不可为 null"
                    + "（事务口缺位即无原子承诺，必须显式传入，禁在件内自造）");
        }
        this.approvalService = approvalService;
        this.tasks = tasks;
        this.clock = clock;
        this.maxAttempts = ResumeTaskPolicy.requireMaxAttempts(maxAttempts);
        this.transaction = transaction;
    }

    /**
     * 直通构造（<b>仅单元臂与无事务管理器的降级装配可用</b>）。
     *
     * <p>行为：不加事务，两笔写各自提交——即 R1 的缺陷形态。本代保留它是为了让「原子性没生效」
     * 这件事在日志与 {@link #transactional()} 上显形，而不是静默伪装成已修好。</p>
     */
    public ApprovalResumeOutbox(TicketApprovalService approvalService, ResumeTaskRepository tasks,
                                MainlineClock clock, int maxAttempts) {
        this.approvalService = java.util.Objects.requireNonNull(approvalService,
                "RS_REJECT_NULL: 审批服务不可为 null");
        this.tasks = java.util.Objects.requireNonNull(tasks, "RS_REJECT_NULL: 任务仓储不可为 null");
        this.clock = java.util.Objects.requireNonNull(clock, "RS_REJECT_NULL: 时钟不可为 null");
        this.maxAttempts = ResumeTaskPolicy.requireMaxAttempts(maxAttempts);
        this.transaction = null;
        LOG.warn("恢复任务 outbox 以直通模式装配（无事务口）：审批与任务写不原子，"
                + "仅可用于单元臂或降级装配，禁用于生产");
    }

    /** 默认上限快照的读取口（供装配与测试对账，禁运行期改写策略常量）。 */
    public int maxAttempts() {
        return maxAttempts;
    }

    /** 本次装配是否真有事务边界（boot 臂据此断言「原子性确由容器事务管理器提供」）。 */
    public boolean transactional() {
        return transaction != null;
    }

    /**
     * 同事务提交：审批写入 ＋（判定为放行时）恢复任务建行。
     *
     * @param spec    审批动作入参（已由调用方完成前置校验）
     * @param judge   判定函数（由调用方提供，内部只调 {@code ApprovalFlowPolicy#decide}，
     *                本件<b>不</b>自建第二套判定）
     * @param taskPlan 任务轴计划（返回 {@code null}＝本臂不需要恢复任务，如驳回与未放行族）
     */
    public Outboxed submit(ApprovalSuspensionService.ResumeSpec spec,
                           Function<TicketApprovalResult, ApprovalFlowDecision> judge,
                           BiFunction<TicketApprovalResult, ApprovalFlowDecision, ResumeTaskRecord>
                                   taskPlan) {
        if (spec == null || judge == null || taskPlan == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 提交三参不可为 null");
        }
        if (transaction == null) {
            return submitOnce(spec, judge, taskPlan);
        }
        // 真事务：任一笔抛穿即整体回滚（boot 臂 E2E-07 用真库验证「任务写失败 ⇒ 审批不留半批」）。
        Object[] holder = transaction.execute(status -> new Object[]{submitOnce(spec, judge, taskPlan)});
        return (Outboxed) holder[0];
    }

    /** 事务体内的一次提交（抽出来是为了让直通与真事务走同一份逻辑，禁出现第二套写法）。 */
    private Outboxed submitOnce(ApprovalSuspensionService.ResumeSpec spec,
                                Function<TicketApprovalResult, ApprovalFlowDecision> judge,
                                BiFunction<TicketApprovalResult, ApprovalFlowDecision, ResumeTaskRecord>
                                        taskPlan) {
        LocalDateTime committedAt = clock.now();
        TicketApprovalResult result = approvalService.approve(spec.tenantId(), spec.approverUserId(),
                spec.draftId(), spec.decisionRaw(), spec.comment(), spec.traceId(), spec.requestId());
        ApprovalFlowDecision decision = judge.apply(result);
        ResumeTaskRecord planned = taskPlan.apply(result, decision);
        boolean created = false;
        if (planned != null) {
            created = tasks.insertIfAbsent(planned);
            if (!created) {
                LOG.info("恢复任务同键已存在（重复承诺），按幂等命中处理：taskKey={}", planned.taskKey());
            }
        }
        LOG.debug("outbox 提交点：draft={} 审批生效={} 任务建行={} 事务={}", spec.draftId(),
                result.effective(), created, transaction != null);
        return new Outboxed(result, decision, planned, created);
    }

    /**
     * 一次提交的产物。
     *
     * @param result        在册审批返回（原样透传，禁二次包装业务码）
     * @param decision      判定轴结论
     * @param task          计划落下的恢复任务（{@code null}＝本臂不需要恢复任务）
     * @param taskCreated   {@code true}＝本次新建；{@code false}＝同键已存在或未建
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    public record Outboxed(TicketApprovalResult result, ApprovalFlowDecision decision,
                           ResumeTaskRecord task, boolean taskCreated) {

        /** 轴位数（结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 4;

        public Outboxed {
            if (result == null || decision == null) {
                throw new IllegalArgumentException("RS_REJECT_RESULT_NULL: 提交产物必须携带审批结果与判定");
            }
        }

        /** 本臂是否需要派发恢复作业（只有「批准放行且确有任务行在册」才需要）。 */
        public boolean needsDispatch() {
            return decision.event() == ApprovalFlowEvent.APPROVE_RELEASED && task != null;
        }

        /** 审批是否真的写了库（生效码族，供「非法态零审批写」的对账断言）。 */
        public boolean approvalWritten() {
            return result.effective();
        }
    }
}
