package com.zl.d72.workflow.regress;

import com.zl.d72.workflow.contract.WorkflowNodeContract;
import com.zl.d72.workflow.contract.WorkflowContracts;
import com.zl.d72.workflow.model.WorkflowNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RC 族｜可恢复节点目录对账（交付物①的表格面）。
 *
 * <p><b>与 RS 族的分工</b>：RS 只问形制（宽度、词汇、零 DDL），本族逐枚问内容——
 * 目录七轴是否真等于 {@code WorkflowContracts} 的现读值、恢复入口是否真能在册类上
 * 反射定位、不可重放节点是否真被列进「禁就地重试」面。
 * 之所以要独立复算一遍：{@code RecoverableNodeCatalog#assertConsistent} 与
 * {@code WorkflowContracts} 之间若共用同一份错误副本，自证会假绿；
 * 本族从契约侧独立取值，两侧都断言（项目规则：正负向同等重要）。</p>
 */
@DisplayName("RC 族｜可恢复节点目录对账")
class RecoverableCatalogRegressionTest {

    /** 契约全 8 枚必须逐枚在册（AC-1）。 */
    @Test
    @DisplayName("RC-1 目录覆盖 WorkflowNode 全枚，且行数三方同值")
    void catalogCoversEveryNode() {
        List<RecoverableNodeEntry> rows = RecoverableNodeCatalog.entries();
        assertEquals(WorkflowNode.values().length, rows.size(),
                "统计口径：目录行数 vs 节点枚数（AC-1 覆盖全枚）");
        assertEquals(WorkflowContracts.size(), rows.size(),
                "统计口径：目录行数 vs 契约行数（现读，禁引用旧数字）");
        List<String> missing = new ArrayList<>();
        for (WorkflowNode n : WorkflowNode.values()) {
            if (rows.stream().noneMatch(e -> e.node() == n)) {
                missing.add(n.name());
            }
        }
        assertEquals(List.of(), missing, "缺登记的节点（非空即 AC-1 未达）");
    }

    /** 七轴逐枚与契约现读值全等（本包零复刻纪律的可执行形态）。 */
    @Test
    @DisplayName("RC-2 逐节点七轴全等契约现读值")
    void everyAxisIsReadFromContract() {
        List<String> drifted = new ArrayList<>();
        for (RecoverableNodeEntry e : RecoverableNodeCatalog.entries()) {
            WorkflowNodeContract c = WorkflowContracts.of(e.node());
            WorkflowNodeContract.Repeatability r = c.repeatability();
            if (e.position() != c.node().position()) {
                drifted.add(e.node() + ":position");
            }
            if (!e.title().equals(c.title())) {
                drifted.add(e.node() + ":title");
            }
            if (e.replaySafe() != r.replaySafe()) {
                drifted.add(e.node() + ":replaySafe");
            }
            if (!e.keyFields().equals(r.idempotencyKeyFields())) {
                drifted.add(e.node() + ":keyFields");
            }
            if (!e.retryableOn().equals(r.retryableOn())) {
                drifted.add(e.node() + ":retryableOn");
            }
            if (!e.mechanism().equals(r.mechanism())) {
                drifted.add(e.node() + ":mechanism");
            }
            if (!e.authority().equals(c.authority())) {
                drifted.add(e.node() + ":authority");
            }
        }
        assertEquals(List.of(), drifted, "目录与契约不一致的轴（本目录必须现读契约）");
    }

    /** 恢复入口必须能在册类上反射定位——锚点消失即判红。 */
    @Test
    @DisplayName("RC-3 恢复入口类与方法在真类面上可定位")
    void recoveryEntriesResolveAgainstRealClasses() {
        List<String> lost = new ArrayList<>();
        for (RecoverableNodeEntry e : RecoverableNodeCatalog.entries()) {
            String entry = e.recoveryEntry();
            int hash = entry.indexOf('#');
            if (hash <= 0 || hash == entry.length() - 1) {
                lost.add(e.node() + ":形制非法:" + entry);
                continue;
            }
            String fqcn = entry.substring(0, hash);
            String method = entry.substring(hash + 1);
            try {
                Class<?> type = Class.forName(fqcn);
                boolean found = false;
                for (Method m : type.getMethods()) {
                    found |= m.getName().equals(method);
                }
                if (!found) {
                    for (Method m : type.getDeclaredMethods()) {
                        found |= m.getName().equals(method);
                    }
                }
                if (!found) {
                    lost.add(e.node() + ":" + fqcn + " 上无方法 " + method);
                }
            } catch (ClassNotFoundException ex) {
                lost.add(e.node() + ":" + fqcn + " 类不存在");
            }
        }
        assertEquals(List.of(), lost, "恢复入口锚点失配（在册件改名或删法即本判据的作用对象）");
    }

    /** 不可重放节点必须被列出，且不得声明自动重试（与契约同向，防目录放宽）。 */
    @Test
    @DisplayName("RC-4 不可重放面与自动重试面互斥且非空")
    void unsafeAndRetryFacesAreExclusive() {
        List<WorkflowNode> unsafe = RecoverableNodeCatalog.replayUnsafeNodes();
        List<WorkflowNode> retry = RecoverableNodeCatalog.autoRetryNodes();
        assertFalse(unsafe.isEmpty(), "本链确有写侧节点，空集即登记失真");
        assertFalse(retry.isEmpty(), "本链确有可自动重试节点，空集即登记失真");
        List<String> both = new ArrayList<>();
        for (WorkflowNode n : unsafe) {
            if (retry.contains(n)) {
                both.add(n.name());
            }
        }
        assertEquals(List.of(), both, "不可重放节点不得同时声明自动重试（契约闸同判据）");
        assertTrue(unsafe.contains(WorkflowNode.CONTEXT_LOAD) && unsafe.contains(WorkflowNode.AUDIT),
                "在册契约把 CONTEXT_LOAD 与 AUDIT 判为不可重放（D68 登记口径），目录须一致");
    }

    /** 库面兜底：写侧节点必须有兜底名，纯读节点必须写空。 */
    @Test
    @DisplayName("RC-5 兜底轴与写侧轴同向")
    void dbGuardFollowsWriteSide() {
        List<String> wrong = new ArrayList<>();
        for (RecoverableNodeEntry e : RecoverableNodeCatalog.entries()) {
            boolean hasGuard = !RecoverableNodeEntry.NO_GUARD.equals(e.dbGuard());
            if (hasGuard != e.writeSide()) {
                wrong.add(e.node() + ":写侧=" + e.writeSide() + " 兜底=" + e.dbGuard());
            }
        }
        assertEquals(List.of(), wrong, "库面兜底须与写侧派生口径同值（本代派生：不可重放 或 声明键字段）");
        Set<String> guards = RecoverableNodeCatalog.dbGuards();
        assertEquals(4, guards.size(), "统计口径：目录去重后库面兜底枚数");
    }

    /** 机读码两次装配全等（＝新进程看到同一张恢复面）。 */
    @Test
    @DisplayName("RC-6 machineCodes 与 markdownRows 两次调用逐字同值")
    void renderingIsDeterministic() {
        assertEquals(RecoverableNodeCatalog.machineCodes(), RecoverableNodeCatalog.machineCodes(),
                "机读码串须逐元素同值");
        assertEquals(RecoverableNodeCatalog.markdownRows(), RecoverableNodeCatalog.markdownRows(),
                "表格行须逐字同值（证据件由本方法现算，禁手抄）");
        assertEquals(RecoverableNodeCatalog.size(), RecoverableNodeCatalog.markdownRows().size(),
                "统计口径：表格行数 vs 目录行数");
        for (String row : RecoverableNodeCatalog.markdownRows()) {
            assertTrue(row.startsWith("| N"), "表格行须以节点位序开头：" + row);
        }
    }
}
