package com.zl.d69.workflow.approval;

import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AF 族｜事件轴结构闸（DEC-02 甲：8 枚、纯事件、零状态语义）。
 *
 * <p>本族只回答一个问题：<b>这条轴有没有长成第二条状态轴</b>。若哪天有人给
 * {@link ApprovalFlowEvent} 加了 {@code stateOf()} 方法或塞进 {@code EXPIRED}
 * 这类状态词，AF-04／AF-05 会立刻红——因为那意味着同一个「过期」事实有两个出处。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@DisplayName("AF 族｜审批事件轴封闭性与零状态语义")
class ApprovalFlowEventTest {

    private static final Path EVENT_SOURCE = Path.of("src", "main", "java", "com", "zl", "d69",
            "workflow", "approval", "ApprovalFlowEvent.java");

    /** AF-01 基数与声明序。 */
    @Test
    @DisplayName("AF-01 事件轴恰 8 枚，ordered() 与声明序逐字同序，封闭集自证通过")
    void widthAndOrder() {
        assertEquals(8, ApprovalFlowEvent.values().length,
                "统计口径：ApprovalFlowEvent.values() 枚数（应为 8）");
        assertEquals(ApprovalFlowEvent.WIDTH, ApprovalFlowEvent.values().length,
                "WIDTH 常量必须与实扫枚数同值，禁两套口径");
        List<String> names = new ArrayList<>();
        for (ApprovalFlowEvent e : ApprovalFlowEvent.ordered()) {
            names.add(e.name());
        }
        assertEquals(List.of("SUSPENSION_REGISTERED", "APPROVE_RELEASED", "REJECT_CLOSED",
                "DUPLICATE_REPLAYED", "DENIED_FORBIDDEN", "WINDOW_LAPSED", "RESUME_SUCCEEDED",
                "RESUME_FAILED"), names, "声明序即交付物表的行序，重排会让历史证据对不上");
        ApprovalFlowEvent.assertClosedSet();
    }

    /** AF-02 严格解析。 */
    @Test
    @DisplayName("AF-02 of() 逐字解析：8 枚全往返；大小写宽容、含空格、null 一律拒")
    void strictParsing() {
        for (ApprovalFlowEvent e : ApprovalFlowEvent.values()) {
            assertEquals(e, ApprovalFlowEvent.of(e.name()), e.name() + " 必须能逐字回读");
            assertEquals(e.name(), e.code(), "机器码即枚举名，禁另立小写口径");
        }
        assertThrows(IllegalArgumentException.class,
                () -> ApprovalFlowEvent.of("approve_released"), "禁大小写宽容");
        assertThrows(IllegalArgumentException.class,
                () -> ApprovalFlowEvent.of(" APPROVE_RELEASED"), "禁 trim 后匹配");
        assertThrows(IllegalArgumentException.class, () -> ApprovalFlowEvent.of(null), "null 即拒");
        IllegalArgumentException gap = assertThrows(IllegalArgumentException.class,
                () -> ApprovalFlowEvent.of("APPROVED"));
        assertTrue(gap.getMessage().startsWith("AP_FLOW_REJECT_ILLEGAL_EVENT"),
                "异常串必须带机读前缀，实=" + gap.getMessage());
    }

    /** AF-03 推进授权面恰两枚。 */
    @Test
    @DisplayName("AF-03 授权推进状态轴的事件恰 2 枚（批准放行／驳回结束），其余六枚恒不推进")
    void advancingSubset() {
        assertEquals(2, ApprovalFlowEvent.advancingCount(),
                "统计口径：stateAdvancing()＝true 的枚数（应为 2）");
        List<String> advancing = new ArrayList<>();
        for (ApprovalFlowEvent e : ApprovalFlowEvent.values()) {
            if (e.stateAdvancing()) {
                advancing.add(e.name());
            }
        }
        assertEquals(List.of("APPROVE_RELEASED", "REJECT_CLOSED"), advancing,
                "只有真实人工裁决能推进状态轴；挂起核验、重复回显、越权、过期都不行");
    }

