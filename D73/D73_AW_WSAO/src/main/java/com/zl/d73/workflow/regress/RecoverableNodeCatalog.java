package com.zl.d73.workflow.regress;

import com.zl.d73.workflow.contract.WorkflowNodeContract;
import com.zl.d73.workflow.contract.WorkflowContracts;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.regress.RecoverableNodeEntry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 可恢复节点目录（交付物①「恢复测试」的第一张表，本代唯一登记处）。
 *
 * <p><b>为什么要有这张表，而契约表已经存在</b>：{@code WorkflowContracts} 登记的是
 * 「节点能否重放、按哪些字段重放、哪些失败可自动重试」，但它<b>没有</b>回答两件事——
 * ① 该节点出问题时，由哪个已在册的恢复入口接手；② 库面上哪条唯一键为它兜底。
 * 这两问分散在 {@code ExecutionRecoveryService}／{@code ResumeDispatcher}／
 * {@code ApprovalResumeOutbox}／{@code db/*.sql} 四处，从来没有同面呈现过；
 * 本代是回归层，把四者钉在一张表上，并让测试逐轴现算对账（锚点消失即判红）。</p>
 *
 * <p><b>零复刻纪律</b>：{@code position／title／replaySafe／keyFields／retryableOn／mechanism／
 * authority} 七轴一律在构造期从 {@link WorkflowContracts} 现读，本类不写任何节点布尔值或键字段字面量。
 * 因此一旦契约表改了某节点的 {@code replaySafe}，目录自动跟随，不存在「目录说可重放、契约说不行」
 * 的双头真相。</p>
 *
 * <p>本代只登记，不改在册判定：恢复入口与库面唯一键都是<b>引用</b>（{@code ClassName#method}
 * 与 {@code uk_*} 名），由 {@code RegressStructureTest} 在源码与 DDL 中逐字定位，
 * {@code RecoverableCatalogRegressionTest} 再逐枚复跑该入口的确定性结论。</p>
 */
public final class RecoverableNodeCatalog {

    /** 恢复入口：状态轴陈旧收口（重复触发命中终态与冲突前缀，见该类 javadoc 四条硬边界）。 */
    public static final String ENTRY_STATE_RECOVER =
            "com.zl.d73.workflow.execution.ExecutionRecoveryService#recoverStale";

    /** 恢复入口：链级重驱（新 runId、同 chainId，越上限即 {@code WF_LOOP_GUARD_TRIP}）。 */
    public static final String ENTRY_CHAIN_REDRIVE =
            "com.zl.d73.workflow.failure.WorkflowRecoveryController#execute";

    /** 恢复入口：审批续链任务入库（ART- 键唯一，重放不产生第二条任务）。 */
    public static final String ENTRY_APPROVAL_OUTBOX =
            "com.zl.d73.workflow.resume.ApprovalResumeOutbox#submit";

    /** 恢复入口：续链任务派发与租约回收（CAS 认领，判负即让位）。 */
    public static final String ENTRY_RESUME_DISPATCH =
            "com.zl.d73.workflow.resume.ResumeDispatcher#dispatch";

    /** 恢复入口：瞬态故障的处置判定（表外失败码＝不重驱，fail-closed）。 */
    public static final String ENTRY_RECOVERY_POLICY =
            "com.zl.d73.workflow.failure.RecoveryPolicy#decide";

    /** 恢复入口：恢复判定（无失败臂直接以既有产出收口，禁空转）。 */
    public static final String ENTRY_RECOVERY_STANDARD =
            "com.zl.d73.workflow.failure.RecoveryPolicy#standard";

    /** 目录唯一实例（按 {@link WorkflowNode#position()} 升序，禁 Set 迭代序漂移）。 */
    private static final List<RecoverableNodeEntry> ENTRIES = build();

    private RecoverableNodeCatalog() {
    }

    /**
     * 逐节点登记。
     *
     * <p>恢复入口与库面兜底的取值口径（全部对应已在册件，非本代新造）：
     * 纯读节点（AUTHZ／CLASSIFY／RISK_GATE／RETRIEVE）无恢复入口，只给处置判定入口；
     * 写侧节点按「谁写谁兜底」给库面唯一键；不可重放节点（CONTEXT_LOAD／AUDIT）
     * 的恢复一律走状态轨收口或链级重驱，绝不就地重试。</p>
     */
    private static List<RecoverableNodeEntry> build() {
        List<RecoverableNodeEntry> out = new ArrayList<>();
        for (WorkflowNodeContract c : WorkflowContracts.all()) {
            WorkflowNodeContract.Repeatability r = c.repeatability();
            Anchor a = anchor(c.node());
            out.add(new RecoverableNodeEntry(c.node(), c.node().position(), c.title(),
                    r.replaySafe(), r.idempotencyKeyFields(), r.retryableOn(), r.mechanism(),
                    c.authority(), a.recoveryEntry(), a.dbGuard(), a.note()));
        }
        return List.copyOf(out);
    }

    /** 单节点的恢复入口＋库面兜底登记（本代唯一新增知识，逐枚有出处）。 */
    private record Anchor(String recoveryEntry, String dbGuard, String note) {
    }

    private static Anchor anchor(WorkflowNode node) {
        return switch (node) {
            case AUTHZ -> new Anchor(ENTRY_RECOVERY_STANDARD, RecoverableNodeEntry.NO_GUARD,
                    "纯读点查，无写侧兜底；重入等价由契约登记，恢复层无需接手（同凭据同身份三轴）。");
            case CLASSIFY -> new Anchor(ENTRY_RECOVERY_STANDARD, RecoverableNodeEntry.NO_GUARD,
                    "确定性规则集零模型调用，重入同果；失败码 INTENT_CLASSIFY_FAILED 属业务判定，不进重驱表。");
            case CONTEXT_LOAD -> new Anchor(ENTRY_STATE_RECOVER, "uk_session_sequence",
                    "本链第一个写侧且 replaySafe=false：重入会多落一条 PENDING 消息，故只允许"
                            + "「新建一次 run」（链级）或状态轨陈旧收口，禁就地重试；"
                            + "库面以 (session_id, sequence_no) 唯一键兜底重复轮次。");
            case RETRIEVE -> new Anchor(ENTRY_RECOVERY_POLICY, RecoverableNodeEntry.NO_GUARD,
                    "两段皆只读（召回＋评估门禁），重放不改库面；瞬态三码（TIMEOUT／UPSTREAM_ERROR／"
                            + "RATE_LIMITED）由 RecoveryPolicy#decide 判链级重驱，空证据族按受控收口。");
            case RISK_GATE -> new Anchor(ENTRY_RECOVERY_STANDARD, RecoverableNodeEntry.NO_GUARD,
                    "纯判定零写零模型，UNSUPPORTED 即 fail-closed 拒载，恢复层不得降级放行。");
            case EMIT -> new Anchor(ENTRY_CHAIN_REDRIVE, "uk_two_ticket_draft_key",
                    "两轨分治：回答轨只断言终态轴一致；工单草稿轨以 DR- 键天然幂等，"
                            + "链级重驱由 WorkflowRecoveryController#execute 接手，库面同键不落第二行。");
            case APPROVAL -> new Anchor(ENTRY_APPROVAL_OUTBOX, "uk_two_ticket_approval_key",
                    "人工节点：工作流只能等待与回显，不得自动批准；重放口径＝同键同载荷回显、"
                            + "同键异载荷 409，续链任务经 ApprovalResumeOutbox#submit 入库（ART- 键唯一）。");
            case AUDIT -> new Anchor(ENTRY_RESUME_DISPATCH, "uk_two_workflow_run_id",
                    "追加式台账且 replaySafe=false：重入即多一行，故终态落账由 CAS 与"
                            + "run_id 唯一键兜底，恢复层以「重复触发不产生第二笔生效写」为正向证据。");
        };
    }

    /** 全部行（在册序）。 */
    public static List<RecoverableNodeEntry> entries() {
        return ENTRIES;
    }

    /** 单点取用，缺登记即抛。 */
    public static RecoverableNodeEntry of(WorkflowNode node) {
        return ENTRIES.stream().filter(e -> e.node() == node).findFirst()
                .orElseThrow(() -> new IllegalStateException("RG_CATALOG_MISSING: " + node));
    }

    /** 目录行数（与契约表、节点枚举三方现算对账）。 */
    public static int size() {
        return ENTRIES.size();
    }

    /** 契约表行数（现读，禁引用旧数字）。 */
    public static int contractSize() {
        return WorkflowContracts.size();
    }

    /** 节点枚举宽度（现读）。 */
    public static int nodeWidth() {
        return WorkflowNode.values().length;
    }

    /** 不可重放节点（按位序）。 */
    public static List<WorkflowNode> replayUnsafeNodes() {
        return ENTRIES.stream().filter(e -> !e.replaySafe()).map(RecoverableNodeEntry::node).toList();
    }

    /** 有写侧的节点（派生口径：不可重放 或 声明了键字段）。 */
    public static List<WorkflowNode> writeSideNodes() {
        return ENTRIES.stream().filter(RecoverableNodeEntry::writeSide).map(RecoverableNodeEntry::node).toList();
    }

    /** 声明了自动重试面的节点。 */
    public static List<WorkflowNode> autoRetryNodes() {
        return ENTRIES.stream().filter(RecoverableNodeEntry::autoRetryable)
                .map(RecoverableNodeEntry::node).toList();
    }

    /** 目录去重后的恢复入口集合（在册序，禁 Set 迭代序）。 */
    public static Set<String> recoveryEntries() {
        Set<String> seen = new LinkedHashSet<>();
        for (RecoverableNodeEntry e : ENTRIES) {
            if (!RecoverableNodeEntry.NO_ENTRY.equals(e.recoveryEntry())) {
                seen.add(e.recoveryEntry());
            }
        }
        return Set.copyOf(seen);
    }

    /** 目录去重后的库面唯一键集合。 */
    public static Set<String> dbGuards() {
        Set<String> seen = new LinkedHashSet<>();
        for (RecoverableNodeEntry e : ENTRIES) {
            if (!RecoverableNodeEntry.NO_GUARD.equals(e.dbGuard())) {
                seen.add(e.dbGuard());
            }
        }
        return Set.copyOf(seen);
    }

    /** 逐行机读码（测试与证据件共用，禁两处各渲染一遍）。 */
    public static List<String> machineCodes() {
        List<String> out = new ArrayList<>(ENTRIES.size());
        for (RecoverableNodeEntry e : ENTRIES) {
            out.add(e.machineCode());
        }
        return List.copyOf(out);
    }

    /**
     * 内部一致性自证（构造即校验，供测试与调用方共用）。
     *
     * <p>三档硬闸：① 行数＝契约行数＝节点枚数；② 位序严格递增且从 1 起；
     * ③ 每行的七轴与 {@code WorkflowContracts} 现读值全等（现算比现算，不是比快照）。</p>
     */
    public static Map<String, Integer> assertConsistent() {
        if (ENTRIES.size() != contractSize() || ENTRIES.size() != nodeWidth()) {
            throw new IllegalStateException("RG_DEF_CATALOG_WIDTH: 目录=" + ENTRIES.size()
                    + " 契约=" + contractSize() + " 节点枚=" + nodeWidth());
        }
        int prev = 0;
        for (RecoverableNodeEntry e : ENTRIES) {
            if (e.position() != prev + 1) {
                throw new IllegalStateException("RG_DEF_CATALOG_ORDER: 位序断裂，节点=" + e.node()
                        + " 期望=" + (prev + 1) + " 实=" + e.position());
            }
            prev = e.position();
            WorkflowNodeContract.Repeatability r = WorkflowContracts.of(e.node()).repeatability();
            if (r.replaySafe() != e.replaySafe()
                    || !r.idempotencyKeyFields().equals(e.keyFields())
                    || !r.retryableOn().equals(e.retryableOn())
                    || !r.mechanism().equals(e.mechanism())
                    || !WorkflowContracts.of(e.node()).authority().equals(e.authority())) {
                throw new IllegalStateException("RG_DEF_CATALOG_DRIFT: 节点 " + e.node()
                        + " 的契约轴与目录不一致（本目录必须现读契约，禁另存副本）");
            }
        }
        Set<WorkflowNode> nodes = new LinkedHashSet<>();
        for (RecoverableNodeEntry e : ENTRIES) {
            if (!nodes.add(e.node())) {
                throw new IllegalStateException("RG_DEF_CATALOG_DUP: 节点重复登记 " + e.node());
            }
        }
        if (recoveryEntries().isEmpty() || dbGuards().isEmpty()) {
            throw new IllegalStateException("RG_DEF_CATALOG_ANCHOR_EMPTY: 恢复入口或库面兜底不可为空集");
        }
        return Map.of("rows", ENTRIES.size(), "entries", recoveryEntries().size(),
                "guards", dbGuards().size(), "unsafe", replayUnsafeNodes().size(),
                "writeSide", writeSideNodes().size(), "retryNodes", autoRetryNodes().size());
    }

    /** 交付物表格行（Markdown，供报告件直接嵌入；数值全部来自 {@link #entries()}）。 */
    public static List<String> markdownRows() {
        List<String> out = new ArrayList<>(ENTRIES.size());
        for (RecoverableNodeEntry e : ENTRIES) {
            out.add("| N" + e.position() + " `" + e.node().code() + "` | " + e.title()
                    + " | " + (e.replaySafe() ? "可重放" : "**不可重放**")
                    + " | " + (e.keyFields().isEmpty() ? "无键" : String.join("／", e.keyFields()))
                    + " | " + (e.retryableOn().isEmpty() ? "不自动重试"
                        : e.retryableOn().stream().map(Enum::name).sorted().toList())
                    + " | `" + (RecoverableNodeEntry.NO_ENTRY.equals(e.recoveryEntry())
                        ? "无（重入即重跑）" : simple(e.recoveryEntry())) + "`"
                    + " | `" + (RecoverableNodeEntry.NO_GUARD.equals(e.dbGuard()) ? "无" : e.dbGuard()) + "` |");
        }
        return List.copyOf(out);
    }

    /** 全限定入口的短形（表格可读性；机读面仍用全限定串）。 */
    public static String simple(String fullyQualified) {
        Objects.requireNonNull(fullyQualified, "fullyQualified 不可为 null");
        int dot = fullyQualified.lastIndexOf('.');
        return dot < 0 ? fullyQualified : fullyQualified.substring(dot + 1);
    }
}
