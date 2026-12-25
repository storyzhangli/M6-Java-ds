package com.zl.d72.workflow.contract;

import com.zl.d72.workflow.model.WorkflowFailureCode;
import com.zl.d72.workflow.model.WorkflowNode;
import com.zl.d72.workflow.model.WorkflowStage;
import com.zl.d72.tool.ToolFailureKind;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 单节点四要素契约（输入／输出／失败态／可重复执行条件）。
 *
 * <p><b>为什么用 record 而非 {@code Map<String,Object>}</b>：任务书 §3 BR-4 与项目规则
 * 「核心契约使用封闭类型」同源——四要素是本代交付物②，若以无约束 Map 表达，
 * 键名拼错、漏字段、类型漂移都在运行期不可见，而本仓同类守卫（{@code ToolCatalog}
 * 的 schema 双向等集校验）正是靠强类型闭合把这类错误压到装配期。
 * 输出类型直接用 {@code Class<?>} 编译期引用真实产物类型，禁字符串类名（防孤立引用）。</p>
 *
 * <p><b>失败态不新增码值</b>：{@link #failureCodes()} 里的每一枚都是
 * {@link WorkflowFailureCode}（其本身又是既有对外码的别名），故节点失败语义
 * 在响应、台账、审计三处只有一个来源。</p>
 *
 * @param node        节点身份（唯一键，禁重复登记）
 * @param title       中文题名（仅文档与图使用，禁作机器码）
 * @param authority   唯一判定权威，格式 {@code ClassName#method}；该串必须能在本仓源码中定位
 * @param inputTypes  输入类型（编译期真实类）
 * @param inputFields 输入形参名（机读，供文档／图／对账；可为空列表，禁 null）
 * @param outputType  输出类型（编译期真实类）
 * @param legalStages 该节点允许观测到的阶段态（闭合集，集外即不变量违例）
 * @param failureCodes 该节点可产出的失败码（空集＝该节点不得直接产出失败，只能推进）
 * @param repeatability 可重复执行条件
 */
public record WorkflowNodeContract(
        WorkflowNode node,
        String title,
        String authority,
        List<Class<?>> inputTypes,
        List<String> inputFields,
        Class<?> outputType,
        Set<WorkflowStage> legalStages,
        Set<WorkflowFailureCode> failureCodes,
        Repeatability repeatability) {

    /**
     * 可重复执行条件。
     *
     * <p>口径对齐既有幂等机制（非自造）：{@code TicketDraftIdempotencyPolicy} 以稳定字段哈希
     * 造 {@code draftId}（{@code DR-}＋sha256 前 32 位），{@code TicketApprovalIdempotencyPolicy}
     * 以「同键同载荷＝重放、同键不同载荷＝{@code APPROVAL_IDEMPOTENCY_CONFLICT}」定论。
     * 本件把同一条纪律按节点声明出来，禁在节点内另设一套幂等口径。</p>
     *
     * @param replaySafe            同一输入重跑是否不产生新业务结果
     * @param idempotencyKeyFields  幂等键字段（空列表＝该节点无需键，因它纯读）
     * @param retryableOn           允许自动重试的失败种类（唯一权威＝{@link ToolFailureKind}；
     *                              空集＝任何失败都不自动重试，须整链重入）
     * @param mechanism             机制说明（在册依据，含既有实现位点）
     */
    public record Repeatability(
            boolean replaySafe,
            List<String> idempotencyKeyFields,
            Set<ToolFailureKind> retryableOn,
            String mechanism) {

        public Repeatability {
            idempotencyKeyFields = List.copyOf(Objects.requireNonNull(idempotencyKeyFields,
                    "idempotencyKeyFields 不可为 null（纯读节点请传空列表）"));
            retryableOn = Set.copyOf(Objects.requireNonNull(retryableOn, "retryableOn 不可为 null"));
            if (mechanism == null || mechanism.isBlank()) {
                throw new IllegalArgumentException("WF_CONTRACT_MECHANISM_BLANK: 可重复性必须给在册依据");
            }
            // 注：replaySafe=false 且无幂等键是合法形制（如追加式审计台账），
            // 此时 mechanism 必须写明"为何不可重放"，由 WorkflowContractTest 断言其非空且含依据位点。
        }
    }

    public WorkflowNodeContract {
        Objects.requireNonNull(node, "node 不可为 null");
        Objects.requireNonNull(outputType, "outputType 不可为 null");
        Objects.requireNonNull(repeatability, "repeatability 不可为 null");
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("WF_CONTRACT_TITLE_BLANK: " + node);
        }
        if (authority == null || !authority.contains("#")) {
            throw new IllegalArgumentException("WF_CONTRACT_AUTHORITY_FORM: 须为 ClassName#method，实="
                    + authority);
        }
        inputTypes = List.copyOf(Objects.requireNonNull(inputTypes, "inputTypes 不可为 null"));
        if (inputTypes.isEmpty()) {
            throw new IllegalArgumentException("WF_CONTRACT_INPUT_EMPTY: " + node);
        }
        inputFields = List.copyOf(Objects.requireNonNull(inputFields, "inputFields 不可为 null（无具名形参传空列表）"));
        legalStages = Set.copyOf(Objects.requireNonNull(legalStages, "legalStages 不可为 null"));
        if (legalStages.isEmpty()) {
            throw new IllegalArgumentException("WF_CONTRACT_STAGE_EMPTY: " + node);
        }
        failureCodes = Set.copyOf(Objects.requireNonNull(failureCodes, "failureCodes 不可为 null"));
    }

    /** 该节点是否声明了"可直接产出"的失败码（审计节点的失败是链路级，单独口径）。 */
    public boolean canFail() {
        return !failureCodes.isEmpty();
    }

    /** 阶段态越界判定（供引擎与测试共用，禁在别处重写该规则）。 */
    public boolean allows(WorkflowStage stage) {
        return legalStages.contains(Objects.requireNonNull(stage, "stage 不可为 null"));
    }

    /** 失败码越界判定。 */
    public boolean allows(WorkflowFailureCode code) {
        return failureCodes.contains(Objects.requireNonNull(code, "code 不可为 null"));
    }
}
