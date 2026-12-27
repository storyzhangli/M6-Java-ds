package com.zl.d74.workflow.regress;

import com.zl.d74.tool.ToolFailureKind;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.regress.RecoverableNodeCatalog;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 可恢复节点目录的一行（交付物①「恢复测试」的机读单元）。
 *
 * <p><b>字段分两类，纪律不同</b>：
 * ① {@code replaySafe／keyFields／retryableOn／mechanism／authority} 是<b>契约现读值</b>，
 * 由 {@link RecoverableNodeCatalog} 在装配时从 {@code WorkflowContracts.of(node).repeatability()}
 * 与 {@code contract.authority()} 直接取，本包不持有任何字面量副本；
 * ② {@code recoveryEntry／dbGuard／note} 是<b>本代新增的回归知识</b>——把「哪个节点出问题由哪个
 * 在册恢复入口处置、库面兜底在哪」显式登记出来。第②类不做臆断：入口必须写成
 * {@code ClassName#method} 且能在源码定位，库面唯一键必须写成 {@code uk_*} 且能在
 * {@code src/main/resources/db/*.sql} 现扫命中，两者都由 {@code RecoverableCatalogRegressionTest}
 * 与 {@code RegressStructureTest} 逐字核对。</p>
 *
 * @param node        节点身份（契约表键，禁重复）
 * @param position    节点位序（取 {@link WorkflowNode#position()}，现读）
 * @param title       中文题名（契约现读，仅文档使用）
 * @param replaySafe  同输入重跑是否不产生新业务结果（契约现读）
 * @param keyFields   幂等键字段（契约现读；空列表＝该节点无需键）
 * @param retryableOn 允许自动重试的失败种类（契约现读；空集＝须整链重入）
 * @param mechanism   在册机制串（契约现读，禁改写）
 * @param authority   判定权威 {@code ClassName#method}（契约现读）
 * @param recoveryEntry 恢复入口 {@code ClassName#method}；纯读／纯判定节点为空串（{@link #NO_ENTRY}）
 * @param dbGuard     库面兜底唯一键名；无写侧兜底为空串（{@link #NO_GUARD}）
 * @param note        中文口径（进交付物表格；纯读节点须写明「重入即重跑，无恢复入口」）
 */
public record RecoverableNodeEntry(
        WorkflowNode node,
        int position,
        String title,
        boolean replaySafe,
        List<String> keyFields,
        Set<ToolFailureKind> retryableOn,
        String mechanism,
        String authority,
        String recoveryEntry,
        String dbGuard,
        String note) {

    /** 无恢复入口的在册字面（纯读与纯判定节点）。 */
    public static final String NO_ENTRY = "";

    /** 无库面唯一键兜底的在册字面。 */
    public static final String NO_GUARD = "";

    /** 表格轴宽（渲染与断言共用，禁各处自算）。 */
    public static final int AXIS_WIDTH = 11;

    public RecoverableNodeEntry {
        Objects.requireNonNull(node, "node 不可为 null");
        Objects.requireNonNull(title, "title 不可为 null");
        Objects.requireNonNull(mechanism, "mechanism 不可为 null");
        Objects.requireNonNull(authority, "authority 不可为 null");
        keyFields = List.copyOf(Objects.requireNonNull(keyFields, "keyFields 不可为 null"));
        retryableOn = Set.copyOf(Objects.requireNonNull(retryableOn, "retryableOn 不可为 null"));
        if (position < 1) {
            throw new IllegalArgumentException("RG_NODE_REJECT_POSITION: 位序须 >=1，实=" + position);
        }
        if (title.isBlank() || mechanism.isBlank() || note == null || note.isBlank()) {
            throw new IllegalArgumentException("RG_NODE_REJECT_BLANK: 题名／机制／口径不可为空，节点=" + node);
        }
        if (!authority.contains("#")) {
            throw new IllegalArgumentException("RG_NODE_REJECT_AUTHORITY_FORM: 须 ClassName#method，实="
                    + authority);
        }
        if (!recoveryEntry.isEmpty() && !recoveryEntry.contains("#")) {
            throw new IllegalArgumentException("RG_NODE_REJECT_ENTRY_FORM: 恢复入口须 ClassName#method，实="
                    + recoveryEntry);
        }
        if (!dbGuard.isEmpty() && !dbGuard.matches("^uk_[A-Za-z0-9_]+$")) {
            throw new IllegalArgumentException("RG_NODE_REJECT_GUARD_FORM: 库面兜底须为 uk_* 索引名，实="
                    + dbGuard);
        }
        if (replaySafe && keyFields.isEmpty() && !dbGuard.isEmpty()) {
            throw new IllegalArgumentException("RG_NODE_REJECT_GUARD_WITHOUT_KEY: 声明无键却给了库面唯一键，节点="
                    + node);
        }
        if (!replaySafe && !retryableOn.isEmpty()) {
            throw new IllegalArgumentException("RG_NODE_REJECT_RETRY_ON_UNSAFE: 不可重放节点不得声明自动重试，节点="
                    + node);
        }
    }

    /** 是否有写侧（本代派生口径：不可重放 或 声明了键字段）。 */
    public boolean writeSide() {
        return !replaySafe || !keyFields.isEmpty();
    }

    /** 是否声明了自动重试面。 */
    public boolean autoRetryable() {
        return !retryableOn.isEmpty();
    }

    /** 行机读码（进报告与断言，禁文本原文）。 */
    public String machineCode() {
        return node.code() + "|" + position + "|" + (replaySafe ? "SAFE" : "UNSAFE")
                + "|" + keyFields.size() + "|" + retryableOn.size()
                + "|" + (recoveryEntry.isEmpty() ? "-" : recoveryEntry)
                + "|" + (dbGuard.isEmpty() ? "-" : dbGuard);
    }
}
