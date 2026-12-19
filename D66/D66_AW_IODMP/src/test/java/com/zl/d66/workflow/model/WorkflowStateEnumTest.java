package com.zl.d66.workflow.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代次归属：新增测试类（任务书 §5.2 WF-3 族／S102–S104；判据＝§15-14「状态枚举为既有枚举的封闭映射，
 * 零新增判定口径」）。
 *
 * <p><b>为什么单独一件</b>：交付物③是"状态枚举<b>草案</b>"，它的价值全在
 * 「每枚新值都指向一个既有权威常量」。若这条断言不成立，新枚举就是第二套口径——
 * 那正是任务书 §13 死路 3 禁止的事。因此本族用<b>反射</b>核验权威枚举真实存在且枚数闭合，
 * 而不是照抄注释。</p>
 *
 * <p><b>不硬编权威枚数</b>：权威枚数由 {@code values().length} 现取，本代基线值只在断言文案里
 * 出现（18＝7＋7＋4），既有枚举增值时本族会红，属预期（提示重新映射，而非静默漏枚）。</p>
 */
@DisplayName("WF-3b｜三枚状态枚举的封闭映射与权威同源（S102–S104，3 例）")
class WorkflowStateEnumTest {

    @Test
    @DisplayName("S102 WorkflowStage：18 枚＝RagStatus 7＋ToolStatus 7＋TicketDraftStatus 4 全射，权威常量逐枚可反射命中")
    void stagesAreClosedSurjection() throws ClassNotFoundException {
        WorkflowStage[] vs = WorkflowStage.values();
        assertEquals(18, vs.length, "统计口径：WorkflowStage.values().length");
        assertEquals(3, WorkflowStage.AUTHORITY_TYPES.size(), "只许三个权威枚举源，禁第四权威");

        Set<String> types = new TreeSet<>();
        List<String> pairs = new ArrayList<>();
        for (WorkflowStage s : vs) {
            assertEquals(s.name(), s.code(), "机器码必须即枚举名（零第二套码值）");
            types.add(s.authorityType());
            assertTrue(WorkflowStage.AUTHORITY_TYPES.contains(s.authorityType()),
                    "越界权威：" + s.authorityType());
            Class<?> c = Class.forName(s.authorityType());
            assertTrue(c.isEnum(), s.authorityType() + " 不是枚举");
            Object hit = enumConstant(c, s.authorityConstant());
            assertTrue(hit != null, s + " 的权威常量不存在：" + s.authorityConstant());
            pairs.add(s.authorityType() + "#" + s.authorityConstant());
        }
        assertEquals(WorkflowStage.AUTHORITY_TYPES, types, "三源必须全部被使用（缺源即映射未闭合）");
        assertEquals(18, new LinkedHashSet<>(pairs).size(), "新值→权威常量必须单射（两枚新值指同一权威＝口径撞车）");

        // 全射核验：每个权威枚举的每一枚都被某条 WorkflowStage 覆盖
        assertSurjectionTo("com.zl.d66.rag.model.RagStatus", 7);
        assertSurjectionTo("com.zl.d66.tool.ToolStatus", 7);
        assertSurjectionTo("com.zl.d66.tool.draft.TicketDraftStatus", 4);

        // 终态口径必须在册（EXPIRED 为视图终值，ANSWERED／PENDING_APPROVAL 非终态）
        assertTrue(WorkflowStage.EXPIRED.terminal());
        assertTrue(WorkflowStage.APPROVED.terminal() && WorkflowStage.REJECTED.terminal());
        assertFalse(WorkflowStage.ANSWERED.terminal());
        assertFalse(WorkflowStage.PENDING_APPROVAL.terminal());
    }

    @Test
    @DisplayName("S103 WorkflowVerdict：6 枚单射映射三源，且零模型调用集恰为 CLARIFY／REFUSE／CONFLICT／DENIED")
    void verdictsAreClosedAndZeroCallSetIsExact() throws ClassNotFoundException {
        WorkflowVerdict[] vs = WorkflowVerdict.values();
        assertEquals(6, vs.length, "统计口径：WorkflowVerdict.values().length");
        assertEquals(3, WorkflowVerdict.AUTHORITY_TYPES.size());

        Set<String> hits = new TreeSet<>();
        Set<WorkflowVerdict> zeroCall = new TreeSet<>();
        for (WorkflowVerdict v : vs) {
            assertEquals(v.name(), v.code());
            assertTrue(WorkflowVerdict.AUTHORITY_TYPES.contains(v.authorityType()),
                    "越界权威：" + v.authorityType());
            Object c = enumConstant(Class.forName(v.authorityType()), v.authorityConstant());
            assertTrue(c != null, v + " 的权威常量不存在");
            assertTrue(hits.add(v.authorityType() + "#" + v.authorityConstant()),
                    "两枚裁决指向同一权威常量（单射破坏）");
            if (v.requiresZeroModelCall()) {
                zeroCall.add(v);
            }
        }
        assertEquals(Set.of(WorkflowVerdict.CLARIFY, WorkflowVerdict.REFUSE,
                        WorkflowVerdict.CONFLICT, WorkflowVerdict.DENIED),
                zeroCall, "零模型调用集必须与 RagOrchestrator 在册可核验支一致");
        assertFalse(WorkflowVerdict.ANSWER.requiresZeroModelCall());
        assertFalse(WorkflowVerdict.DEFER_TO_HUMAN.requiresZeroModelCall());
    }

