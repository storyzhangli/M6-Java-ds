package com.zl.d66.workflow.state;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-7 族｜PO 与 DDL 逐列对账（任务书 §4 行 SM-7，配额 5 例，非 boot）。
 *
 * <p>口径来源必须说清：列名/类型/宽度全部<b>现扫</b>自
 * {@code src/main/resources/db/schema-two-workflow-state.sql}，PO 字段现扫自反射——
 * 不引用任务书 §2.3 的表格数字（项目规范 §1.1：文件声明与实测冲突时以实测为准）。</p>
 *
 * @author D66 项目迭代（工作流状态机与合法转换）
 */
@DisplayName("SM-7 族｜WorkflowStatePO 16 字段 ↔ two_workflow_state 16 列逐列对账")
class WorkflowStatePoColumnTest {

    private static final Path DDL = Path.of("src/main/resources/db/schema-two-workflow-state.sql");

    @Test
    @DisplayName("SM-7-1 PO 实例字段恰 16 枚（排除 static/合成字段，含 @TableId）")
    void poFieldCountIsSixteen() {
        List<Field> fields = instanceFields();
        assertEquals(16, fields.size(),
                "PO 字段数必须 16（现扫：" + names(fields) + "）");
        assertNotNull(WorkflowStatePO.class.getAnnotation(TableName.class),
                "PO 必须带 @TableName（装配生效面）");
    }

    @Test
    @DisplayName("SM-7-2 驼峰→下划线映射后与 DDL 列集合完全相等（两侧都无孤儿）")
    void poFieldsMapExactlyToDdlColumns() throws IOException {
        Map<String, String> ddl = columnTypes();
        Map<String, String> fromPo = new LinkedHashMap<>();
        for (Field f : instanceFields()) {
            TableField tf = f.getAnnotation(TableField.class);
            String column = tf != null && !tf.value().isEmpty() ? tf.value() : toSnake(f.getName());
            fromPo.put(column, f.getName());
        }
        assertEquals(new LinkedHashSet<>(ddl.keySet()), new LinkedHashSet<>(fromPo.keySet()),
                "PO 映射列与 DDL 列不符。DDL=" + ddl.keySet() + " PO=" + fromPo.keySet());
        assertEquals(16, fromPo.size(), "映射后仍须 16 列（禁两名映射到同一列）");
    }

    @Test
    @DisplayName("SM-7-3 DDL 表名／主键／无 @Version：装配面自证")
    void tableAnnotationAndNoFrameworkVersionMagic() throws Exception {
        TableName tableName = WorkflowStatePO.class.getAnnotation(TableName.class);
        assertNotNull(tableName, "缺 @TableName 即静默不装配");
        assertEquals("two_workflow_state", tableName.value());
        String body = Files.readString(DDL, StandardCharsets.UTF_8);
        assertTrue(body.contains("CREATE TABLE IF NOT EXISTS `two_workflow_state`"),
                "DDL 表名与 @TableName 不同源");
        for (Field f : instanceFields()) {
            assertNull(f.getAnnotation(Version.class),
                    "禁 @Version 注解（DEC-05 甲：乐观锁条件显式写在 WHERE，禁框架二次递增）: "
                            + f.getName());
        }
        TableId id = WorkflowStatePO.class.getDeclaredField("id").getAnnotation(TableId.class);
        assertNotNull(id, "id 必须显式 @TableId(AUTO)");
        assertEquals("id", id.value());
    }

