package com.zl.d71.workflow.route;

import com.zl.d71.tool.ToolSurfaceFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-7 族｜交付件卫生（7 例）。
 *
 * <p>本族全部是<b>静态</b>判据：件数、包内引用面、写盘面、列轴一致性。它们不参与业务判定，
 * 但决定这套东西半年后还可不可以维护——尤其 {@code two_route_decision} 的列轴，
 * 一旦 PO 注解、DDL、台账写入三侧漂移，症状是"库里静默少一列"而不是编译报错。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-7 族｜卫生：件数、引用面、DDL 写盘形状与三侧列轴一致")
class RouteHygieneTest {

    private static final String TABLE = "two_route_decision";

    private static final String DDL_PATH = "src/main/resources/db/schema-two-route-decision.sql";

    private static final String ROUTE_DIR = "src/main/java/com/zl/d71/workflow/route";

    /** 现取建表语句体内的列名序列（反引号标识符，遇 PRIMARY KEY 即止）。 */
    private static List<String> ddlColumns() {
        String source = ToolSurfaceFixture.readSource(DDL_PATH);
        // 锚定语句本身：文件头注释里也写了「CREATE TABLE IF NOT EXISTS 一条语句」与
        // 「uk_two_route_decision_id —— (decision_id) 唯一」，按 indexOf("CREATE TABLE")
        // 会命中注释（实测从 739 起算），把注释括号与表名一并算进列轴（15 枚假值）。
        Matcher stmt = Pattern.compile("(?m)^CREATE TABLE[^\\n]*\\(").matcher(source);
        assertTrue(stmt.find(), "DDL 必须含行首 CREATE TABLE 语句");
        int from = stmt.end();
        int to = source.indexOf("PRIMARY KEY", from);
        assertTrue(to > from, "DDL 必须含主键声明");
        List<String> columns = new ArrayList<>();
        Matcher m = Pattern.compile("`([a-z_]+)`").matcher(source.substring(from, to));
        while (m.find()) {
            columns.add(m.group(1));
        }
        return List.copyOf(columns);
    }

    /** 7-01 路由层在册件数现算（18 件＝包内 17 ＋ mapper 1），且文件集与类集互证。 */
    @Test
    @DisplayName("RT-7-01 路由层件数现算＝18（本包 17＋mapper 1），文件集与在册类集互证")
    void rt7_01_file_count() throws Exception {
        java.nio.file.Path dir = java.nio.file.Path.of("src", "main", "java", "com", "zl",
                "d71", "workflow", "route");
        assertTrue(java.nio.file.Files.isDirectory(dir), "路由包目录必须存在：" + dir.toAbsolutePath());

        List<String> own = new ArrayList<>();
        for (Class<?> type : List.<Class<?>>of(RouteBranch.class, RouteGate.class,
                RouteConfidence.class, RoutePrincipal.class, RouteRequest.class,
                RouteSignals.class, RouteAnchors.class, RouteCatalogBindings.class,
                RouteAuthorization.class, IntentScorer.class, IntentRouter.class,
                RouteDecision.class, RouteDecisionPO.class, RouteDecisionRepository.class,
                MybatisRouteDecisionRepository.class, RouteDecisionJournal.class,
                RouteConfiguration.class)) {
            assertTrue(own.add(type.getSimpleName()), "在册件名重复：" + type);
        }
        assertEquals(17, own.size(), "统计口径：本包在册类枚数");

        List<String> files = java.nio.file.Files.list(dir)
                .filter(p -> p.toString().endsWith(".java"))
                .map(p -> p.getFileName().toString().replace(".java", ""))
                .sorted().toList();
        assertEquals(own.stream().sorted().toList(), files,
                "包内文件集必须与在册类集逐字相同（多一件＝有件没登记，少一件＝交付物指空）");

        long mapperFiles = java.nio.file.Files.list(dir.resolve("mapper"))
                .filter(p -> p.toString().endsWith(".java")).count();
        assertEquals(1, mapperFiles, "统计口径：mapper 子包件数（本代零 XML、零自定义 SQL）");
    }

