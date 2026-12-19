package com.zl.d66.workflow.mainline;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 主链运行参数（前缀 {@code app.workflow.mainline}；DEC-06 乙／DEC-14 乙 的开关落点）。
 *
 * <p><b>本代刻意不提供"主链开关"</b>：DEC-04 乙 把 {@code EquipmentChatService#chatLocked}
 * 改接主链后，若再留一条 {@code enabled=false} 的回退分支，等于同一条业务链存在两套
 * 产出路径——两套路径的引用口径、澄清文案、落轮次序必然随时间漂移，而本仓对
 * "零第二套逻辑"的在册纪律（{@code McpSurfaceNoSecondLogicTest} 同一判据）不允许我
 * 在主链主题上先开这个口子。回滚的正确做法是回滚代码（本轮零 commit，工作树即回滚面），
 * 不是运行时切路径。</p>
 *
 * <p><b>两个证据面开关的默认值是真值</b>：{@link #stateAxisEnabled}（DEC-14 乙：主链每步
 * 联动 {@code two_workflow_state}）与 {@link #stepLedgerEnabled}（DEC-06 乙：主链每步写
 * {@code two_mainline_step}）。关掉它们只影响<b>证据落盘</b>，不影响业务结论——
 * 这也是"可关"的前提：能关的必须是观测面，不能关的是链路语义。</p>
 *
 * <p>{@link #stepDeadlineMillis} 的用法必须说清，否则它就是个假旋钮：本代只在
 * <b>调用前</b>做预算判定（{@code WorkflowMainline#emit} 入口比较累计耗时与预算），
 * 不做异步取消——真件模型调用一旦发出，取消需要额外的执行器与线程面，
 * 属另一代议题。因此超时有两条来源，且互不遮蔽：
 * ① 预算耗尽→ {@code MODEL_TIMEOUT} 且 {@code modelCalls} 不增（零外呼）；
 * ② 真件抛出超时类异常→ {@code MODEL_TIMEOUT} 且 {@code modelCalls==1}（不重试）。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@Data
@ConfigurationProperties(prefix = "app.workflow.mainline")
public class MainlineConfig {

    /** 引擎步上限（默认 10＝8 节点上限＋2 余量；越限由 {@code WorkflowEngine} 抛不变量码）。 */
    private int maxSteps = 10;

    /** 单链生成预算（毫秒）；预算耗尽即走 {@code MODEL_TIMEOUT} 且零外呼。 */
    private long stepDeadlineMillis = 8000L;

    /** DEC-14 乙：是否逐步联动状态轴（{@code two_workflow_state}）。 */
    private boolean stateAxisEnabled = true;

    /** DEC-06 乙：是否逐步写步骤台账（{@code two_mainline_step}）。 */
    private boolean stepLedgerEnabled = true;

    /** RISK_GATE 查目录用的在册只读工具名（闸本身不产判定，只读契约）。 */
    private String gateToolName = "assess_request_risk";

    /** 证据检索 topK（进 {@code RagRequest.topK}，受 {@code RagProperties.maxTopK} 面约束）。 */
    private int evidenceTopK = 3;

    /** 是否允许工单草稿轨（false 时 {@code draftRequested} 一律降级为回答轨并留痕）。 */
    private boolean draftTrackEnabled = true;

    /** 装配期自证：非法值直接抛，不留到第一次 run。 */
    public void validate() {
        if (maxSteps < 2 || maxSteps > 64) {
            throw new IllegalStateException("ML_DEF_CONFIG_STEPS: maxSteps 必须在 [2,64]（实="
                    + maxSteps + "）");
        }
        if (stepDeadlineMillis < 1L) {
            throw new IllegalStateException("ML_DEF_CONFIG_DEADLINE: stepDeadlineMillis 必须 >= 1"
                    + "（实=" + stepDeadlineMillis + "）");
        }
        if (evidenceTopK < 1 || evidenceTopK > 1000) {
            throw new IllegalStateException("ML_DEF_CONFIG_TOPK: evidenceTopK 必须在 [1,1000]"
                    + "（实=" + evidenceTopK + "）");
        }
        if (gateToolName == null || gateToolName.trim().isEmpty()) {
            throw new IllegalStateException("ML_DEF_CONFIG_GATE_TOOL: gateToolName 不可为空");
        }
    }
}