    @Test
    @DisplayName("SM-7-4 无凭据列、无 Prompt 列、无自由文本超宽列（R6/DEC-08 的 PO 侧）")
    void noCredentialOrPromptField() {
        List<String> deny = List.of("token", "password", "passwd", "secret", "apikey", "credential",
                "prompt", "question", "answer", "authorization", "cookie", "raw", "content",
                "apikeyhash");
        for (Field f : instanceFields()) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            for (String d : deny) {
                assertFalse(n.contains(d), "PO 出现被禁字段名 " + d + " → " + f.getName());
            }
            assertNotEquals(char[].class, f.getType(), "禁以 char[] 承载凭据: " + f.getName());
        }
        Set<String> stringFields = new LinkedHashSet<>();
        for (Field f : instanceFields()) {
            if (f.getType() == String.class) {
                stringFields.add(f.getName());
            }
        }
        assertEquals(Set.of("runId", "tenantId", "userId", "sessionId", "draftId", "state",
                        "currentNode", "lastEventKey", "errorCode", "errorSummary", "traceId"),
                stringFields, "String 字段集必须与白名单一致（禁新增自由文本列）");
        assertTrue(stringFields.contains("errorSummary"),
                "唯一自由文本列必须是 error_summary（其余均为封闭标识）");
    }

    @Test
    @DisplayName("SM-7-5 列宽与常量同值：64/32/48/512 四档现算核对")
    void columnWidthsMatchPolicyConstants() throws IOException {
        Map<String, String> ddl = columnTypes();
        assertEquals(64, width(ddl.get("run_id")));
        assertEquals(WorkflowStateEventPolicy.ID_MAX_LENGTH, width(ddl.get("run_id")));
        assertEquals(64, width(ddl.get("tenant_id")));
        assertEquals(64, width(ddl.get("user_id")));
        assertEquals(WorkflowStateEventPolicy.SESSION_MAX_LENGTH, width(ddl.get("session_id")));
        assertEquals(64, width(ddl.get("draft_id")));
        assertEquals(64, width(ddl.get("last_event_key")));
        assertEquals(WorkflowStateEventPolicy.KEY_MAX_LENGTH, width(ddl.get("last_event_key")));
        assertEquals(64, width(ddl.get("trace_id")));
        assertEquals(WorkflowRunState.MAX_CODE_LENGTH, width(ddl.get("state")));
        assertEquals(WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH, width(ddl.get("error_code")));
        assertEquals(WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH, width(ddl.get("error_summary")));
        assertEquals(32, width(ddl.get("current_node")));
        assertTrue(ddl.get("step_seq").contains("INT"), "step_seq 必须整型，实=" + ddl.get("step_seq"));
        assertTrue(ddl.get("version").contains("INT"), "version 必须整型");
        assertTrue(ddl.get("started_at").startsWith("DATETIME(6)"), "时间列精度须 DATETIME(6)");
        assertTrue(ddl.get("updated_at").startsWith("DATETIME(6)"), "时间列精度须 DATETIME(6)");
    }

    private static List<Field> instanceFields() {
        List<Field> out = new ArrayList<>();
        for (Field f : WorkflowStatePO.class.getDeclaredFields()) {
            if (f.isSynthetic() || Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            out.add(f);
        }
        return out;
    }

    private static List<String> names(List<Field> fields) {
        List<String> out = new ArrayList<>();
        for (Field f : fields) {
            out.add(f.getName());
        }
        return out;
    }

    /** 现扫 DDL：列名 → 类型串（含宽度）。 */
    private static Map<String, String> columnTypes() throws IOException {
        String raw = Files.readString(DDL, StandardCharsets.UTF_8);
        StringBuilder body = new StringBuilder();
        for (String line : raw.split("\n", -1)) {
            int idx = line.indexOf("--");
            body.append(idx >= 0 ? line.substring(0, idx) : line).append('\n');
        }
        String text = body.toString();
        int start = text.indexOf('(');
        Map<String, String> out = new LinkedHashMap<>();
        Pattern p = Pattern.compile("^\\s*`([a-z0-9_]+)`\\s+([A-Za-z0-9()]+)");
        for (String line : text.substring(start + 1).split("\n")) {
            if (line.trim().startsWith(")")) {
                break;
            }
            String upper = line.trim().toUpperCase(Locale.ROOT);
            if (upper.startsWith("PRIMARY") || upper.startsWith("UNIQUE")
                    || upper.startsWith("KEY") || upper.startsWith("CONSTRAINT")) {
                continue;
            }
            Matcher m = p.matcher(line);
            if (m.find()) {
                out.put(m.group(1), m.group(2));
            }
        }
        return out;
    }

    private static int width(String type) {
        Matcher m = Pattern.compile("\\((\\d+)\\)").matcher(type == null ? "" : type);
        assertTrue(m.find(), "类型串无宽度：" + type);
        return Integer.parseInt(m.group(1));
    }

    private static String toSnake(String camel) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < camel.length(); i++) {
            char c = camel.charAt(i);
            if (Character.isUpperCase(c)) {
                sb.append('_').append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
