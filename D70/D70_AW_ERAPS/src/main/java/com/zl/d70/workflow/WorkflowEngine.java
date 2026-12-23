package com.zl.d70.workflow;

import com.zl.d70.workflow.WorkflowDefinition;
import com.zl.d70.workflow.contract.WorkflowContracts;
import com.zl.d70.workflow.contract.WorkflowNodeContract;
import com.zl.d70.workflow.model.WorkflowFailureCode;
import com.zl.d70.workflow.model.WorkflowNode;
import com.zl.d70.workflow.model.WorkflowStage;
import com.zl.d70.workflow.model.WorkflowVerdict;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 工作流引擎骨架（进程内纯函数，零 Spring Bean／零端点／零 ChatClient）。
 *
 * <p><b>为什么本代不装配</b>（DEC-01 甲）：交付物是"边界设计"——工作流图、节点契约、
 * 状态枚举草案。把引擎注册成 Bean 会立即带来两个不可核验的许诺：一是它必须与既有
 * {@code EquipmentChatService}/{@code RagOrchestrator} 的六阶段串接（那是真实业务面，改动即越界），
 * 二是它需要 {@code ChatClient} 注入（本代明令禁止）。因此本代只交"可测的骨架"：
 * 拓扑定序、四要素校验、不变量守卫都在这一件里，节点<b>内部</b>做什么由
 * {@link NodeDecider} 回调决定，测试用桩件穷举。</p>
 *
 * <p><b>模型只能填 verdict，不能定路由</b>（BR-1）：{@link NodeDecider} 返回一个
 * {@link Decision}，引擎拿它去 {@link WorkflowDefinition#next} 查表。引擎侧另有一道
 * 结构性防线——见 {@link #run}，任何不在 {@code EDGES} 内的跳转直接抛，
 * 因此"模型说下一步去做 X"在类型系统上就没有通道。</p>
 *
 * <p><b>四条链路不变量（每条都有对应负向测试）</b>：
 * I1 每节点至多执行一次；I2 审计节点必须执行且恰为最后一步；
 * I3 步数上限＝{@link WorkflowDefinition#NODES} 长度（防环，即便 EDGES 被误改也不会活锁）；
 * I4 阶段态与失败码必须落在该节点契约声明的集合内（集外即第二口径，禁）。</p>
 */
public final class WorkflowEngine {

    /** 单步决策（由节点侧给出；引擎只消费，不解释业务）。 */
    public record Decision(WorkflowVerdict verdict, WorkflowStage stage, WorkflowFailureCode failureCode) {

        public Decision {
            Objects.requireNonNull(stage, "stage 不可为 null：无阶段态的步等于没记账");
        }

        /** 放行类决策（failureCode＝null 是合法形制，代表该节点未失败）。 */
        public static Decision proceed(WorkflowVerdict verdict, WorkflowStage stage) {
            return new Decision(verdict, stage, null);
        }

        /** 失败类决策：必须带在册失败码，禁"失败了但说不清为什么"。 */
        public static Decision failed(WorkflowVerdict verdict, WorkflowStage stage,
                                      WorkflowFailureCode failureCode) {
            Objects.requireNonNull(failureCode, "WF_DECISION_CODE_MISSING: 失败决策必须带码");
            return new Decision(verdict, stage, failureCode);
        }

        public boolean failed() {
            return failureCode != null;
        }
    }

    /** 已执行步的落账记录（审计行与测试断言的共同源）。 */
    public record Step(WorkflowNode node, Decision decision, int index) {

        public String code() {
            return node.code();
        }
    }

    /** 一次 run 的结果。 */
    public record RunResult(String runId, List<Step> steps, WorkflowVerdict finalVerdict,
                            WorkflowStage finalStage, WorkflowFailureCode finalFailureCode,
                            boolean audited) {

        public RunResult {
            steps = Collections.unmodifiableList(new ArrayList<>(steps));
        }

        /** 路径串（形如 {@code AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE>RISK_GATE>EMIT>AUDIT}），供图与台账对账。 */
        public String path() {
            StringBuilder sb = new StringBuilder();
            for (Step s : steps) {
                if (sb.length() > 0) {
                    sb.append('>');
                }
                sb.append(s.node().name());
            }
            return sb.toString();
        }

        public int size() {
            return steps.size();
        }

        /**
         * 业务结论所在步＝最后一个<b>非审计</b>步。
         *
         * <p>为什么必须另开这一轴：{@link #finalVerdict()} 取的是最后一步（恒为 {@code AUDIT}）
         * 的决策，那是「台账有没有写进去」，不是「这次请求给的是什么答复」。若台账与文档按
         * {@code finalVerdict} 记账，一条因越权被拒的链路会被记成 {@code ANSWER}——
         * 这属于把拒绝洗成放行，本代明令禁止（任务书 §13 死路 4）。</p>
         */
        public Step businessStep() {
            if (steps.isEmpty()) {
                throw new IllegalStateException("WF_RESULT_EMPTY: 零步结果不构成链路");
            }
            for (int i = steps.size() - 1; i >= 0; i--) {
                if (steps.get(i).node() != WorkflowDefinition.TERMINAL) {
                    return steps.get(i);
                }
            }
            return steps.get(0);
        }

        /** 业务结论（越权链此为 {@code DENIED}，与审计步的 {@code ANSWER} 互不遮蔽）。 */
        public WorkflowVerdict businessVerdict() {
            return businessStep().decision().verdict();
        }

        /** 业务阶段的终值（审计步阶段不在此轴，另由 {@link #finalStage()} 表征收口态）。 */
        public WorkflowStage businessStage() {
            return businessStep().decision().stage();
        }

        public WorkflowFailureCode businessFailureCode() {
            return businessStep().decision().failureCode();
        }
    }

    /** 节点决策回调（本代的唯一扩展位；桩件用于穷举拓扑，真实接入属后续议题）。 */
    public interface NodeDecider {

        Decision decide(WorkflowNode node, WorkflowStage previousStage, List<Step> history);
    }

    private WorkflowEngine() {
    }

    /**
     * 驱动一次链路。
     *
     * @param runId   运行标识（仅用于异常与日志定位，禁作业务键）
     * @param decider 节点决策回调
     * @return 结果含完整步序；审计步未落账即抛，不返回"半条链"
     * @throws IllegalStateException 任一不变量违例（{@code WF_INVARIANT_*} 前缀机读）
     */
    public static RunResult run(String runId, NodeDecider decider) {
        Objects.requireNonNull(decider, "decider 不可为 null");
        WorkflowDefinition.assertClosed();

        List<Step> steps = new ArrayList<>();
        Set<WorkflowNode> visited = EnumSet.noneOf(WorkflowNode.class);
        WorkflowNode node = WorkflowDefinition.ENTRY;
        WorkflowStage previousStage = null;
        Decision last = null;
        int maxSteps = WorkflowDefinition.NODES.size();

        while (true) {
            if (steps.size() >= maxSteps) {
                throw new IllegalStateException("WF_INVARIANT_STEP_LIMIT: run=" + runId
                        + " 上限=" + maxSteps + " 路径=" + join(steps));
            }
            if (!visited.add(node)) {
                throw new IllegalStateException("WF_INVARIANT_NODE_REENTRY: " + node + " run=" + runId);
            }
            WorkflowNodeContract contract = WorkflowContracts.of(node);
            Decision d = decider.decide(node, previousStage, List.copyOf(steps));
            if (d == null) {
                throw new IllegalStateException("WF_INVARIANT_DECISION_NULL: " + node);
            }
            if (!contract.allows(d.stage())) {
                throw new IllegalStateException("WF_INVARIANT_STAGE_OFF_CONTRACT: " + node
                        + " 观测到 " + d.stage() + " 不在四要素声明集内");
            }
            if (d.failed() && !contract.allows(d.failureCode())) {
                throw new IllegalStateException("WF_INVARIANT_CODE_OFF_CONTRACT: " + node
                        + " 产出 " + d.failureCode() + " 不在该节点失败集内");
            }
            if (d.verdict() == null) {
                throw new IllegalStateException("WF_INVARIANT_VERDICT_NULL: " + node);
            }
            steps.add(new Step(node, d, steps.size()));
            last = d;
            previousStage = d.stage();

            if (WorkflowDefinition.isTerminal(node)) {
                break;
            }
            node = WorkflowDefinition.next(node, d.verdict());
        }

        if (steps.get(steps.size() - 1).node() != WorkflowDefinition.TERMINAL) {
            throw new IllegalStateException("WF_INVARIANT_NOT_AUDITED: run=" + runId + " 路径=" + join(steps));
        }
        long auditCount = steps.stream().filter(s -> s.node() == WorkflowDefinition.TERMINAL).count();
        if (auditCount != 1L) {
            throw new IllegalStateException("WF_INVARIANT_AUDIT_COUNT: 期望 1 实=" + auditCount);
        }
        return new RunResult(runId, steps, last.verdict(), last.stage(), last.failureCode(), true);
    }

    /** 只读校验：给定步序是否构成合法前缀（供文档件与图对账，不落账）。 */
    public static boolean isLegalPrefix(List<WorkflowNode> path) {
        if (path == null || path.isEmpty() || path.get(0) != WorkflowDefinition.ENTRY) {
            return false;
        }
        for (int i = 1; i < path.size(); i++) {
            if (!WorkflowDefinition.successors(path.get(i - 1)).contains(path.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static String join(List<Step> steps) {
        StringBuilder sb = new StringBuilder();
        for (Step s : steps) {
            if (sb.length() > 0) {
                sb.append('>');
            }
            sb.append(s.node().name());
        }
        return sb.toString();
    }
}
