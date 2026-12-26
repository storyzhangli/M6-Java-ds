package com.zl.d73.workflow.regress;

import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.regress.IdempotencyKeyLedger;

import java.util.Objects;
import java.util.Set;

/**
 * 幂等键轴的一行（交付物②「幂等回归报告」的机读单元）。
 *
 * <p><b>为什么把键轴单独立册</b>：本仓的幂等性散在六处键构造点与四处库面唯一键上，
 * 每处各自有守卫测试，但<b>从未同面呈现</b>。结果是「换了前缀还能不能撞库面唯一键」
 * 「某条键是否确定性派生（同输入同值）」这类问题只能靠人翻代码回答。本代把八枚轴登记为
 * 一行一轴，前缀与形态串<b>全部现读在册常量</b>（见 {@link IdempotencyKeyLedger}），
 * 于是常量一改，册子自动跟随、跨轴互斥闸立刻判红。</p>
 *
 * @param axis           轴标识（封闭枚举，禁自造）
 * @param prefix         在册前缀字面（现读常量）
 * @param formPattern    键形态正则串（现读 {@code Pattern#pattern()} 或按在册常量派生）
 * @param origin         形态串来源（在册正则 / 由在册前缀＋主体宽度派生）
 * @param constructor    唯一构造点，格式 {@code ClassName#method}
 * @param determinism    确定性口径（本代回归判据）
 * @param stablySampled  能否由在册构造函数算出逐字稳定的样本键（随机号段轴为假）
 * @param dbUk           库面兜底唯一键名（{@code uk_*}），无库面落点为空串
 * @param columnLimit    键列宽上限（现读在册常量；{@code 0}＝本轴不声明列宽常量）
 * @param nodes          关联节点（禁空集：每枚键都必须说清服务于哪个节点）
 * @param semantics      重放语义（中文口径，进交付物）
 */
public record IdempotencyKeyAxis(
        KeyAxis axis,
        String prefix,
        String formPattern,
        FormOrigin origin,
        String constructor,
        Determinism determinism,
        boolean stablySampled,
        String dbUk,
        int columnLimit,
        Set<WorkflowNode> nodes,
        String semantics) {

    /** 键轴标识（封闭集，宽度由结构测试对账 {@link IdempotencyKeyLedger#WIDTH}）。 */
    public enum KeyAxis {

        /** 状态迁移事件键。 */
        STATE_EVENT(1, "状态事件键"),

        /** 一次 run 的标识。 */
        RUN(2, "运行标识"),

        /** 工单草稿幂等键（兼对外 draftId）。 */
        TICKET_DRAFT(3, "工单草稿键"),

        /** 审批幂等键（兼对外 approvalId）。 */
        TICKET_APPROVAL(4, "审批幂等键"),

        /** 审批续链恢复任务键。 */
        RESUME_TASK(5, "恢复任务键"),

        /** 链级重驱账册键。 */
        CHAIN_ATTEMPT(6, "链尝试键"),

        /** 路由判定入账键。 */
        ROUTE_DECISION(7, "路由判定键"),

        /** 会话派生工单引用位。 */
        CANDIDATE_REF(8, "候选引用位");

        /** 轴数（与册行数同值对账）。 */
        public static final int WIDTH = 8;

        private final int seq;
        private final String title;

        KeyAxis(int seq, String title) {
            this.seq = seq;
            this.title = title;
        }

        public int seq() {
            return seq;
        }

        public String title() {
            return title;
        }

        /** 机读码＝枚举名逐字。 */
        public String code() {
            return name();
        }
    }

    /** 形态串来源：区分「在册已有正则」与「按在册常量派生」，禁把两者混为既有事实。 */
    public enum FormOrigin {

        /** 直接现读在册 {@code java.util.regex.Pattern} 常量。 */
        IN_REGISTER,

        /** 由在册前缀常量＋在册主体宽度派生（该轴没有独立 Pattern 常量）。 */
        DERIVED_FROM_CONSTANTS
    }

    /** 确定性口径（本代回归的核心分桶，决定「重复触发」能否靠键本身判掉）。 */
    public enum Determinism {

        /** 同输入必同值：重放可直接命中现值。 */
        DETERMINISTIC,

        /** 每次新建随机值：同一次尝试的重复提交由库面唯一键与上层判据兜住。 */
        NONCE_RANDOM,

        /** 对外标识与键同值（一一映射，独立列仅为可查性）。 */
        DERIVED_SAME_VALUE
    }

    /** 表格轴宽（渲染与断言共用）。 */
    public static final int AXIS_WIDTH = 11;

    public IdempotencyKeyAxis {
        Objects.requireNonNull(axis, "axis 不可为 null");
        Objects.requireNonNull(origin, "origin 不可为 null");
        Objects.requireNonNull(determinism, "determinism 不可为 null");
        nodes = Set.copyOf(Objects.requireNonNull(nodes, "nodes 不可为 null"));
        if (prefix == null || prefix.isBlank()) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_PREFIX: 前缀不可为空，轴=" + axis);
        }
        if (!prefix.matches("^[A-Z]{2,5}-$")) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_PREFIX_FORM: 前缀应为大写缩加连字符，实="
                    + prefix);
        }
        if (formPattern == null || formPattern.isBlank() || !formPattern.startsWith("^" + prefix)) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_PATTERN: 形态串须以 ^前缀 开头，轴=" + axis
                    + " 实=" + formPattern);
        }
        if (constructor == null || !constructor.contains("#")) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_CONSTRUCTOR_FORM: 须 ClassName#method，实="
                    + constructor);
        }
        if (!dbUk.isEmpty() && !dbUk.matches("^uk_[A-Za-z0-9_]+$")) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_UK_FORM: 库面兜底须为 uk_*，实=" + dbUk);
        }
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_NO_NODE: 轴 " + axis + " 必须声明关联节点");
        }
        if (columnLimit < 0) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_COLUMN_LIMIT: 列宽不可为负，实=" + columnLimit);
        }
        if (semantics == null || semantics.isBlank()) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_SEMANTICS: 轴 " + axis + " 缺重放语义");
        }
        if (determinism == Determinism.NONCE_RANDOM && stablySampled) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_SAMPLE_FORM: 随机号段轴不得宣称逐字稳定，轴="
                    + axis);
        }
        if (origin == FormOrigin.IN_REGISTER && !formPattern.equals(formPattern.trim())) {
            throw new IllegalArgumentException("RG_AXIS_REJECT_PATTERN_SPACE: 在册形态串含首尾空白，轴=" + axis);
        }
    }

    /** 样例键是否合本轴形态（逐字匹配，禁大小写宽容；带空白即不合）。 */
    public boolean matches(String key) {
        return key != null && !key.isEmpty() && key.equals(key.trim())
                && java.util.regex.Pattern.compile(formPattern).matcher(key).matches();
    }

    /** 行机读码（报告与断言共用）。 */
    public String machineCode() {
        return axis.code() + "|" + prefix + "|" + origin.name() + "|" + determinism.name()
                + "|" + (dbUk.isEmpty() ? "-" : dbUk) + "|" + nodes.size();
    }
}
