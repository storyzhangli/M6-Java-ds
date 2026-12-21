package com.zl.d68.workflow.failure;

import com.zl.d68.workflow.WorkflowDefinition;
import com.zl.d68.workflow.model.WorkflowNode;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 循环护栏与链上界（D68「禁止无限循环」的唯一可计算权威）。
 *
 * <p><b>本类存在的理由是一件实测出来的缺口（任务书 §1.6 G3）</b>：
 * {@code MainlineConfig.maxSteps=10} 看起来像步数闸，但引擎的步上限硬取
 * {@code WorkflowDefinition.NODES.size()}（{@code WorkflowEngine:158}），
 * {@code maxSteps} 只在装配期做<b>下界</b>自检（{@code WorkflowMainline:169}）——
 * 把它调到 64 一步也不会多跑。因此「链最多跑多少」在本仓此前<b>没有真权威</b>，
 * 本类把它补成可断言的派生量，并显式登记该配置项的语义边界（见 {@link #engineStepCap()}）。</p>
 *
 * <p><b>上界是乘出来的，不是拍的</b>：设在册节点数 {@code N=8}、重驱上限 {@code R}，
 * 则一条链的最坏步数 {@code = N × (R+1)}。{@code R=1} 时为 16 步；
 * 引擎的 I1（节点重入即抛）与 I3（单 run 步数 &lt; N 才允许继续）已经把 {@code N} 封顶，
 * 所以本类只需再封 {@code R}，「无限循环」在两个轴上同时不可能：
 * 单 run 内无环（拓扑禁自环，{@code WorkflowDefinition#assertClosed}），
 * 跨 run 有界（本类 {@link #assertWithinCap}）。</p>
 *
 * <p><b>纯函数、零状态、禁实例化</b>：与 {@code WorkflowStateMachine} 同形制，
 * 构造器抛 {@link AssertionError}，避免有人把它注册成第二个「重试协调器」。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
public final class LoopGuard {

    /** 链标识前缀（与 {@code WFS-}／{@code RTD-}／{@code WS-} 同族形制）。 */
    public static final String CHAIN_ID_PREFIX = "WFC-";

    /** 链标识形态：{@code WFC-} ＋ 32 位小写十六进制。 */
    public static final Pattern CHAIN_ID_PATTERN = Pattern.compile("^WFC-[0-9a-f]{32}$");

    /** 首跑序号（{@code attemptNo} 从 1 起，0 不是合法尝试号）。 */
    public static final int FIRST_ATTEMPT = 1;

    /** 链级重驱上限缺省值（DEC-11 甲：常量，不进 {@code MainlineConfig}，避免再造一个假旋钮）。 */
    public static final int CHAIN_REDRIVE_CAP = 1;

    /** 重驱上限可配置下界（0＝完全禁用重驱，回落到 D67R2 行为）。 */
    public static final int CHAIN_REDRIVE_CAP_MIN = 0;

    /** 重驱上限可配置上界（最坏链步数 8×3＝24，仍在引擎单 run 上限的三倍内，可人工核验）。 */
    public static final int CHAIN_REDRIVE_CAP_MAX = 2;

    /** 链步数上界的绝对天花板（越界即说明有人把重驱上限推到了不可审计的量级）。 */
    public static final int CHAIN_STEP_CEILING_HARD_LIMIT = 64;

    /** 与 {@code WorkflowDefinition#NODES} 同源的节点数（现取，不写字面量 8）。 */
    private static final int NODE_COUNT = WorkflowDefinition.NODES.size();

    private LoopGuard() {
        throw new AssertionError("LoopGuard 是纯函数常量件，禁实例化");
    }

    /** 引擎实际生效的单 run 步上限（唯一权威＝节点数，不是 {@code MainlineConfig.maxSteps}）。 */
    public static int engineStepCap() {
        return NODE_COUNT;
    }

    /** 在册节点数（图、台账、上界推导共用）。 */
    public static int nodeCount() {
        return NODE_COUNT;
    }

    /**
     * 一条链的最坏步数上界＝节点数 ×（重驱上限＋1）。
     *
     * @param redriveCap 重驱上限，必须过 {@link #validateCap(int)}
     */
    public static int chainStepUpperBound(int redriveCap) {
        validateCap(redriveCap);
        return NODE_COUNT * (redriveCap + 1);
    }

    /**
     * 一条链的墙钟预算上界＝单 run 生成预算 ×（重驱上限＋1）。
     *
     * <p>乘数而非新增常量：单 run 预算的权威是 {@code MainlineConfig.stepDeadlineMillis}
     * （在册默认 8000ms，D66 起）。本类若另写一个 16000 字面量，就会出现
     * 「主链按 8000 判、恢复层按 16000 判」的双预算口径，而恢复层应当只会<b>收紧</b>。</p>
     */
    public static long chainDeadlineMillis(long perRunDeadlineMillis, int redriveCap) {
        validateCap(redriveCap);
        if (perRunDeadlineMillis < 1L) {
            throw new IllegalArgumentException("WF_LOOP_GUARD_REJECT_DEADLINE: 单 run 预算必须 >= 1"
                    + "（实=" + perRunDeadlineMillis + "）");
        }
        return perRunDeadlineMillis * (long) (redriveCap + 1);
    }

    /** 重驱上限取值域闸（0..2，越界即装配失败，不留到运行期）。 */
    public static void validateCap(int redriveCap) {
        if (redriveCap < CHAIN_REDRIVE_CAP_MIN || redriveCap > CHAIN_REDRIVE_CAP_MAX) {
            throw new IllegalArgumentException("WF_LOOP_GUARD_CAP_RANGE: 重驱上限必须在 ["
                    + CHAIN_REDRIVE_CAP_MIN + "," + CHAIN_REDRIVE_CAP_MAX + "]（实=" + redriveCap + "）");
        }
        if (chainStepUpperBoundUnchecked(redriveCap) > CHAIN_STEP_CEILING_HARD_LIMIT) {
            throw new IllegalArgumentException("WF_LOOP_GUARD_STEP_CEILING: 最坏链步数 "
                    + chainStepUpperBoundUnchecked(redriveCap) + " 越过天花板 "
                    + CHAIN_STEP_CEILING_HARD_LIMIT);
        }
    }

    /** {@link #validateCap} 内部用的无校验版本（避免递归）。 */
    private static int chainStepUpperBoundUnchecked(int redriveCap) {
        return NODE_COUNT * (redriveCap + 1);
    }

    /**
     * 尝试号越限即抛——这是「达到重试上限后终止」的强制执行点。
     *
     * @param attemptNo 即将发起的尝试序号（首跑＝1）
     * @param redriveCap 重驱上限
     * @throws IllegalStateException {@code WF_LOOP_GUARD_TRIP}（机读前缀，供台账与测试断言）
     */
    public static void assertWithinCap(int attemptNo, int redriveCap) {
        validateCap(redriveCap);
        int permittedRuns = redriveCap + 1;
        if (attemptNo > permittedRuns) {
            throw new IllegalStateException("WF_LOOP_GUARD_TRIP: chainId 轴尝试号 " + attemptNo
                    + " 超过允许 run 数 " + permittedRuns + "（首跑 1＋重驱 " + redriveCap
                    + "）——重驱预算已尽，必须终止而非继续循环");
        }
        if (attemptNo < FIRST_ATTEMPT) {
            throw new IllegalArgumentException("WF_LOOP_GUARD_REJECT_ATTEMPT: attemptNo 必须 >= "
                    + FIRST_ATTEMPT + "（实=" + attemptNo + "）");
        }
    }

    /** 链是否已无重驱余量（{@code RecoveryPolicy} 第 4 闸用；不抛异常，只答布尔）。 */
    public static boolean redriveExhausted(int attemptNo, int redriveCap) {
        return attemptNo - FIRST_ATTEMPT >= redriveCap;
    }

    /**
     * 本次尝试是否<b>越出</b>允许的 run 数（台账入账闸用；与 {@link #redriveExhausted} 不同轴）。
     *
     * <p>两者极易混用而含义相反：{@code redriveExhausted} 回答「跑完这一次之后还能不能再重驱」，
     * 因此在<b>最后一次被允许的 run</b> 上也为真；入账要回答的是「这一次 run 本身是否越限」，
     * 若误用前者，{@code cap=1} 的第二次（合法）run 将无法入账，
     * 台账就会系统性少记最接近事故的那一行。</p>
     */
    public static boolean runCountExceeded(int attemptNo, int redriveCap) {
        validateCap(redriveCap);
        return attemptNo > redriveCap + 1;
    }

    /** 生成一枚合形态的链标识（与 {@code MainlineRequest.newRunId()} 同族，不引入新号段规则）。 */
    public static String newChainId() {
        return CHAIN_ID_PREFIX + UUID.randomUUID().toString().replace("-", "");
    }

    /** 链标识形态校验（台账写前的第一道闸）。 */
    public static void requireChainIdForm(String chainId) {
        if (chainId == null || !CHAIN_ID_PATTERN.matcher(chainId).matches()) {
            throw new IllegalArgumentException("WF_LOOP_GUARD_REJECT_CHAIN_ID: 须为 "
                    + CHAIN_ID_PREFIX + "＋32 位小写十六进制（实="
                    + (chainId == null ? "null" : chainId) + "）");
        }
    }

    /** 节点序的可读投影（进日志与图对账，零文本原文；与 {@code RunResult#path()} 同形）。 */
    public static String pathOf(Iterable<WorkflowNode> nodes) {
        StringBuilder sb = new StringBuilder();
        for (WorkflowNode node : nodes) {
            if (sb.length() > 0) {
                sb.append('>');
            }
            sb.append(node == null ? "?" : node.name());
        }
        return sb.toString();
    }
}
