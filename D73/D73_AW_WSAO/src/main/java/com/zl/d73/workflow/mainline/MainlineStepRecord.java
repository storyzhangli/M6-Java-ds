package com.zl.d73.workflow.mainline;

import com.zl.d73.workflow.mainline.MainlineClock;
import com.zl.d73.workflow.mainline.MainlinePhase;
import com.zl.d73.workflow.mainline.MainlineStepPO;
import com.zl.d73.workflow.mainline.MybatisMainlineStepRepository;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.model.WorkflowStage;
import com.zl.d73.workflow.model.WorkflowVerdict;

/**
 * 主链单步留痕（任务书 §2.4；内存视图，与 {@link MainlineStepPO} 一一对应）。
 *
 * <p><b>{@code failureCode} 为 {@code null} 表示无失败</b>，而不是空串：本类是内存对象，
 * {@code null} 在类型面上就与"有一枚码"可分；只有落库（{@link MainlineStepPO#getFailureCode()}）
 * 时才转成空串占位（沿用 {@code WorkflowRunRecorder.NO_FAILURE} 的库面口径，禁「无」/NA）。
 * 两口径各在其层，不在内存里预先掺入哨兵串。</p>
 *
 * @param index       {@code WorkflowEngine} 给出的 0 起步序
 * @param node        本步节点（拓扑轴）
 * @param phase       本步阶段（本代第四轴，由 {@link MainlinePhase#of} 单源派生）
 * @param stage       本步对外结论轴
 * @param verdict     本步裁决轴
 * @param failureCode 本步失败码，{@code null}＝无失败
 * @param calls       本步触发的真件调用次数（含上游只读调用，ML-3/4/5 的零调用判据来源）
 * @param elapsedMillis 本步耗时（{@link MainlineClock} 单调读数差，非负）
 * @author  项目迭代（确定性主流程实现）
 */
public record MainlineStepRecord(int index,
                                 WorkflowNode node,
                                 MainlinePhase phase,
                                 WorkflowStage stage,
                                 WorkflowVerdict verdict,
                                 WorkflowFailureCode failureCode,
                                 int calls,
                                 long elapsedMillis) {

    /** 1 起步序（库列 {@code step_seq} 口径＝{@code index+1}，与引擎 {@code Step.index()} 单源）。 */
    public int seq() {
        return index + 1;
    }

    /** 本步是否失败（有码即失败，禁靠 {@code verdict} 猜）。 */
    public boolean failed() {
        return failureCode != null;
    }

    /** 库面口径的失败码（空串＝无失败）。 */
    public String failureCodeOrEmpty() {
        return failureCode == null ? MybatisMainlineStepRepository.NO_FAILURE : failureCode.code();
    }

    /** 三轴合一的短投影，交付物②③表格与断言消息共用（避免各写一份格式化）。 */
    @Override
    public String toString() {
        return "S" + seq() + "[" + node.name() + "/" + phase.name() + "]"
                + "->" + (stage == null ? "-" : stage.name())
                + "/" + (verdict == null ? "-" : verdict.name())
                + (failureCode == null ? "" : "#" + failureCode.name())
                + "(calls=" + calls + ",ms=" + elapsedMillis + ")";
    }
}
