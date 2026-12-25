package com.zl.d72.mcp;

import com.zl.d72.tool.ToolSurfaceFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V5-H 族｜身份表名权威与凭据卫生（DEC-01／DEC-03 的可执行化）。
 *
 * <p><b>本族要防的事故</b>：D60 建的是 {@code two_auth_principal}，而骨架注释／矩阵文本里
 * 长期并存 {@code d72_auth_principal} 与裸名 {@code auth_principal} 三种写法。交接者按注释
 * 建表即得到一张代码永远读不到的空表——这正是任务书 §6 Q04 定的"最坏遗留"。因此表名判据
 * 不能靠"看起来对"，必须钉住<b>唯一真实消费点</b>的 SQL 字面量，并把其余异名逐处定性。</p>
 *
 * <p>DEC-03 采<b>实质读法</b>：泄漏判据钉"零凭据明文／零凭据摘要"，文件完整性哈希（sha256
 * 的指纹件）豁免——否则任何指纹件都会被自家判据判死。</p>
 */
@DisplayName("V5-H 族｜身份表名权威与凭据卫生")
class McpIdentityTableNameAuthorityTest {

    private static final Path REPO = Paths.get("..", "..");
    private static final Path MODULE = Paths.get(".");
    private static final String TABLE = "two_auth_principal";
    private static final Path DDL = Paths.get("src", "main", "resources", "db",
            "schema-two-auth-principal.sql");

    /**
     * 在册异名白名单（未授权改动对象，仅登记）。
     *
     * <p>{@code permission-side-effect-matrix.json} 内 2 处 {@code d72_auth_principal} 属
     * 前代叙述文本，DEC-05 乙的授权范围只覆盖 {@code application-tool.yml} 的两枚账本键，
     * 故本代不改，登记 DEF-02；此处以白名单形式把"已知失真"钉成可机检事实，
     * 异名一旦扩散到白名单外即红。</p>
     */
    private static final List<String> AUTHORIZED_ALIEN_FILES = List.of(
            "permission-side-effect-matrix.json");

    @Test
    @DisplayName("H1 唯一真实消费点 SQL 字面量必须读 two_auth_principal（注释不算，只认代码）")
    void repositorySqlIsTheAuthority() {
        String src = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/access/PrincipalRepository.java");
        assertTrue(src.contains("FROM " + TABLE + " WHERE token_sha256 = ?"),
                "PrincipalRepository 的取行语句必须逐字在册，实扫=" + sqlLines(src));
        assertEquals(0, ToolSurfaceFixture.count(src, "d72_auth_principal|[^w_]auth_principal\\b"),
                "消费点内不得出现异名表（出现即两面读表）");
    }

    @Test
    @DisplayName("H2 DDL 与消费点列形一致：9 列、PK 为 token_sha256、role 为封闭二值枚举")
    void ddlShapeMatchesRepository() throws Exception {
        assertTrue(Files.exists(MODULE.resolve(DDL)),
                "DDL 必须在册：src/main/resources/db/schema-two-auth-principal.sql");
        String ddl = Files.readString(MODULE.resolve(DDL), StandardCharsets.UTF_8);
        // 判据只看真实语句：本件注释里逐条自证"无 INSERT／无 DROP"，若不排除注释，
        // 注释本身会被判成违规（首轮 mvn-13 即因此误报，属判据缺陷而非工件缺陷）。
        String ddlCode = stripSqlComments(ddl);
        // 实测形制：列名带反引号（L35 \`token_sha256\` CHAR(64)），必须先归一化再比字面量，
        // 否则"列形正确"会被判成缺失（mvn-15 首轮即为此假信号）。
        String normalized = ddlCode.replace("`", " ").replaceAll("[ \\t]+", " ");
        assertTrue(ddlCode.contains("CREATE TABLE IF NOT EXISTS `" + TABLE + "`")
                        || ddlCode.contains("CREATE TABLE IF NOT EXISTS " + TABLE),
                "DDL 建表对象必须恰为权威表名");
        for (String column : List.of("token_sha256", "user_id", "tenant_id", "dept_id",
                "device_scopes", "role", "enabled", "expires_at", "created_at")) {
            assertTrue(ddl.contains(column), "DDL 缺列 " + column);
        }
        assertTrue(normalized.contains("token_sha256 CHAR(64)"), "PK 列形必须 CHAR(64)（sha256 hex 定长）");
        assertTrue(normalized.toUpperCase().contains("ENUM('USER','ADMIN')"),
                "role 必须是封闭二值枚举，禁自由字符串（越权面唯一权威在库侧也要闭合）");
        assertTrue(normalized.contains("PRIMARY KEY ( token_sha256 )")
                        || normalized.contains("PRIMARY KEY (token_sha256)"),
                "主键必须落在 token_sha256（点查唯一访问路径）");
        assertEquals(0, ToolSurfaceFixture.count(normalized, "(?i)\\bINSERT\\b"),
                "DDL 不得含 INSERT 语句：建表脚本内嵌账号即凭据落盘，DEC-03 判据直接命中");
        assertEquals(0, ToolSurfaceFixture.count(normalized, "(?i)\\b(DROP|TRUNCATE|ALTER|RENAME|DELETE)\\b"),
                "DDL 不得含破坏性语句（DEC-02 边界：只多一张空表）");
        assertEquals(0, ToolSurfaceFixture.count(normalized, "(?i)one_auth_principal|d3[0-9]_auth|d4[0-9]_auth"),
                "DDL 不得引用任何既有表（跨线／前代同名表零引用）");
    }

