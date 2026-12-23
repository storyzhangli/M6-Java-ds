package com.zl.d70.workflow.resume;

import com.zl.d70.tool.audit.ToolCallLedger;
import com.zl.d70.workflow.resume.ResumeFailureKind;
import com.zl.d70.workflow.resume.ResumeTaskStatus;
import com.zl.d70.workflow.state.WorkflowStateEventPolicy;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 恢复任务的标识、退避与失败分类策略（纯函数，零状态、零 IO）。
 *
 * <p><b>确定性标识</b>（P1-02 第 7 条）：{@link #taskKeyOf} 与 R1 的
 * {@code ApprovalSuspensionService#associationRunIdOf} 同族——同一（租户，草稿，审批）必得同一键，
 * 于是「重复审批／重复承诺恢复」在唯一键上天然收敛为一行，而不是靠调用方自觉。</p>
 *
 * <p><b>退避阶梯与上限</b>（P1-02 第 8 条／P1-03 第 6 条）：三档 30s／2min／10min，
 * 默认上限 3 次；越上限即 {@code TERMINAL}（转人工），配合 {@code claim} 的库面谓词
 * {@code attempt_no < max_attempts}，「不会无限重试」同时有 Java 闸与 SQL 闸两道证据。</p>
 *
 * <p><b>失败分类决定重试与否</b>（P1-03 第 2 条）：业务拒绝与状态冲突<b>不重试</b>——
 * 拿重试去撞同一道业务闸或同一处 CAS，等于用循环绕过审批权威与状态机；
 * 瞬时运行时异常与空产出<b>可重试</b>，但计入上限。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public final class ResumeTaskPolicy {

    /** 任务键前缀（与 {@code WFS-}／{@code DR-}／{@code WS-} 同族形制，禁新立含义）。 */
    public static final String TASK_PREFIX = "ART-";

    /** 无恢复任务时的显式占位（空串；与 {@code ApprovalSuspensionService.NO_CONTINUATION} 同形制）。 */
    public static final String NO_TASK = "";

    /** 任务键形态：前缀＋32 位小写十六进制（长度恒 36 ≤ 列宽 64）。 */
    public static final Pattern TASK_KEY_PATTERN =
            Pattern.compile(TASK_PREFIX + "[0-9a-f]{" + WorkflowStateEventPolicy.KEY_BODY_LENGTH + "}");

    /** 默认尝试上限（含首次）。 */
    public static final int DEFAULT_MAX_ATTEMPTS = 3;

    /** 退避阶梯（毫秒，索引 0 对应第 1 次失败后的等待）。 */
    public static final long[] BACKOFF_LADDER_MILLIS = {30_000L, 120_000L, 600_000L};

    /** 进程中断租约：认领后超过该时长仍未推进，即判定消费者已退出，可被回收。 */
    public static final long CLAIM_LEASE_MILLIS = 900_000L;

    /** 封闭码提取：在册四族前缀（审批／工作流／恢复任务／工具），禁把整段异常原文当码。 */
    private static final Pattern CODE_PATTERN =
            Pattern.compile("\\b(AP_FLOW|WF|RS|TOOL|AUTH)_[A-Z0-9_]{2,40}");

    /** 策略件宽度（结构测试现算对账：可重试的分类数）。 */
    public static final int RETRYABLE_KIND_WIDTH = 2;

    /** 不可重试的分类数（与 {@link #RETRYABLE_KIND_WIDTH} 之和＝失败分类枚数－占位枚）。 */
    public static final int TERMINAL_KIND_WIDTH = 2;

    private ResumeTaskPolicy() {
    }

    /** 处置结论：可重试（回 FAILED 排队）或终止（回 TERMINAL 转人工）。 */
    public enum Action {

        /** 回 {@code FAILED} 并排 {@code next_attempt_at}，等待下一次认领。 */
        RETRY,

        /** 直接回 {@code TERMINAL}，交人工介入（禁再自动推进）。 */
        TERMINATE
    }

    /**
     * 确定性任务键（同输入同值，禁引入时间戳或随机位——那会让幂等失效）。
     *
     * <p><b>三轴必填且禁分隔符</b>：键由 {@code |} 拼接后取摘要，任一轴为空或含分隔符，
     * 都可能让两组不同事实派生出同一个键（与在册审批键的歧义键闸同族）。恢复任务一旦撞错行，
     * 丢的是「谁欠谁一次恢复」这笔账，故此处不做宽容。</p>
     */
    public static String taskKeyOf(String tenantId, String draftId, String approvalId) {
        requireAxis(tenantId, "tenantId");
        requireAxis(approvalId, "approvalId");
        WorkflowStateEventPolicy.requireValidDraftId(draftId);
        String joined = String.join(WorkflowStateEventPolicy.AXIS_SEPARATOR,
                tenantId, draftId, approvalId);
        return TASK_PREFIX + ToolCallLedger.sha256Hex(joined)
                .substring(0, WorkflowStateEventPolicy.KEY_BODY_LENGTH);
    }

    private static void requireAxis(String value, String axis) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_AXIS_BLANK: " + axis
                    + " 不可为空（无锚点的恢复任务键会让幂等判定失去意义）");
        }
        if (value.contains(WorkflowStateEventPolicy.AXIS_SEPARATOR)) {
            throw new IllegalArgumentException("RS_REJECT_AXIS_FORM: " + axis
                    + " 含幂等分隔符即歧义键（禁入键轴）");
        }
    }

    /** 任务键形态判定（逐字匹配，禁大小写宽容）。 */
    public static boolean isTaskKey(String value) {
        return value != null && TASK_KEY_PATTERN.matcher(value).matches();
    }

    /** 第 {@code attemptNo} 次失败后的退避毫秒（越界取末档，禁抛错打断恢复）。 */
    public static long backoffMillis(int attemptNo) {
        if (attemptNo < 1) {
            throw new IllegalArgumentException("RS_REJECT_ATTEMPT_RANGE: 退避序号应 ≥1（实测="
                    + attemptNo + "）");
        }
        int index = Math.min(attemptNo - 1, BACKOFF_LADDER_MILLIS.length - 1);
        return BACKOFF_LADDER_MILLIS[index];
    }

    /** 第 {@code attemptNo} 次失败后的下次可尝试时刻。 */
    public static LocalDateTime nextAttemptAt(LocalDateTime now, int attemptNo) {
        requireTime(now);
        return now.plusNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(backoffMillis(attemptNo)));
    }

    /** 租约回收后的下次可尝试时刻（不再叠加阶梯，避免中断任务排在很远未来而事实上永不重试）。 */
    public static LocalDateTime reclaimNextAttemptAt(LocalDateTime now) {
        requireTime(now);
        return now.plusNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(BACKOFF_LADDER_MILLIS[0]));
    }

    /** 分类→处置（P1-03 第 2 条的唯一映射表，禁在调用点各自解释）。 */
    public static Action dispositionOf(ResumeFailureKind kind) {
        if (kind == null) {
            return Action.TERMINATE;
        }
        return switch (kind) {
            case BLANK_CONTINUATION, RUNTIME_FAILURE -> Action.RETRY;
            case BUSINESS_REJECT, STATE_CONFLICT, NONE -> Action.TERMINATE;
        };
    }

    /** 异常分类（先判不可重试的两族，再落入瞬时族；{@code null} 保守判业务拒绝即不重试）。 */
    public static ResumeFailureKind kindOf(Throwable failure) {
        if (failure == null) {
            return ResumeFailureKind.BUSINESS_REJECT;
        }
        if (failure instanceof DuplicateKeyException) {
            return ResumeFailureKind.STATE_CONFLICT;
        }
        if (failure instanceof DataAccessException) {
            // 库面不可用（含连接中断）属瞬时故障：审批事实已提交，重试恢复而非终止。
            return ResumeFailureKind.RUNTIME_FAILURE;
        }
        if (failure instanceof IllegalStateException) {
            return ResumeFailureKind.STATE_CONFLICT;
        }
        if (failure instanceof IllegalArgumentException) {
            return ResumeFailureKind.BUSINESS_REJECT;
        }
        if (failure instanceof RuntimeException) {
            return ResumeFailureKind.RUNTIME_FAILURE;
        }
        return ResumeFailureKind.STATE_CONFLICT;
    }

    /** 失败封闭码提取：优先取在册码族字面，取不到才退化为异常类名派生码；恒 ≤48。 */
    public static String codeOf(Throwable failure) {
        if (failure == null) {
            return "RS_REJECT_NULL_FAILURE";
        }
        String message = failure.getMessage();
        if (message != null) {
            Matcher matcher = CODE_PATTERN.matcher(message);
            if (matcher.find()) {
                return matcher.group();
            }
        }
        return cap("RS_EX_" + failure.getClass().getSimpleName().toUpperCase(java.util.Locale.ROOT));
    }

    /**
     * 安全摘要（P1-03 第 4 条）：<b>零堆栈、零异常原文、零业务文案</b>——
     * 只出分类名＋异常类名＋封闭码，再过在册净化闸二次兜底。
     */
    public static String summaryOf(ResumeFailureKind kind, Throwable failure) {
        String raw = "kind=" + (kind == null ? ResumeFailureKind.NONE.name() : kind.name())
                + " ex=" + (failure == null ? "-" : failure.getClass().getSimpleName())
                + " code=" + codeOf(failure);
        return WorkflowStateEventPolicy.sanitizeSummary(raw);
    }

    /** 是否已达上限（含等于：等于上限即下一次认领谓词不成立）。 */
    public static boolean exhausted(int attemptNo, int maxAttempts) {
        return attemptNo >= maxAttempts;
    }

    /** 上限快照校验（建行时即钉，禁把 0／负数／越界值写进 {@code max_attempts}）。 */
    public static int requireMaxAttempts(int maxAttempts) {
        if (maxAttempts < 1 || maxAttempts > ResumeTaskStatus.MAX_ATTEMPTS_LIMIT) {
            throw new IllegalArgumentException("RS_REJECT_MAX_ATTEMPTS_RANGE: 上限应属 1.."
                    + ResumeTaskStatus.MAX_ATTEMPTS_LIMIT + "（实测=" + maxAttempts + "）");
        }
        return maxAttempts;
    }

    /** 封闭集自证：分类到处置的映射必须恰为「2 可重试＋2 不可重试」，且阶梯非空递增。 */
    public static void assertClosedSet() {
        int retry = 0;
        int terminate = 0;
        for (ResumeFailureKind kind : ResumeFailureKind.values()) {
            if (kind == ResumeFailureKind.NONE) {
                continue;
            }
            if (dispositionOf(kind) == Action.RETRY) {
                retry++;
            } else {
                terminate++;
            }
        }
        if (retry != RETRYABLE_KIND_WIDTH || terminate != TERMINAL_KIND_WIDTH) {
            throw new IllegalStateException("RS_DEF_DISPOSITION_GAP: 处置映射应为 "
                    + RETRYABLE_KIND_WIDTH + " 可重试＋" + TERMINAL_KIND_WIDTH + " 不可重试，实测="
                    + retry + "/" + terminate);
        }
        if (BACKOFF_LADDER_MILLIS.length == 0) {
            throw new IllegalStateException("RS_DEF_LADDER_EMPTY: 退避阶梯不可为空");
        }
        for (int i = 1; i < BACKOFF_LADDER_MILLIS.length; i++) {
            if (BACKOFF_LADDER_MILLIS[i] <= BACKOFF_LADDER_MILLIS[i - 1]) {
                throw new IllegalStateException("RS_DEF_LADDER_NOT_ASCENDING: 阶梯必须递增，位=" + i);
            }
        }
        if (DEFAULT_MAX_ATTEMPTS > BACKOFF_LADDER_MILLIS.length + 6) {
            throw new IllegalStateException("RS_DEF_MAX_ATTEMPTS_ORPHAN: 默认上限远超阶梯覆盖范围");
        }
    }

    private static String cap(String value) {
        return value.length() > WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH
                ? value.substring(0, WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH) : value;
    }

    private static void requireTime(LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("RS_REJECT_TIME_NULL: 时刻必由时钟注入，禁组件内自取");
        }
    }
}
