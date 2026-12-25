package com.zl.d72.workflow.regress;

import java.util.Set;

/**
 * 本代要回归的五类故障轴（brief 原话：模拟重启、重复事件、数据库超时、审批回写、工具重复响应）。
 *
 * <p><b>枚值不是自造分类</b>：每一枚都锚在已在册的判定件上，锚点写进 {@link #authority()}
 * 并由结构测试逐字在源码中定位（锚点消失即判红，而不是等运行期某条分支才暴露）。
 * 在册的故障语义权威有两位：{@code com.zl.d72.tool.ToolFailureKind}（工具面五值，含专枚
 * {@code DUPLICATE}）与 {@code workflow.resume.ResumeFailureKind}（恢复任务面五值，含
 * {@code STATE_CONFLICT}）；本枚只负责「回归轴」的粗粒度分桶，不复述它们的迁移语义。</p>
 *
 * <p>{@link #recoverable()} 给出本代口径：该故障发生后，链路是否允许<b>自动</b>继续
 * （重驱／重试）。注意 {@code APPROVAL_WRITEBACK} 与 {@code TOOL_DUPLICATE_RESPONSE}
 * 的「可恢复」含义是<b>幂等重放回显</b>，不是重新执行副作用——这与
 * {@code WorkflowContracts#APPROVAL} 的 {@code retryableOn={DUPLICATE}} 同轴。</p>
 */
public enum RegressFaultKind {

    /** 进程重启：恢复判定必须只依赖库面／账册，不依赖内存可变态。 */
    PROCESS_RESTART(1, "进程重启", "com.zl.d72.workflow.execution.ExecutionRecoveryService#recoverStale",
            true, "恢复判定与收口结论跨实例同值（判定无内存态），在册依据＝账册＋状态轨双读"),

    /** 重复事件／重复触发：同键二次推进必须不产生第二行、不改写终态。 */
    DUPLICATE_EVENT(2, "重复事件", "com.zl.d72.workflow.state.WorkflowStateEventPolicy#keyOf",
            true, "同键同迁移＝重放，库面 uk_two_workflow_state_run(run_id)＋uk_two_mainline_step_run_seq 兜底"),

    /** 数据库超时：瞬时故障按阶梯退避重试，达上限即终止（禁无限循环）。 */
    DATABASE_TIMEOUT(3, "数据库超时", "com.zl.d72.workflow.resume.ResumeTaskPolicy#kindOf",
            true, "DataAccessException→RUNTIME_FAILURE→RETRY，阶梯 30s/120s/600s，达 max_attempts 转 TERMINAL"),

    /** 审批回写：批准事实已提交后的恢复续链必须幂等（回写重放不重复推进状态轴）。 */
    APPROVAL_WRITEBACK(4, "审批回写", "com.zl.d72.workflow.resume.ApprovalResumeOutbox#submit",
            true, "ART- 任务键唯一（uk_two_approval_resume_task_key）＋ResumeTaskStatus 终态不可再写"),

    /** 工具重复响应：同键同载荷＝重放回显，同键异载荷＝冲突，禁二次副作用。 */
    TOOL_DUPLICATE_RESPONSE(5, "工具重复响应", "com.zl.d72.tool.ToolFailureKind#DUPLICATE",
            true, "APPROVAL.retryableOn={DUPLICATE} 与 APPROVAL_IDEMPOTENCY_CONFLICT 分治（重放 vs 409）");

    /** 封闭集宽度（结构测试现算对账）。 */
    public static final int WIDTH = 5;

    /** 全部故障轴码（清单固定呈现序）。 */
    public static final Set<String> CODES = Set.of(values()[0].name(), values()[1].name(),
            values()[2].name(), values()[3].name(), values()[4].name());

    private final int seq;
    private final String title;
    private final String authority;
    private final boolean recoverable;
    private final String mechanism;

    RegressFaultKind(int seq, String title, String authority, boolean recoverable, String mechanism) {
        this.seq = seq;
        this.title = title;
        this.authority = authority;
        this.recoverable = recoverable;
        this.mechanism = mechanism;
    }

    /** 机读码＝枚举名逐字。 */
    public String code() {
        return name();
    }

    /** 报告位序（1 起）。 */
    public int seq() {
        return seq;
    }

    /** 中文题名（进交付物，禁作机器码）。 */
    public String title() {
        return title;
    }

    /** 判定锚点，格式 {@code 全限定类名#成员}，结构测试须在源码中定位。 */
    public String authority() {
        return authority;
    }

    /** 本代口径：发生后是否允许自动继续（重驱／重试／重放）。 */
    public boolean recoverable() {
        return recoverable;
    }

    /** 在册机制串（进故障处理清单）。 */
    public String mechanism() {
        return mechanism;
    }

    /** 逐字解析，非法即拒。 */
    public static RegressFaultKind of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("RG_FAULT_REJECT_BLANK: 故障轴码不可为空");
        }
        for (RegressFaultKind k : values()) {
            if (k.name().equals(raw)) {
                return k;
            }
        }
        throw new IllegalArgumentException("RG_FAULT_UNKNOWN: 故障轴码须属 " + CODES + "，实=" + raw);
    }

    /** 封闭集自证：宽度、位序连续、码集同集、题名互斥。 */
    public static void assertClosedSet() {
        if (values().length != WIDTH) {
            throw new IllegalStateException("RG_DEF_FAULT_WIDTH: 枚数应=" + WIDTH + "，实=" + values().length);
        }
        java.util.Set<String> titles = new java.util.HashSet<>();
        for (int i = 0; i < values().length; i++) {
            RegressFaultKind k = values()[i];
            if (k.seq != i + 1) {
                throw new IllegalStateException("RG_DEF_FAULT_SEQ_GAP: 位序不连续，位=" + i);
            }
            if (!titles.add(k.title)) {
                throw new IllegalStateException("RG_DEF_FAULT_TITLE_DUP: 题名重复：" + k.title);
            }
            if (!k.authority.contains("#")) {
                throw new IllegalStateException("RG_DEF_FAULT_AUTHORITY_FORM: " + k.authority);
            }
        }
        if (CODES.size() != WIDTH) {
            throw new IllegalStateException("RG_DEF_FAULT_CODE_GAP: 码集宽度与枚数不等");
        }
    }
}