    /** 7-02 路由层零直连库面与零容器 web 依赖。 */
    @Test
    @DisplayName("RT-7-02 route 包十件源码零 java.sql／零 JdbcTemplate／零 web 直连")
    void rt7_02_no_direct_data_or_web_access() {
        List<String> files = List.of("IntentRouter", "IntentScorer", "RouteAnchors",
                "RouteCatalogBindings", "RouteAuthorization", "RouteDecision", "RouteBranch",
                "RouteGate", "RouteConfidence", "RoutePrincipal", "RouteRequest", "RouteSignals",
                "RouteDecisionJournal", "RouteDecisionPO", "RouteDecisionRepository",
                "MybatisRouteDecisionRepository", "RouteConfiguration");
        List<String> violations = new ArrayList<>();
        for (String name : files) {
            // 只扫代码行：本包 javadoc 里明确写了「不引用 JdbcTemplate」「不走 RestTemplate」，
            // 按全文 contains 判定会把禁令本身当成违例（假红），也会因措辞改动而失真。
            List<String> codeLines = new ArrayList<>();
            for (String line : ToolSurfaceFixture.readSource(ROUTE_DIR + "/" + name + ".java")
                    .split("\n", -1)) {
                String text = line.trim();
                if (text.startsWith("*") || text.startsWith("/*") || text.startsWith("//")) {
                    continue;
                }
                codeLines.add(text);
            }
            String code = String.join("\n", codeLines);
            for (String forbidden : List.of("import java.sql", "import javax.sql",
                    "JdbcTemplate", "RestTemplate", "HttpServletRequest", "@RestController",
                    "org.springframework.jdbc")) {
                if (code.contains(forbidden)) {
                    violations.add(name + "→" + forbidden);
                }
            }
        }
        assertEquals(List.of(), violations,
                "路由层直连库面或 web 面即绕开 ToolInvokeService 的四道闸：" + violations);
    }

    /** 7-03 无临时物与调试残留。 */
    @Test
    @DisplayName("RT-7-03 route 包零 System.out／零 printStackTrace／零 TODO／零 FIXME")
    void rt7_03_no_debug_residue() {
        List<String> residues = new ArrayList<>();
        for (String name : List.of("IntentRouter", "IntentScorer", "RouteAnchors",
                "RouteCatalogBindings", "RouteAuthorization", "RouteDecision",
                "RouteDecisionJournal", "MybatisRouteDecisionRepository", "RouteConfiguration")) {
            String source = ToolSurfaceFixture.readSource(ROUTE_DIR + "/" + name + ".java");
            for (String needle : List.of("System.out", "System.err", "printStackTrace",
                    "TODO", "FIXME", "XXX")) {
                if (source.contains(needle)) {
                    residues.add(name + "→" + needle);
                }
            }
        }
        assertEquals(List.of(), residues, "调试残留不得进交付：" + residues);
    }

    /** 7-04 DDL 写盘形状：单语句、只建表、两枚唯一键、两枚二级索引、collation 在册。 */
    @Test
    @DisplayName("RT-7-04 DDL 只含建表语义：幂等建表、唯一键 2、二级索引 2、零破坏语句")
    void rt7_04_ddl_shape() {
        String raw = ToolSurfaceFixture.readSource(DDL_PATH);
        String body = raw.lines()
                .map(line -> line.stripLeading().startsWith("--") ? "" : line)
                .reduce("", (a, b) -> a + "\n" + b);
        String upper = body.toUpperCase(java.util.Locale.ROOT);

        assertTrue(upper.contains("CREATE TABLE IF NOT EXISTS"), "必须可重放执行（幂等建表）");
        assertTrue(body.contains("`" + TABLE + "`"), "表名必须出现在建表语句中");
        assertEquals(1, ToolSurfaceFixture.count(upper, "CREATE TABLE"),
                "统计口径：建表语句枚数（本代一张表）");
        for (String forbidden : List.of("DROP TABLE", "ALTER TABLE", "TRUNCATE", "DELETE FROM",
                "INSERT INTO", "UPDATE ", "FOREIGN KEY", "REFERENCES")) {
            assertEquals(0, countLiteral(upper, forbidden), "DDL 禁含：" + forbidden);
        }
        assertEquals(2, countLiteral(body, "UNIQUE KEY "),
                "统计口径：唯一键 2 枚（decision_id 与 trace_id，各守一件事）");
        assertEquals(2, countLiteral(body, "KEY `idx_"),
                "统计口径：二级索引 2 枚（租户×分支、会话）");
        assertTrue(upper.contains("UTF8MB4_0900_AI_CI"),
                "collation 必须与既有表同轴（建成 general_ci 会与 D64/D65/D66 表 join 报 1267）");
        assertTrue(upper.contains("ENGINE = INNODB") || upper.contains("ENGINE=INNODB"));
        assertTrue(body.contains("`failure_code`"),
                "空串占位列必须存在（无失败写空串是台账口径，缺列即无法表达）");
        assertFalse(body.contains("run_id"),
                "本表刻意无 run_id：澄清轨与拒绝轨不产生链，加列即假装有");
    }

