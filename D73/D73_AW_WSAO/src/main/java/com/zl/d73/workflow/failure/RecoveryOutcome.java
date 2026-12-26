package com.zl.d73.workflow.failure;

import com.zl.d73.workflow.failure.LoopGuard;
import com.zl.d73.workflow.failure.RecoveryDecision;
import com.zl.d73.workflow.failure.RecoveryDisposition;
import com.zl.d73.workflow.mainline.MainlineResult;

import java.util.List;
import java.util.Objects;

/**
 * 恢复控制器的对外结论（一条链一次判定序列的完整投影）。
 *
 * <p><b>{@link #result()} 才是业务结果</b>：恢复层只回答「要不要再跑一次、什么时候必须停」，
 * 对外响应仍由最后一次 run 的 {@link MainlineResult} 组装（{@code EquipmentChatService}
 * 的 16 参响应轴逐字不变）。若有人改取首跑结果而丢弃重驱结果，就会出现
 * 「账上两次、响应一次」的错位——因此本件把 {@code results} 与 {@code decisions} 同表携带，
 * 并让 {@link #attempts()} 与两者数量互检（构造期即断言）。</p>
 *
 * <p><b>{@link #traceAxisRunId()}</b>：链上首跑 {@code runId}，同时是入口侧的
 * {@code traceId}（D67R2 起 runId 复用为路由 traceId，两台账同轴）。
 * 重驱的新 runId 不替换该轴——否则路由台账与主链步序就会在一次请求内断开，
 * 而那条同轴关系正是 R2 立下的判据。</p>
 *
 * @param chainId    链标识
 * @param attempts   本链实际发生的 run 次数
 * @param results    每次 run 的结果（序＝尝试序）
 * @param decisions  每次 run 后的恢复判定（与 {@code results} 等长同序）
 * @param finalRunId 最后一次 run 的标识
 * @author 项目迭代（失败分支、重试与终止）
 */
public record RecoveryOutcome(String chainId,
                              int attempts,
                              List<MainlineResult> results,
                              List<RecoveryDecision> decisions,
                              String finalRunId) {

    public RecoveryOutcome {
        Objects.requireNonNull(chainId, "chainId 不可为 null");
        LoopGuard.requireChainIdForm(chainId);
        results = results == null ? List.of() : List.copyOf(results);
        decisions = decisions == null ? List.of() : List.copyOf(decisions);
        if (results.isEmpty() || results.size() != decisions.size()) {
            throw new IllegalArgumentException("WF_OUTCOME_AXIS_LENGTH_MISMATCH: results="
                    + results.size() + " decisions=" + decisions.size() + "（一次 run 必有一次判定）");
        }
        if (attempts != results.size()) {
            throw new IllegalArgumentException("WF_OUTCOME_ATTEMPTS_DRIFT: attempts=" + attempts
                    + " 与 run 次数 " + results.size() + " 不等（尝试数只能由实际发生次数给出）");
        }
        if (finalRunId == null || finalRunId.isBlank()) {
            throw new IllegalArgumentException("WF_OUTCOME_REJECT_FINAL_RUN: finalRunId 不可为空");
        }
        int index = 0;
        for (RecoveryDecision decision : decisions) {
            index++;
            if (decision.attemptNo() != index) {
                throw new IllegalArgumentException("WF_OUTCOME_ATTEMPT_SEQUENCE: 第 " + index
                        + " 条判定的 attemptNo=" + decision.attemptNo() + "（判定序必须连续且从 1 起）");
            }
        }
        for (int i = 0; i < decisions.size() - 1; i++) {
            if (decisions.get(i).disposition() != RecoveryDisposition.RETRY_REDRIVE) {
                throw new IllegalArgumentException("WF_OUTCOME_REDIVE_AFTER_CLOSE: 第 " + (i + 1)
                        + " 条判定已收口，链不该再有下一次 run");
            }
        }
    }

    /** 业务结果（最后一次 run）。 */
    public MainlineResult result() {
        return results.get(results.size() - 1);
    }

    /** 最后一次判定（链终态与终止理由的出处）。 */
    public RecoveryDecision finalDecision() {
        return decisions.get(decisions.size() - 1);
    }

    /** 入口侧 trace 轴（首跑 runId）。 */
    public String traceAxisRunId() {
        return results.get(0).runId();
    }

    /** 本链是否发生过重驱。 */
    public boolean redriven() {
        return attempts > LoopGuard.FIRST_ATTEMPT;
    }

    /** 本链是否以失败/终止收口（{@code TERMINATE} 两枚终态之一）。 */
    public boolean terminated() {
        return finalDecision().retryStopped();
    }

    /** 全部判定理由串（台账与交付物③表格共用，禁各写一份格式化）。 */
    public List<String> reasons() {
        return decisions.stream().map(RecoveryDecision::reason).map(Enum::name).toList();
    }

    @Override
    public String toString() {
        return "RecoveryOutcome{chain=" + chainId + ", attempts=" + attempts
                + ", finalRun=" + finalRunId + ", disposition=" + finalDecision().disposition().name()
                + ", reason=" + finalDecision().reason().name()
                + ", state=" + finalDecision().closingState().code() + "}";
    }
}