    @Test
    @DisplayName("H3 异名命中面锁死在 main 树在册件（现扫 2 处／1 件，扩散即红）")
    void alienTableNameIsWhitelisted() throws Exception {
        // 作用域限定 src/main：本类自身与 boot 测试件的 javadoc 会提到异名（那是留痕说明，
        // 不是失真）。把"叙述"与"契约"混在一起判，首轮 mvn-13 得到 7 处的假信号。
        List<String> files = new ArrayList<>();
        int hits = 0;
        try (var s = Files.walk(Paths.get("src", "main"))) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                int n = ToolSurfaceFixture.count(
                        Files.readString(p, StandardCharsets.UTF_8), "d72_auth_principal");
                if (n > 0) {
                    hits += n;
                    files.add(p.getFileName().toString());
                }
            }
        }
        assertEquals(2, hits, "main 树异名命中处数现扫基线＝2（matrix L234 一处＋L239 一处，口径＝出现次数）");
        assertEquals(AUTHORIZED_ALIEN_FILES, files.stream().distinct().sorted().toList(),
                "异名只能出现在已登记未授权件内，实=" + files);
    }

    @Test
    @DisplayName("H4 权威表名在源码／测试的每处命中都可定性（注释／SQL／配置／字符串字面／叙述文本）")
    void authoritativeNameOccurrencesAreAllClassifiable() throws Exception {
        List<String> unclassified = new ArrayList<>();
        int total = 0;
        for (Path p : iterateSourceFiles()) {
            int lineNo = 0;
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                lineNo++;
                if (!line.contains(TABLE)) {
                    continue;
                }
                total++;
                String t = line.trim();
                boolean comment = t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")
                        || t.startsWith("#") || t.startsWith("--");
                boolean sqlLiteral = line.contains("FROM " + TABLE) || line.contains("INTO " + TABLE)
                        || line.contains("FROM `" + TABLE + "`") || line.contains("TABLE " + TABLE)
                        || line.contains("TABLE `" + TABLE + "`");
                boolean config = p.toString().endsWith(".yml") || p.toString().endsWith(".sql");
                // 字符串字面量（常量定义、断言消息、DisplayName）与叙述件（json/md）属引用面，
                // 不是"代码去读了错表"；真正的危险信号是裸标识符或 FROM 子句里的错表名。
                boolean stringLiteral = line.indexOf('"') >= 0;
                boolean narrative = p.toString().endsWith(".json") || p.toString().endsWith(".md");
                if (!(comment || sqlLiteral || config || stringLiteral || narrative)) {
                    unclassified.add(p.getFileName() + ":" + lineNo + " " + t);
                }
            }
        }
        assertTrue(total >= 14, "权威名命中数不得低于现扫基线 14，实=" + total);
        assertEquals(List.of(), unclassified, "出现无法定性的表名引用位（既非注释亦非 SQL 亦非配置亦非字面量）");
    }

    @Test
    @DisplayName("H5 测试与源码零凭据摘要：全树不得内嵌 64 位十六进制字面量（DEC-03 实质读法）")
    void noCredentialDigestLiteralsInSources() throws Exception {
        List<String> suspects = new ArrayList<>();
        for (Path p : iterateSourceFiles()) {
            int lineNo = 0;
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                lineNo++;
                // 身份表列形本身就是 CHAR(64)，只判"字面量形态的 64 hex 串"（真摘要才会出现）
                var m = java.util.regex.Pattern.compile("\"[0-9a-fA-F]{64}\"").matcher(line);
                if (m.find()) {
                    suspects.add(p.getFileName() + ":" + lineNo);
                }
            }
        }
        assertEquals(List.of(), suspects, "出现疑似凭据摘要的字面量（必须改经运行时计算，禁落盘）");
    }

    @Test
    @DisplayName("H6 e2e profile 引用的 DDL 路径真实存在（注释写错路径＝交接即断，本代已更正并钉住）")
    void e2eProfileDdlPathResolves() throws Exception {
        String profile = ToolSurfaceFixture.readSource(
                "src/test/resources/application-e2e.yml");
        var m = java.util.regex.Pattern
                .compile("(src/main/resources/db/[A-Za-z0-9._\\-]+\\.sql)").matcher(profile);
        List<String> paths = new ArrayList<>();
        while (m.find()) {
            paths.add(m.group(1));
        }
        assertFalse(paths.isEmpty(), "e2e profile 内应存在 DDL 路径注记（DEC-03 已更正为真实件名）");
        for (String rel : paths) {
            assertTrue(Files.exists(MODULE.resolve(rel)), "profile 指向的 DDL 不存在：" + rel);
        }
        assertEquals(0, ToolSurfaceFixture.count(profile, "d72_auth_principal"),
                "profile 注释不得再出现异名（本代已随 DEC-03 更正）");
    }

    @Test
    @DisplayName("H7 身份键名带代次前缀且无前代残留（d72.auth.context 单源）")
    void authContextKeyIsGenerationScoped() {
        String filter = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/access/AuthContextFilter.java");
        assertEquals(1, ToolSurfaceFixture.count(filter, "\"d72\\.auth\\.context\""),
                "身份上下文键一处定义");
        assertEquals(0, ToolSurfaceFixture.count(filter, "d6[0-2]\\.auth\\.context"),
                "不得残留前代身份键名");
    }

    /** 遍历本模块 main＋test 的源码与配置文本件（限扩展名，避免碰 target／二进制）。 */
    private static List<Path> iterateSourceFiles() throws Exception {
        List<Path> out = new ArrayList<>();
        for (String root : List.of("src/main", "src/test")) {
            try (var s = Files.walk(MODULE.resolve(root))) {
                s.filter(Files::isRegularFile)
                        .filter(p -> {
                            String n = p.toString().toLowerCase();
                            return n.endsWith(".java") || n.endsWith(".yml") || n.endsWith(".json")
                                    || n.endsWith(".sql") || n.endsWith(".xml") || n.endsWith(".md");
                        })
                        .forEach(out::add);
            }
        }
        assertFalse(out.isEmpty(), "遍历必须命中源码树（路径解析失败即整族判据失真）");
        assertTrue(REPO.toFile().isDirectory(), "仓库根定位失败（surefire 工作目录应为模块根）");
        return out;
    }

    /** 剥掉 SQL 行注释与块注释，只留可执行文本（判据不得被自证注释触发）。 */
    private static String stripSqlComments(String sql) {
        StringBuilder sb = new StringBuilder();
        for (String line : sql.split("\n")) {
            int dd = line.indexOf("--");
            String cut = dd >= 0 ? line.substring(0, dd) : line;
            sb.append(cut).append('\n');
        }
        return sb.toString().replaceAll("(?s)/\\*.*?\\*/", " ");
    }

    private static List<String> sqlLines(String src) {
        List<String> out = new ArrayList<>();
        for (String line : src.split("\n")) {
            if (line.contains("SELECT") || line.contains("FROM")) {
                out.add(line.trim());
            }
        }
        return out;
    }
}
