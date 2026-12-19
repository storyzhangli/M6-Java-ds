package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import com.zl.d66.workflow.model.WorkflowStage;
import com.zl.d66.workflow.model.WorkflowVerdict;
import com.zl.d66.workflow.mainline.mapper.MainlineStepMapper;
import com.zl.d66.workflow.state.WorkflowStateRecorder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-9 族：两面账的库面形状与写入闸门（DDL／PO／Mapper／端口四向一致性）。
 *
 * <p>本族不连库——连库的部分属 ML-B（{@code D66_BOOT_RUN} 门控）。这里要钉的是
 * <b>形状</b>：表列与实体列必须逐项同源，否则"代码写 14 列、库里 13 列"这种错配
 * 只会在第一次真实插入时暴露。写入闸门（五码列必须在册枚举内）是本代唯一的
 * <b>结构级</b>防线：它让"把自由文本写进码列"在应用层就失败，而不是等到看板统计
 * 出现第 19 种失败码。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-9 两面账形状与写入闸门")
class WorkflowMainlineLedgerTest {

    private static final String TABLE = "two_mainline_step";

    private static String ddl() {
        try (var in = WorkflowMainlineLedgerTest.class.getResourceAsStream(
                "/db/schema-two-mainline-step.sql")) {
            assertNotNull(in, "DDL 资源件必须在册：src/main/resources/db/schema-two-mainline-step.sql");
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /**
     * DDL 列名（按声明序）。
     *
     * <p>口径：先剥掉 {@code --} 注释行（本文件的授权说明里也出现"CREATE TABLE"字样，
     * 不剥注释会把注释段当成语句体，实测已逼出这一错判），再取
     * {@code CREATE TABLE ... (} 与闭合行之间的顶层定义行，去反引号后返回。
     * 索引与约束行（PRIMARY／UNIQUE／KEY／CONSTRAINT／FOREIGN）不计入列。</p>
     */
    private static List<String> ddlColumns() {
        String stripped = ddl().lines()
                .map(line -> line.stripLeading().startsWith("--") ? "" : line)
                .reduce("", (a, b) -> a + "\n" + b);
        int stmt = stripped.indexOf("CREATE TABLE");
        assertTrue(stmt >= 0, "DDL 必须含 CREATE TABLE 语句");
        int open = stripped.indexOf('(', stmt);
        int close = stripped.indexOf("\n)", open);
        assertTrue(open > 0 && close > open, "CREATE TABLE 括号未闭合");
        List<String> columns = new ArrayList<>();
        for (String raw : stripped.substring(open + 1, close).split("\n")) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            String head = line.split("\\s+")[0].toUpperCase(Locale.ROOT);
            if (Set.of("PRIMARY", "UNIQUE", "KEY", "INDEX", "CONSTRAINT", "FOREIGN")
                    .contains(head)) {
                continue;
            }
            columns.add(line.split("\\s+")[0].toLowerCase(Locale.ROOT).replace("`", ""));
        }
        return columns;
    }
    /** PO 字段→列名（下划线转换；口径＝实例字段，静态与合成字段排除）。 */
    private static List<String> poColumns() {
        List<String> columns = new ArrayList<>();
        for (Field field : MainlineStepPO.class.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            columns.add(toSnake(field.getName()));
        }
        return columns;
    }

    private static String toSnake(String name) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c)) {
                out.append('_').append(Character.toLowerCase(c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    @Test
    @DisplayName("ML-9-01 DDL 列集与实体列逐项同源（含声明顺序）")
    void ml9_01_ddl_and_entity_are_column_for_column() {
        List<String> ddl = ddlColumns();
        List<String> po = poColumns();
        assertEquals(14, ddl.size(), "统计口径：表列 14（DEC-06 乙 定稿形状）");
        assertEquals(po, ddl, "实体列与表列必须同名同序（顺序不同会让按位映射的批量写入错列）");
        assertEquals(ddl.size(), Set.copyOf(ddl).size(), "表列名禁重复");
        for (String required : List.of("id", "run_id", "tenant_id", "session_id", "trace_id",
                "step_seq", "node_code", "phase_code", "stage_code", "verdict_code",
                "failure_code", "input_chars", "started_at", "finished_at")) {
            assertTrue(ddl.contains(required), "缺列：" + required);
        }
    }

    @Test
    @DisplayName("ML-9-02 DDL 只有建表语义：IF NOT EXISTS、唯一键、三枚二级索引、零破坏语句")
    void ml9_02_ddl_is_create_only() {
        /* 禁词扫描只看语句体，不看授权注释：本文件头注释里就写着"零 DROP / TRUNCATE / ALTER"，
           不剥注释等于把自己的说明当成语句，必然假红。 */
        String text = ddl().lines()
                .map(line -> line.stripLeading().startsWith("--") ? "" : line)
                .reduce("", (a, b) -> a + "\n" + b);
        String upper = text.toUpperCase(Locale.ROOT);
        assertTrue(upper.contains("CREATE TABLE IF NOT EXISTS"),
                "必须可重放执行（幂等建表），禁裸 CREATE TABLE");
        assertTrue(upper.contains(TABLE.toUpperCase(Locale.ROOT)), "表名必须出现在建表语句中");
        assertFalse(upper.contains("DROP TABLE"), "DDL 禁含 DROP");
        assertFalse(upper.contains("ALTER TABLE"), "DDL 禁含 ALTER");
        assertFalse(upper.contains("DELETE FROM"), "DDL 禁含数据清理");
        assertFalse(upper.contains("TRUNCATE"), "DDL 禁含 TRUNCATE");
        assertFalse(upper.contains("FOREIGN KEY"), "本代两面账不建外键（在册口径：关联由应用层保证）");
        assertTrue(text.contains("UNIQUE KEY ") && text.contains("uk_two_mainline_step_run_seq"),
                "唯一键 (run_id, step_seq) 是重放拒收的实现位（ML-D-05 依赖它）");
        // 口径：needle 含小写标识符，必须在原文（非 upper）上计数，否则恒为 0（mvn-22 实测逼出）
        assertEquals(3, countOccurrences(text, "KEY `idx_"), "统计口径：二级索引 3 枚");
        assertTrue(upper.contains("UTF8MB4_0900_AI_CI"), "排序规则沿用本仓两态表口径");
        assertTrue(upper.contains("ENGINE = INNODB") || upper.contains("ENGINE=INNODB"));
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    @Test
    @DisplayName("ML-9-03 Mapper 零自定义 SQL，PO 注解列名与 DDL 逐列对上")
    void ml9_03_mapper_has_no_custom_sql_and_po_is_annotated() {
        assertEquals(0, MainlineStepMapper.class.getDeclaredMethods().length,
                "Mapper 必须零声明方法（DEC-09 甲）：SQL 一旦进接口，列名对账从两轴变三轴");
        assertTrue(MainlineStepMapper.class.isAnnotationPresent(
                        org.apache.ibatis.annotations.Mapper.class),
                "本仓 @MapperScan 命中 0，@Mapper 是唯一装配生效面（扫描件 §7）");
        boolean extendsBase = false;
        for (Class<?> face : MainlineStepMapper.class.getInterfaces()) {
            extendsBase = extendsBase || "com.baomidou.mybatisplus.core.mapper.BaseMapper"
                    .equals(face.getName());
        }
        assertTrue(extendsBase, "Mapper 必须继承 BaseMapper（写读面由其提供）");

        com.baomidou.mybatisplus.annotation.TableName table =
                MainlineStepPO.class.getAnnotation(com.baomidou.mybatisplus.annotation.TableName.class);
        assertNotNull(table, "PO 必须显式 @TableName");
        assertEquals(TABLE, table.value(), "PO 表名与 DDL 表名必须逐字相同");

        List<String> annotated = new ArrayList<>();
        for (Field field : MainlineStepPO.class.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            com.baomidou.mybatisplus.annotation.TableId id =
                    field.getAnnotation(com.baomidou.mybatisplus.annotation.TableId.class);
            com.baomidou.mybatisplus.annotation.TableField column =
                    field.getAnnotation(com.baomidou.mybatisplus.annotation.TableField.class);
            if (id != null) {
                annotated.add(id.value());
            } else if (column != null) {
                annotated.add(column.value());
            } else {
                throw new AssertionError("字段 " + field.getName()
                        + " 缺显式列注解（DEC-08 甲：禁靠驼峰推定）");
            }
        }
        assertEquals(14, annotated.size(), "统计口径：显式列注解 14 枚");
        assertEquals(ddlColumns(), annotated,
                "注解列名必须与 DDL 列名同名同序（这是 MyBatis 实际写库的那一轴）");
    }
    @Test
    @DisplayName("ML-9-04 写入闸门：五码列任一越轴即拒，且空串只允许出现在 failure_code")
    void ml9_04_code_columns_are_axis_gated() {
        MainlineStepPO valid = validRow();
        assertEquals(1, repo(valid).append(valid), "合法行必须落库（返回受影响行数）");

        MainlineStepPO badNode = valid;
        badNode.setNodeCode("NOT_A_NODE");
        assertRejected(badNode, "node_code");

        MainlineStepPO row = validRow();
        row.setPhaseCode("NOT_A_PHASE");
        assertRejected(row, "phase_code");
        row = validRow();
        row.setStageCode("NOT_A_STAGE");
        assertRejected(row, "stage_code");
        row = validRow();
        row.setVerdictCode("NOT_A_VERDICT");
        assertRejected(row, "verdict_code");
        row = validRow();
        row.setFailureCode("NOT_A_FAILURE_CODE");
        assertRejected(row, "failure_code");

        row = validRow();
        row.setFailureCode(WorkflowStateRecorder.NO_FAILURE);
        assertEquals(1, repo(row).append(row), "空串是无失败的在册表达，闸门必须放行");
        row = validRow();
        row.setFailureCode(WorkflowFailureCode.MODEL_TIMEOUT.code());
        assertEquals(1, repo(row).append(row), "扩枚后的新码必须在册");
    }

    private static void assertRejected(MainlineStepPO row, String column) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> repo(row).append(row), column + " 越轴必须被拒");
        assertTrue(ex.getMessage().startsWith("ML_LEDGER_REJECT_CODE_OFF_AXIS"),
                column + " 的拒绝必须落在专属码上：" + ex.getMessage());
        assertTrue(ex.getMessage().contains(column));
    }

    @Test
    @DisplayName("ML-9-05 必填位与时间轴闸门：空身份、零步序、时间倒退各有专属码")
    void ml9_05_identity_and_time_gates() {
        MainlineStepPO row = validRow();
        row.setRunId("  ");
        assertGateRejected(row, "ML_LEDGER_REJECT_BLANK");
        row = validRow();
        row.setTenantId("");
        assertGateRejected(row, "ML_LEDGER_REJECT_BLANK");
        row = validRow();
        row.setTraceId(null);
        assertGateRejected(row, "ML_LEDGER_REJECT_BLANK");
        row = validRow();
        row.setStepSeq(0);
        assertGateRejected(row, "ML_LEDGER_REJECT_SEQ");
        row = validRow();
        row.setStartedAt(null);
        assertGateRejected(row, "ML_LEDGER_REJECT_TIME");
        row = validRow();
        row.setFinishedAt(row.getStartedAt().minusSeconds(1));
        assertGateRejected(row, "ML_LEDGER_REJECT_TIME_BACKWARD");
        assertThrows(IllegalArgumentException.class,
                () -> repo(validRow()).append(null), "null 行必须拒");
    }

    private static void assertGateRejected(MainlineStepPO row, String code) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> repo(row).append(row));
        assertTrue(ex.getMessage().startsWith(code), "期望 " + code + " 实=" + ex.getMessage());
    }

    @Test
    @DisplayName("ML-9-06 实现类不扩端口面，且空失败码常量与 D65 单源")
    void ml9_06_implementation_adds_no_extra_surface() {
        Set<String> port = MainlineStepRepository.METHOD_SURFACE;
        List<String> implPublic = new ArrayList<>();
        for (java.lang.reflect.Method method : MybatisMainlineStepRepository.class
                .getDeclaredMethods()) {
            if (method.isSynthetic() || !Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            implPublic.add(method.getName() + "/" + method.getParameterCount());
        }
        assertEquals(port, Set.copyOf(implPublic),
                "实现类的公开方法集必须等于端口注册表（禁在实现上挂公开工具方法形成第二入口）");
        assertSame(MybatisMainlineStepRepository.NO_FAILURE, WorkflowStateRecorder.NO_FAILURE,
                "\"无失败\"的空串表达必须与 D65 同一实例（两处字面量必然漂移）");
        assertEquals("", MybatisMainlineStepRepository.NO_FAILURE);
    }

    @Test
    @DisplayName("ML-9-07 端口枚举集与四轴枚举现算一致（闸门的判据来源）")
    void ml9_07_axis_sets_are_computed_not_hardcoded() {
        // 结构闸的允许集来自枚举本身：这里验证"扩枚后闸门自动放行新码"，无需改闸门代码。
        assertEquals(8, WorkflowNode.values().length, "统计口径：节点轴 8 枚");
        assertEquals(18, WorkflowStage.values().length, "统计口径：结论轴 18 枚");
        assertEquals(6, WorkflowVerdict.values().length, "统计口径：裁决轴 6 枚");
        assertEquals(18, WorkflowFailureCode.values().length, "统计口径：失败码轴 18 枚（D66 扩 2）");
        assertEquals(5, MainlinePhase.values().length, "统计口径：阶段轴 5 枚");
        MainlineStepPO row = validRow();
        row.setFailureCode(WorkflowFailureCode.INTENT_CLASSIFY_FAILED.code());
        assertEquals(1, repo(row).append(row),
                "B2 新增码必须无需改闸门即可入库（这是把闸门挂在枚举上的直接收益）");
    }

    // ==== 支撑 ====

    /** 合法行（全列在册，时间轴正序）。 */
    private static MainlineStepPO validRow() {
        MainlineStepPO row = new MainlineStepPO();
        row.setRunId("WFS-" + "0f".repeat(16));
        row.setTenantId(MainlineFixture.SYNTHETIC_PREFIX + "t1");
        row.setSessionId("WFS-" + "0f".repeat(16));
        row.setTraceId("WFS-" + "0f".repeat(16));
        row.setStepSeq(1);
        row.setNodeCode(WorkflowNode.AUDIT.name());
        row.setPhaseCode(MainlinePhase.GOVERNANCE.name());
        row.setStageCode(WorkflowStage.TOOL_OK.code());
        row.setVerdictCode(WorkflowVerdict.ANSWER.name());
        row.setFailureCode(WorkflowStateRecorder.NO_FAILURE);
        row.setInputChars(12);
        row.setStartedAt(java.time.LocalDateTime.of(2026, 12, 19, 10, 0, 0));
        row.setFinishedAt(java.time.LocalDateTime.of(2026, 12, 19, 10, 0, 1));
        return row;
    }

    /** 用一个只回"成功"的 Mapper 替身驱动闸门逻辑（不连库即可验结构闸）。 */
    private static MybatisMainlineStepRepository repo(MainlineStepPO ignored) {
        MainlineStepMapper mapper = (MainlineStepMapper) Proxy.newProxyInstance(
                MainlineStepMapper.class.getClassLoader(),
                new Class<?>[]{MainlineStepMapper.class},
                (proxy, method, args) -> {
                    Class<?> type = method.getReturnType();
                    if (type == int.class) {
                        return 1;
                    }
                    if (type == long.class) {
                        return 1L;
                    }
                    if (List.class.equals(type)) {
                        return List.of();
                    }
                    return null;
                });
        return new MybatisMainlineStepRepository(mapper);
    }
}