    @Test
    @DisplayName("S104 WorkflowFailureCode：18 枚 seq 连续，code() 与权威码逐字相同，四源全用（D66 DEC-05 乙 扩两枚）")
    void failureCodesAreClosedAndLiterallyMatchAuthorities() throws ClassNotFoundException {
        WorkflowFailureCode[] vs = WorkflowFailureCode.values();
        assertEquals(18, vs.length, "统计口径：WorkflowFailureCode.values().length（D64 在册 16 ＋ D66 新增 2）");
        assertEquals(4, WorkflowFailureCode.AUTHORITY_TYPES.size(),
                "三源 ＋ DEC-05 乙 授权放行的第四源（MainlineReasonCode），禁第五源");

        Set<String> types = new TreeSet<>();
        TreeMap<Integer, String> seqs = new TreeMap<>();
        for (WorkflowFailureCode c : vs) {
            assertEquals(c.name(), c.code(), "码值必须与枚举名逐字相同（不产生第二套码）");
            types.add(c.authorityType());
            assertTrue(WorkflowFailureCode.AUTHORITY_TYPES.contains(c.authorityType()),
                    "越界权威：" + c.authorityType());
            Class<?> ac = Class.forName(c.authorityType());
            Object hit = enumConstant(ac, c.authorityConstant());
            assertTrue(hit != null, c + " 的权威码不存在：" + c.authorityConstant());
            assertEquals(c.authorityConstant(), c.code(), "指向的权威码与自述码值不同字");
            seqs.put(c.seq(), c.name());
        }
        for (int i = 1; i <= 18; i++) {
            assertTrue(seqs.containsKey(i), "seq 空洞：" + i);
        }
        assertEquals(18, seqs.lastKey().intValue());
        assertEquals(WorkflowFailureCode.AUTHORITY_TYPES, types, "四源必须全部被使用（缺源即映射未闭合）");

        // 四源枚数在册基线（ToolReasonCode 12／RagReasonCode 10／ResultCode 23／MainlineReasonCode 2），本枚举取其子集
        assertEquals(12, enumCount("com.zl.d66.tool.ToolReasonCode"));
        assertEquals(10, enumCount("com.zl.d66.rag.model.RagReasonCode"));
        assertEquals(23, enumCount("com.zl.d66.common.ResultCode"));
        assertEquals(2, enumCount("com.zl.d66.workflow.model.MainlineReasonCode"),
                "DEC-05 乙 最小 authority 恰 2 枚，出现第 3 枚即越出授权范围");
        long fromTool = 0;
        long fromRag = 0;
        long fromResult = 0;
        long fromMainline = 0;
        for (WorkflowFailureCode c : vs) {
            switch (c.authorityType()) {
                case "com.zl.d66.tool.ToolReasonCode" -> fromTool++;
                case "com.zl.d66.rag.model.RagReasonCode" -> fromRag++;
                case "com.zl.d66.common.ResultCode" -> fromResult++;
                case "com.zl.d66.workflow.model.MainlineReasonCode" -> fromMainline++;
                default -> throw new IllegalStateException("未预期的权威：" + c.authorityType());
            }
        }
        assertEquals(8L, fromTool, "工具面 8 枚（拒绝四码＋入参＋副作用＋超时＋上游）");
        assertEquals(4L, fromRag, "证据面 4 枚");
        assertEquals(4L, fromResult, "审批面 4 枚");
        assertEquals(2L, fromMainline, "主链面 2 枚（D66 DEC-05 乙：INTENT_CLASSIFY_FAILED／MODEL_TIMEOUT）");
    }

    /** 权威枚举的每一枚是否都被本枚举覆盖（全射），并核对其在册枚数。 */
    private static void assertSurjectionTo(String authorityType, int expectedCount)
            throws ClassNotFoundException {
        Class<?> c = Class.forName(authorityType);
        Object[] consts = c.getEnumConstants();
        assertEquals(expectedCount, consts.length, authorityType + " 在册枚数变化");
        Set<String> covered = new TreeSet<>();
        for (WorkflowStage s : WorkflowStage.values()) {
            if (s.authorityType().equals(authorityType)) {
                covered.add(s.authorityConstant());
            }
        }
        Set<String> all = new TreeSet<>();
        for (Object o : consts) {
            all.add(((Enum<?>) o).name());
        }
        assertEquals(all, covered, authorityType + " 未被全射覆盖（差集＝" + diff(all, covered) + "）");
    }

    private static Set<String> diff(Set<String> a, Set<String> b) {
        Set<String> d = new TreeSet<>(a);
        d.removeAll(b);
        return d;
    }

    private static int enumCount(String fqn) throws ClassNotFoundException {
        return Class.forName(fqn).getEnumConstants().length;
    }

    private static Object enumConstant(Class<?> type, String name) {
        Object[] consts = type.getEnumConstants();
        if (consts == null) {
            return null;
        }
        for (Object o : consts) {
            if (((Enum<?>) o).name().equals(name)) {
                return o;
            }
        }
        return null;
    }
}