    /** 7-05 三侧列轴一致：DDL 列序＝PO 注解列序＝夹具在册列序。 */
    @Test
    @DisplayName("RT-7-05 列轴三向对账：DDL 14 列＝PO 注解 14 列＝在册声明序（同名同序）")
    void rt7_05_column_axis_agrees() {
        List<String> ddl = ddlColumns();
        assertEquals(14, ddl.size(), "统计口径：表列数 14（DEC-08 乙 定稿形状）");
        assertEquals(RouteFixture.declaredColumns(), ddl,
                "表列名与声明序必须逐字相同（按位映射的批量写入对序敏感）");
        assertEquals(ddl.size(), Set.copyOf(ddl).size(), "列名禁重复");

        List<String> annotated = new ArrayList<>();
        for (java.lang.reflect.Field field : RouteDecisionPO.class.getDeclaredFields()) {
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
                        + " 缺显式列注解（DEC-08 甲 纪律：禁靠驼峰推定）");
            }
        }
        assertEquals(ddl, annotated, "PO 注解列名必须与 DDL 同名同序");
    }

    /** 7-06 Mapper 零自定义 SQL 且表名单源。 */
    @Test
    @DisplayName("RT-7-06 Mapper 零声明方法、继承 BaseMapper、@TableName 与 DDL 表名逐字相同")
    void rt7_06_mapper_is_sql_free() {
        assertEquals(0, com.zl.d71.workflow.route.mapper.RouteDecisionMapper.class
                        .getDeclaredMethods().length,
                "Mapper 必须零声明方法：SQL 一旦进接口，列名对账从两轴变三轴");
        assertTrue(com.zl.d71.workflow.route.mapper.RouteDecisionMapper.class
                .isAnnotationPresent(org.apache.ibatis.annotations.Mapper.class),
                "本仓零 @MapperScan，@Mapper 是唯一装配生效面");
        boolean extendsBase = false;
        for (Class<?> face : com.zl.d71.workflow.route.mapper.RouteDecisionMapper.class
                .getInterfaces()) {
            extendsBase = extendsBase
                    || "com.baomidou.mybatisplus.core.mapper.BaseMapper".equals(face.getName());
        }
        assertTrue(extendsBase, "Mapper 必须继承 BaseMapper");
        com.baomidou.mybatisplus.annotation.TableName table =
                RouteDecisionPO.class.getAnnotation(com.baomidou.mybatisplus.annotation.TableName.class);
        assertNotNull(table, "PO 必须显式 @TableName");
        assertEquals(TABLE, table.value());
    }

    /** 7-07 仓储端口面封闭：实现类 public 方法集不超出 METHOD_SURFACE。 */
    @Test
    @DisplayName("RT-7-07 端口面封闭：实现类 public 方法恰 5 枚且零 delete／零 update")
    void rt7_07_repository_surface_is_closed() {
        Set<String> actual = new LinkedHashSet<>();
        for (Method method : MybatisRouteDecisionRepository.class.getDeclaredMethods()) {
            if (!method.isSynthetic() && Modifier.isPublic(method.getModifiers())) {
                actual.add(method.getName() + "/" + method.getParameterCount());
            }
        }
        assertEquals(RouteDecisionRepository.METHOD_SURFACE, actual,
                "端口面一经扩张，交付物②的回读面与第 10 枚工具都要重扫（DEC-08 乙 的连带代价）");
        for (String name : actual) {
            assertFalse(name.startsWith("delete"), "台账表零删除口（清理走测试侧显式 SQL＋留痕）：" + name);
            assertFalse(name.startsWith("update"), "判定行只追加、不改写：" + name);
        }
        assertEquals(RouteFixture.declaredColumns().size(),
                ddlColumns().size(), "列轴两向自洽");
    }

    private static int countLiteral(String haystack, String needle) {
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
}
