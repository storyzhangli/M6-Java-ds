package com.zl.d64.workflow.contract;

import com.zl.d64.tool.ToolFailureKind;
import com.zl.d64.workflow.model.WorkflowFailureCode;
import com.zl.d64.workflow.model.WorkflowNode;
import com.zl.d64.workflow.model.WorkflowStage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代次归属：新增测试类（任务书 §5.2 WF-2 族／S84–S92；判据＝§15-12「节点四要素齐备且判定权威单点」）。
 *
 * <p><b>本族证什么</b>：契约表是交付物②的机读源。它必须①与节点枚举同枚数同集合；
 * ②每行四要素（输入／输出／合法阶段／失败集）齐备且全部落在封闭枚举内；
 * ③判定权威位点写成 {@code ClassName#method} 且 8 枚互不相同（这是「不在工作流里另写一套工单／知识逻辑」
 * 的可核验形式——同一位点被两个节点声明即为第二口径）；
 * ④写侧节点的可重复性必须与写侧事实一致（既写、又无键、还宣称可重放＝缺陷）。</p>
 *
 * <p><b>负向臂</b>：{@link WorkflowNodeContract} 的构造期校验必须真的拒（S91），
 * 否则四要素会退化成"可空字段"。</p>
 */
@DisplayName("D64 WF-2｜节点契约表四要素与权威单点（S84–S92，9 例）")
class WorkflowContractsTest {

    /** S89 用：在册失败码全集（16 枚，与交付物③同口径）。 */
    private static final Set<WorkflowFailureCode> ALL_CODES =
            EnumSet.allOf(WorkflowFailureCode.class);

    @Test
    @DisplayName("S84 size()＝all()＝of()＝8，且 all() 按位次严格升序")
    void tableIsCompleteAndOrdered() {
        assertEquals(WorkflowNode.values().length, WorkflowContracts.size());
        assertEquals(8, WorkflowContracts.size(), "统计口径：在册节点枚数基线＝8（DEC-02 乙）");
        List<WorkflowNodeContract> all = WorkflowContracts.all();
        assertEquals(8, all.size());
        List<Integer> positions = new ArrayList<>();
        for (WorkflowNodeContract c : all) {
            positions.add(c.node().position());
            assertEquals(c, WorkflowContracts.of(c.node()), "of() 与 all() 必须同实例（单源）");
        }
        assertEquals(Arrays.asList(1, 2, 3, 4, 5, 6, 7, 8), positions);
    }

    @Test
    @DisplayName("S85 每行 node/title 齐备，标题含中文语义且无重复")
    void titlesArePresentAndUnique() {
        Set<String> titles = new TreeSet<>();
        for (WorkflowNodeContract c : WorkflowContracts.all()) {
            assertFalse(c.title() == null || c.title().isBlank(), c.node() + " 标题空");
            assertTrue(titles.add(c.title()), "标题重复：" + c.title());
        }
        assertEquals(8, titles.size());
    }

    @Test
    @DisplayName("S86 判定权威位点形制＝ClassName#method，8 枚互不相同（零第二逻辑的形式证明）")
    void authoritiesAreDistinctAnchors() {
        Set<String> anchors = new TreeSet<>();
        for (WorkflowNodeContract c : WorkflowContracts.all()) {
            String a = c.authority();
            assertTrue(a.contains("#"), "权威位点须含 # ：" + a);
            assertFalse(a.contains("或"), "权威位点须单点，禁并列两个来源：" + a);
            assertTrue(Character.isUpperCase(a.charAt(0)), "权威位点须以类名起首：" + a);
            assertTrue(anchors.add(a), "同一权威被两个节点声明（第二口径）：" + a);
        }
        assertEquals(8, anchors.size());
    }

    @Test
    @DisplayName("S87 输入类型集非空、输入字段名齐备、输出类型非空")
    void fourElementsArePresent() {
        for (WorkflowNodeContract c : WorkflowContracts.all()) {
            assertFalse(c.inputTypes().isEmpty(), c.node() + " 无输入类型声明");
            assertFalse(c.inputFields().isEmpty(), c.node() + " 无输入字段声明");
            for (String f : c.inputFields()) {
                assertFalse(f.isBlank(), c.node() + " 含空白字段名");
                assertFalse(f.contains(","), "字段名须逐枚声明，禁逗号串：" + f);
            }
            for (Class<?> t : c.inputTypes()) {
                assertTrue(t != null, c.node() + " 输入类型含 null");
            }
            // 输出类型必须是编译期引用（禁 Class.forName 与字符串类名）：Object.class 视作未定型
            assertFalse(Object.class.equals(c.outputType()),
                    c.node() + " 输出类型退化成了 Object");
        }
    }

    @Test
    @DisplayName("S88 合法阶段集非空且全落在 WorkflowStage 封闭集内")
    void stagesAreClosed() {
        for (WorkflowNodeContract c : WorkflowContracts.all()) {
            assertFalse(c.legalStages().isEmpty(), c.node() + " 未声明合法阶段");
            assertTrue(EnumSet.allOf(WorkflowStage.class).containsAll(c.legalStages()),
                    c.node() + " 出现集外阶段");
            assertEquals(c.legalStages().size(), new HashSet<>(c.legalStages()).size());
        }
    }

    @Test
    @DisplayName("S89 失败集全落在 WorkflowFailureCode 封闭集内；AUDIT 必含 APPROVAL_AUDIT_UNAVAILABLE")
    void failureSetsAreClosedAndAuditFailsClosed() {
        assertEquals(16, ALL_CODES.size(), "统计口径：在册失败码 16 枚（交付物③）");
        for (WorkflowNodeContract c : WorkflowContracts.all()) {
            assertTrue(ALL_CODES.containsAll(c.failureCodes()), c.node() + " 出现集外失败码");
            assertTrue(c.canFail(), c.node() + " 未声明失败集（fail-open 形制，禁）");
        }
        WorkflowNodeContract audit = WorkflowContracts.of(WorkflowNode.AUDIT);
        assertTrue(audit.allows(WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE),
                "审计节点必须能上报入账失败并使整链失败（fail-closed）");
        assertEquals(1, audit.failureCodes().size(), "审计节点只许一条失败码，多即口径漂移");
    }

    @Test
    @DisplayName("S90 写侧节点的可重复性形制：无键者必须写明不可重放理由；有键者键名齐备")
    void writeSideRepeatabilityIsHonest() {
        List<WorkflowNode> noKeyButUnsafe = new ArrayList<>();
        for (WorkflowNodeContract c : WorkflowContracts.all()) {
            WorkflowNodeContract.Repeatability r = c.repeatability();
            assertFalse(r.mechanism().isBlank(), c.node() + " 机制说明空");
            for (ToolFailureKind k : r.retryableOn()) {
                assertTrue(r.replaySafe(), c.node() + " 声明了自动重试却标 replaySafe=false");
            }
            if (!r.replaySafe()) {
                boolean hasKey = !r.idempotencyKeyFields().isEmpty();
                if (!hasKey) {
                    noKeyButUnsafe.add(c.node());
                    assertTrue(r.mechanism().contains("重") || r.mechanism().contains("禁"),
                            c.node() + " 既不可重放又无键，机制串必须说明后果");
                }
            }
        }
        // 实测在册值：CONTEXT_LOAD 与 AUDIT 为「不可重放且无键」，其余写侧走在册幂等键
        assertEquals(List.of(WorkflowNode.CONTEXT_LOAD, WorkflowNode.AUDIT), noKeyButUnsafe,
                "不可重放且无键的节点集必须恰为这两个写侧点，多即口径变化");
        assertTrue(WorkflowContracts.of(WorkflowNode.EMIT).repeatability()
                .idempotencyKeyFields().contains("draftId"));
        assertTrue(WorkflowContracts.of(WorkflowNode.APPROVAL).repeatability()
                .idempotencyKeyFields().containsAll(
                        List.of("tenantId", "draftId", "idempotencyKey")));
    }

    @Test
    @DisplayName("S91 构造期校验真会拒（标题空／权威无形制／输入空／阶段空／机制空／键 null）")
    void constructorRejectsMalformedContract() {
        WorkflowNode node = WorkflowNode.AUTHZ;
        WorkflowNodeContract.Repeatability okRepeat =
                new WorkflowNodeContract.Repeatability(true, List.of(), Set.of(), "只读");
        Set<WorkflowStage> okStages = Set.of(WorkflowStage.TOOL_OK);

        assertThrows(IllegalArgumentException.class, () -> new WorkflowNodeContract(node, " ",
                "A#b", List.of(String.class), List.of("x"), String.class, okStages,
                Set.of(), okRepeat), "WF_CONTRACT_TITLE_BLANK");
        assertThrows(IllegalArgumentException.class, () -> new WorkflowNodeContract(node, "标题",
                "没有井号", List.of(String.class), List.of("x"), String.class, okStages,
                Set.of(), okRepeat), "WF_CONTRACT_AUTHORITY_FORM");
        assertThrows(IllegalArgumentException.class, () -> new WorkflowNodeContract(node, "标题",
                "A#b", List.of(), List.of("x"), String.class, okStages, Set.of(), okRepeat),
                "WF_CONTRACT_INPUT_EMPTY");
        assertThrows(IllegalArgumentException.class, () -> new WorkflowNodeContract(node, "标题",
                "A#b", List.of(String.class), List.of("x"), String.class, Set.of(),
                Set.of(), okRepeat), "WF_CONTRACT_STAGE_EMPTY");
        assertThrows(IllegalArgumentException.class,
                () -> new WorkflowNodeContract.Repeatability(true, List.of(), Set.of(), " "),
                "WF_CONTRACT_MECHANISM_BLANK");
        assertThrows(NullPointerException.class,
                () -> new WorkflowNodeContract.Repeatability(true, null, Set.of(), "只读"),
                "键集为 null 必须拒（纯读请传空列表）");
    }

    @Test
    @DisplayName("S92 allows() 正负向：集内真、集外假且 null 即抛（禁把集外当放行）")
    void allowsIsDecisive() {
        WorkflowNodeContract authz = WorkflowContracts.of(WorkflowNode.AUTHZ);
        assertTrue(authz.allows(WorkflowStage.TOOL_OK));
        assertFalse(authz.allows(WorkflowStage.EXPIRED), "鉴权节点不得声明审批终态");
        assertTrue(authz.allows(WorkflowFailureCode.TOOL_DENIED_ROLE));
        assertFalse(authz.allows(WorkflowFailureCode.APPROVAL_TICKET_EXPIRED));
        assertThrows(NullPointerException.class, () -> authz.allows((WorkflowStage) null));
        assertThrows(NullPointerException.class, () -> authz.allows((WorkflowFailureCode) null));
    }
}
