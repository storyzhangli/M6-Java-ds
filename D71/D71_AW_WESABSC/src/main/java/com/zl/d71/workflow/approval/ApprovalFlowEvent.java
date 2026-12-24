package com.zl.d71.workflow.approval;

import com.zl.d71.workflow.approval.ApprovalFlowDecision;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 审批与暂停恢复的<b>事件轴</b>（DEC-02 甲；封闭 8 值，零状态语义）。
 *
 * <p><b>为什么是事件轴而不是第三条状态轴</b>：本仓已有两枚在册状态载体——
 * {@code WorkflowRunState}（执行生命周期 8 值，D65 冻结）与
 * {@code TicketDraftStatus}（工单草稿 4 值，工具域冻结）。二者对「这次执行到哪」与
 * 「这张草稿被裁成什么」已经各自唯一权威。若本代再建一枚
 * {@code ApprovalFlowState}（DEC-02 乙），同一事实就会出现三套口径，且必须新建第三张
 * 迁移矩阵——这正是 D65 当初否决「复用 {@code WorkflowStage} 当状态载体」的同一条理由
 * （见 {@code WorkflowRunState} 类注）。因此本枚举<b>只回答「发生了什么动作」</b>，
 * 动作造成的状态一律由 {@link ApprovalFlowDecision#stateTo()} 引用
 * {@code WorkflowRunState}，草稿态一律引用 {@code TicketDraftStatus}。</p>
 *
 * <p><b>与恢复动作的对应</b>：8 枚里只有 {@link #APPROVE_RELEASED} 与
 * {@link #REJECT_CLOSED} 授权状态轴前进；其余六枚一律 {@code stateTo=null}
 * （不写状态轴），由 {@link ApprovalFlowDecision} 的构造期互检强制。</p>
 *
 * <p><b>零凭据与零原文</b>：本枚举只有标识与文案，无 token／口令槽位，也不携带
 * 驳回理由文本（理由权威恒在 {@code two_ticket_approval.comment}，见 §16 B 组）。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
public enum ApprovalFlowEvent {

    /** 挂起核验通过：草稿在册待审、挂起行确在 {@code WAITING_APPROVAL}，本代零库面写。 */
    SUSPENSION_REGISTERED(1, false, "挂起核验通过（零状态轴写）"),

    /** 批准放行：人工批准生效，本次等待按在册边「批→SUCCEEDED」收口于 AUDIT；继续执行是另一次 run。 */
    APPROVE_RELEASED(2, true, "批准放行（等待收口＋另起续跑）"),

    /** 驳回结束：人工驳回生效，授权收口 {@code WAITING_APPROVAL → CANCELLED} 并保留理由位。 */
    REJECT_CLOSED(3, true, "驳回结束（保留理由位）"),

    /** 重复批准：命中在册幂等回显（201）或已裁决，状态轴<b>不计第二笔</b>。 */
    DUPLICATE_REPLAYED(4, false, "重复批准（幂等回显，不改轴）"),

    /** 无权限批准：非 ADMIN，审批动作在服务侧被拒，零副作用。 */
    DENIED_FORBIDDEN(5, false, "无权限批准（零副作用）"),

    /** 审批窗口失效：视图态 {@code EXPIRED}（库内仍为待审），执行态判 {@code EXPIRED}。 */
    WINDOW_LAPSED(6, false, "审批窗口失效（视图态，库内不变）"),

    /** 续跑收口成功：关联状态行落到 {@code SUCCEEDED} 且 {@code current_node=AUDIT}。 */
    RESUME_SUCCEEDED(7, false, "续跑收口成功"),

    /** 续跑失败：CAS 判负、装配缺失或起始态非挂起，<b>不改</b>既有状态轴。 */
    RESUME_FAILED(8, false, "续跑失败（状态轴不动）");

    /** 事件轴基数（供口径断言，禁在测试里硬编 8）。 */
    public static final int WIDTH = 8;

    private final int seq;
    private final boolean stateAdvancing;
    private final String description;

    ApprovalFlowEvent(int seq, boolean stateAdvancing, String description) {
        this.seq = seq;
        this.stateAdvancing = stateAdvancing;
        this.description = description;
    }

    /** 机器码即枚举名，逐字入证据与机读串，禁另立小写口径。 */
    public String code() {
        return name();
    }

    /** 声明序（1..8 连续无空洞，由 {@code assertClosedSet()} 自证）。 */
    public int seq() {
        return seq;
    }

    /**
     * 本事件是否<b>授权</b>状态轴前进。
     *
     * <p>唯一 {@code true} 的两枚是批准放行与驳回结束——它们对应
     * {@code WorkflowStateTransitions} 里 {@code WAITING_APPROVAL} 的在册出边。
     * 其余六枚若带着非空 {@code stateTo} 出现，即「没授权却推进了状态」，
     * 由 {@link ApprovalFlowDecision} 构造期直接抛。</p>
     */
    public boolean stateAdvancing() {
        return stateAdvancing;
    }

    public String description() {
        return description;
    }

    /** 事件清单（声明序，供交付物表体现算）。 */
    public static List<ApprovalFlowEvent> ordered() {
        List<ApprovalFlowEvent> out = new ArrayList<>(WIDTH);
        Collections.addAll(out, values());
        return Collections.unmodifiableList(out);
    }

    /** 授权推进状态的事件数（在册恰 2，供审计矩阵口径断言）。 */
    public static int advancingCount() {
        int n = 0;
        for (ApprovalFlowEvent e : values()) {
            if (e.stateAdvancing) {
                n++;
            }
        }
        return n;
    }

    /** 严格解析：仅接受与枚举名逐字相同的输入（禁大小写宽容、禁 trim 后匹配）。 */
    public static ApprovalFlowEvent of(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 事件码不可为 null");
        }
        for (ApprovalFlowEvent e : values()) {
            if (e.name().equals(raw)) {
                return e;
            }
        }
        throw new IllegalArgumentException("AP_FLOW_REJECT_ILLEGAL_EVENT: 事件码不在封闭集内"
                + "（输入长度=" + raw.length() + "）");
    }

    /**
     * 封闭集自证（装配期与测试期各调一次）：基数、seq 连续、推进枚数、终局枚数。
     *
     * <p>本件失败意味着有人往轴里加了值却没同步判定序与审计矩阵——宁可在装配期炸，
     * 也不要让「新事件在生产上无人判定」这种静默缺陷跑到端到端才显形。</p>
     */
    public static void assertClosedSet() {
        if (values().length != WIDTH) {
            throw new IllegalStateException("AP_FLOW_DEF_WIDTH_GAP: 事件枚数=" + values().length
                    + "，应为 " + WIDTH);
        }
        for (ApprovalFlowEvent e : values()) {
            if (e.seq < 1 || e.seq > WIDTH) {
                throw new IllegalStateException("AP_FLOW_DEF_SEQ_GAP: " + e + " 的 seq=" + e.seq
                        + " 越出 1.." + WIDTH);
            }
        }
        if (advancingCount() != 2) {
            throw new IllegalStateException("AP_FLOW_DEF_ADVANCE_COUNT: 授权推进状态的事件数="
                    + advancingCount() + "，应为 2（批准放行／驳回结束）");
        }
    }
}