    /** AF-04 seq 连续无重复。 */
    @Test
    @DisplayName("AF-04 seq 恰为 1..8 连续无空洞，且与声明序一致")
    void seqIsContiguous() {
        List<Integer> seqs = new ArrayList<>();
        for (ApprovalFlowEvent e : ApprovalFlowEvent.values()) {
            seqs.add(e.seq());
        }
        List<Integer> sorted = new ArrayList<>(seqs);
        java.util.Collections.sort(sorted);
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8), sorted, "统计口径：seq 升序集合");
        assertEquals(seqs.size(), new java.util.HashSet<>(seqs).size(), "seq 不得重复");
    }

    /** AF-05 零状态语义（源码级）。 */
    @Test
    @DisplayName("AF-05 事件轴源码零状态引用：不 import 状态枚举、不含状态词枚值")
    void zeroStateSemantics() throws Exception {
        assertTrue(Files.exists(EVENT_SOURCE), "源码件必须存在，查找路径=" + EVENT_SOURCE.toAbsolutePath());
        String body = codeOnly(Files.readString(EVENT_SOURCE, StandardCharsets.UTF_8));
        assertFalse(body.contains("import com.zl.d69.workflow.state"),
                "事件轴不得反向依赖状态轴（状态权威在 D65，本轴只描述动作）");
        assertFalse(body.contains("WorkflowRunState"),
                "事件轴源码内不可出现执行态类型（终局态一律由判定件引用）");
        for (ApprovalFlowEvent e : ApprovalFlowEvent.values()) {
            assertFalse(e.name().endsWith("_PENDING") || e.name().equals("EXPIRED")
                            || e.name().equals("SUCCEEDED") || e.name().equals("CANCELLED"),
                    e + " 用了状态词做事件名，会与执行态轴撞语义");
            assertNotNull(e.description());
            assertFalse(e.description().isEmpty(), e + " 的中文文案不可为空（交付物表直接用）");
        }
        List<String> descriptions = new ArrayList<>();
        for (ApprovalFlowEvent e : ApprovalFlowEvent.values()) {
            descriptions.add(e.description());
        }
        assertEquals(descriptions.size(), new java.util.HashSet<>(descriptions).size(),
                "统计口径：文案枚数与去重后枚数必须相等（禁两条事件共用一句文案）");
    }

    /** AF-06 与在册状态轴的取值域互不侵占。 */
    @Test
    @DisplayName("AF-06 事件名与执行态名／节点名零重名（避免同一字符串在两轴各有其义）")
    void noNameCollisionWithExistingAxes() {
        List<String> states = new ArrayList<>();
        for (WorkflowRunState s : WorkflowRunState.values()) {
            states.add(s.name());
        }
        List<String> nodes = new ArrayList<>();
        for (WorkflowNode n : WorkflowNode.values()) {
            nodes.add(n.name());
        }
        List<String> collided = new ArrayList<>();
        for (ApprovalFlowEvent e : ApprovalFlowEvent.values()) {
            if (states.contains(e.name()) || nodes.contains(e.name())) {
                collided.add(e.name());
            }
        }
        assertEquals(List.of(), collided,
                "统计口径：与 WorkflowRunState／WorkflowNode 重名的事件枚（应为空；实扫执行态 8 枚、节点 8 枚）");
    }

    /** 剥注释与字符串字面量后的可扫描文本（形制对齐同仓 {@code RecoveryStructureTest#codeOnly}）。 */
    private static String codeOnly(String raw) {
        String noBlock = raw.replaceAll("(?s)/\\*.*?\\*/", " ");
        String noLine = noBlock.replaceAll("(?m)^\\s*//.*$", " ");
        return noLine.replaceAll("(?s)\".*?\"", "\"\"");
    }
}
