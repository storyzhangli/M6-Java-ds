package com.zl.d68.workflow.failure;

import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowStage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FS 族｜失败源分区的闭合性（当日交付物①「节点契约」的第一条可证伪判据）。
 *
 * <p><b>本类钉的是「分区」而不是「行为」</b>：需求把失败切成四类，而 {@code WorkflowFailureCode}
 * 的 18 枚按对外权威来源分组。两套分组之间必须存在一个<b>无重叠、无遗漏</b>的映射，
 * 否则恢复策略会看不见某枚码（漏认领）或对同一枚码给出两种处置（重叠认领）。
 * 这两件事都只在「装配期自证＋本类穷举」下才能提前暴露——真出故障时才是最需要它们的时刻。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@DisplayName("FS 族｜FailureSource 四源分区闭合（18 枚码无重叠全覆盖）")
class FailureSourceMappingTest {

    /** 在册码数（引用现扫值而非手填常量，扩枚即在此显形）。 */
    private static final int CODE_WIDTH = WorkflowFailureCode.values().length;

    @Test
    @DisplayName("FS-01 失败源枚数恰为 4（需求的四个场景，禁第五源）")
    void widthIsFour() {
        assertEquals(FailureSource.WIDTH, FailureSource.values().length,
                "实扫枚数=" + FailureSource.values().length);
        assertEquals(CODE_WIDTH, FailureSource.CODE_PARTITION_TOTAL,
                "分区总额必须等于在册失败码枚数（现算，非手填 18）");
    }

    @Test
    @DisplayName("FS-02 seq 轴 1..4 连续且与声明序一致")
    void seqIsContiguousInDeclarationOrder() {
        int index = 0;
        for (FailureSource source : FailureSource.values()) {
            index++;
            assertEquals(index, source.seq(), source + " 的 seq 必须等于声明序");
        }
        assertEquals(1, FailureSource.EVIDENCE_EMPTY.seq());
        assertEquals(4, FailureSource.BUSINESS_CONFLICT.seq());
    }

    @Test
    @DisplayName("FS-03 四源的码集两两不相交（重叠即两处处置冲突）")
    void partitionsArePairwiseDisjoint() {
        List<String> overlaps = new ArrayList<>();
        FailureSource[] sources = FailureSource.values();
        for (int i = 0; i < sources.length; i++) {
            for (int j = i + 1; j < sources.length; j++) {
                Set<WorkflowFailureCode> both = EnumSet.copyOf(sources[i].codes());
                both.retainAll(sources[j].codes());
                if (!both.isEmpty()) {
                    overlaps.add(sources[i] + "∩" + sources[j] + "=" + both);
                }
            }
        }
        assertEquals(List.of(), overlaps, "码轴不得跨源共享，阶段轴才允许共享");
    }

    @Test
    @DisplayName("FS-04 四源并集恰等于在册 18 枚（无漏认领）")
    void unionCoversEveryCode() {
        Set<WorkflowFailureCode> union = new LinkedHashSet<>();
        for (FailureSource source : FailureSource.values()) {
            union.addAll(source.codes());
        }
        assertEquals(CODE_WIDTH, union.size(), "并集枚数（去重后）必须等于在册码枚数，实=" + union.size());
        assertEquals(EnumSet.allOf(WorkflowFailureCode.class), union);
    }

    @Test
    @DisplayName("FS-05 assertPartitioned 装配期自证不抛（本代唯一自证入口）")
    void selfProofDoesNotThrow() {
        FailureSource.assertPartitioned();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @EnumSource(WorkflowFailureCode.class)
    @DisplayName("FS-06 逐枚反查：每枚码恰属一个源，且 authorityType 属在册四源闭集")
    void everyCodeMapsToExactlyOneSourceWithinRegisteredAuthority(WorkflowFailureCode code) {
        FailureSource source = FailureSource.of(code);
        assertTrue(source.codes().contains(code), code + " 反查得到的源未认领它");
        assertTrue(WorkflowFailureCode.AUTHORITY_TYPES.contains(code.authorityType()),
                code + " 的权威指向不在在册闭集内：" + code.authorityType());
        long owners = 0;
        for (FailureSource candidate : FailureSource.values()) {
            if (candidate.codes().contains(code)) {
                owners++;
            }
        }
        assertEquals(1, owners, code + " 的认领源必须恰为一枚");
    }

    @Test
    @DisplayName("FS-07 每源声明的阶段态全部是终止态（在册 18 阶段中的终止子集）")
    void declaredStagesAreTerminal() {
        int terminalCount = 0;
        for (WorkflowStage stage : WorkflowStage.values()) {
            if (stage.terminal()) {
                terminalCount++;
            }
        }
        for (FailureSource source : FailureSource.values()) {
            assertFalse(source.stages().isEmpty(), source + " 必须声明可观测阶段");
            for (WorkflowStage stage : source.stages()) {
                assertTrue(stage.terminal(), source + " 认领了非终止阶段 " + stage
                        + "（在册终止态共 " + terminalCount + " 枚）");
            }
        }
        assertTrue(terminalCount > 0, "阶段轴现扫必须有终止态，实=" + terminalCount);
    }

    @Test
    @DisplayName("FS-08 无失败码不构成失败源（fail-closed，禁 null 兜底成第二口径）")
    void nullCodeHasNoSource() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> FailureSource.of(null));
        assertTrue(ex.getMessage().startsWith("WF_SOURCE_REJECT_NULL"), "机读前缀必须在异常首，实="
                + ex.getMessage());
    }

    @Test
    @DisplayName("FS-09 四族码数与在册来源分布互证（工具面 7／证据空 3／模型产出 3／业务冲突 5）")
    void perSourceCountsMatchAuthorityFamilies() {
        Map<FailureSource, Integer> expected = Map.of(
                FailureSource.EVIDENCE_EMPTY, 3,
                FailureSource.TOOL_FAILURE, 7,
                FailureSource.MODEL_TIMEOUT, 3,
                FailureSource.BUSINESS_CONFLICT, 5);
        int total = 0;
        for (Map.Entry<FailureSource, Integer> e : expected.entrySet()) {
            assertEquals(e.getValue(), e.getKey().codes().size(), e.getKey() + " 的认领枚数漂移");
            total += e.getKey().codes().size();
        }
        assertEquals(CODE_WIDTH, total, "四族枚数合计必须回到在册码数（现算口径，禁与 §1.6 历史数字互推）");
    }

    @Test
    @DisplayName("FS-10 检索为空与业务冲突两族永不映射到在册失败种类（结构性不重驱的依据）")
    void nonTransientFamiliesStayOutsideTransientKindTable() {
        Set<WorkflowFailureCode> mapped = new LinkedHashSet<>();
        for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
            if (RecoveryPolicy.kindOf(code).isPresent()) {
                mapped.add(code);
            }
        }
        // 可映射的瞬态码只允许出现在 TOOL_FAILURE 与 MODEL_TIMEOUT 两族内
        for (WorkflowFailureCode code : mapped) {
            FailureSource source = FailureSource.of(code);
            assertTrue(source == FailureSource.TOOL_FAILURE || source == FailureSource.MODEL_TIMEOUT,
                    code + " 属 " + source + " 却被认成瞬态码（空检索与业务冲突不得进入重驱判定）");
        }
        assertEquals(RecoveryPolicy.mappedCodeCount(), mapped.size(),
                "映射表声明枚数与现算枚数必须同值，实=" + mapped.size());
    }
}
