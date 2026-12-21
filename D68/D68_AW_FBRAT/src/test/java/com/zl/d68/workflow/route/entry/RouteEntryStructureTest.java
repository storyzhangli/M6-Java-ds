package com.zl.d68.workflow.route.entry;

import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowVerdict;
import com.zl.d68.workflow.route.RouteAnchors;
import com.zl.d68.workflow.route.RouteBranch;
import com.zl.d68.workflow.route.RouteConfidence;
import com.zl.d68.workflow.route.RouteGate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RE-S｜R2 形制闸：接管没有推翻 R1，也没有增加路由规则。
 *
 * <p>用户的 R2 约束是两条否命：<b>不要推翻当前实现</b>、<b>不要继续增加新的路由规则</b>。
 * 这两条不能靠自述，必须现算。本族用三类现算钉住：① 封闭枚举枚数与锚表总数逐字未变；
 * ② 路由包根的在册件集仍与 R1 的 17 类互证（新增件走子包，不动 R1 交付面）；
 * ③ 入口与派发件源码面零第二套判定、零直连库面、零调试残留。</p>
 *
 * @author  项目迭代 R2（路由接管真实入口）
 */
@DisplayName("RE-S R2 形制闸")
class RouteEntryStructureTest {

    private static final Path ENTRY_DIR = Path.of("src", "main", "java", "com", "zl", "d68",
            "workflow", "route", "entry");

    private static final Path ROUTE_DIR = Path.of("src", "main", "java", "com", "zl", "d68",
            "workflow", "route");

    private static final String DISPATCHER_SOURCE = "src/main/java/com/zl/d68/workflow/route/entry/"
            + "RouteEntryDispatcher.java";

    private static final String CONFIG_SOURCE = "src/main/java/com/zl/d68/workflow/route/entry/"
            + "RouteEntryConfiguration.java";

    private static final String ENTRY_SERVICE_SOURCE = "src/main/java/com/zl/d68/equipment/"
            + "EquipmentChatService.java";

    /** 读源码文本（工作树文件，与既有 ML-10-09 同一扫描对象口径）。 */
    private static String read(String relative) throws IOException {
        Path path = Path.of(relative);
        assertTrue(Files.exists(path), "扫描对象必须存在：" + relative);
        return Files.readString(path);
    }

    /** 剥注释后的代码面（沿用 RT-7-02 口径，避免把禁令本身当违例）。 */
    private static String codeOnly(String source) {
        List<String> kept = new ArrayList<>();
        for (String line : source.split("\n", -1)) {
            String text = line.trim();
            if (text.startsWith("*") || text.startsWith("/*") || text.startsWith("//")) {
                continue;
            }
            kept.add(text);
        }
        return String.join("\n", kept);
    }

    // ==== 件数与包面 ====

    @Test
    @DisplayName("RE-S-01 entry 子包件数现算＝2（派发器＋装配），文件集与在册类集互证")
    void res_01_entry_package_file_roster() throws IOException {
        assertTrue(Files.isDirectory(ENTRY_DIR), "R2 接管件必须落在 workflow.route.entry 子包");
        List<String> files;
        try (Stream<Path> stream = Files.list(ENTRY_DIR)) {
            files = stream.filter(p -> p.toString().endsWith(".java"))
                    .map(p -> p.getFileName().toString().replace(".java", ""))
                    .sorted().toList();
        }

        assertEquals(List.of("RouteEntryConfiguration", "RouteEntryDispatcher"), files,
                "统计口径：entry 子包 .java 文件数＝" + files.size());
    }

    @Test
    @DisplayName("RE-S-02 路由包根仍为 17 件＋mapper 1（R1 的交付面守卫未被 R2 改写）")
    void res_02_route_root_roster_untouched() throws IOException {
        List<String> files;
        try (Stream<Path> stream = Files.list(ROUTE_DIR)) {
            files = stream.filter(p -> p.toString().endsWith(".java"))
                    .map(p -> p.getFileName().toString().replace(".java", ""))
                    .sorted().toList();
        }

        assertEquals(17, files.size(), "包根文件数必须仍是 R1 的 17 件（实=" + files + "）");
        long mapperFiles;
        try (Stream<Path> stream = Files.list(ROUTE_DIR.resolve("mapper"))) {
            mapperFiles = stream.filter(p -> p.toString().endsWith(".java")).count();
        }
        assertEquals(1, mapperFiles, "mapper 子包件数未变");
    }

    // ==== 零扩枚举与零新规则 ====

    @Test
    @DisplayName("RE-S-03 四枚封闭枚举枚数逐字未变（接管未扩结论轴）")
    void res_03_closed_enums_not_extended() {
        assertEquals(5, RouteBranch.values().length, "统计口径：RouteBranch 枚数");
        assertEquals(5, RouteGate.values().length, "统计口径：RouteGate 枚数");
        assertEquals(3, RouteConfidence.values().length, "统计口径：RouteConfidence 枚数");
        assertEquals(6, WorkflowVerdict.values().length, "统计口径：WorkflowVerdict 枚数");
        assertEquals(18, WorkflowFailureCode.values().length, "统计口径：WorkflowFailureCode 枚数");
    }

    @Test
    @DisplayName("RE-S-04 锚表总数与权重阈值逐字未变（R2 零新增路由规则）")
    void res_04_lexicon_and_thresholds_untouched() {
        assertEquals(50, RouteAnchors.totalLexicalAnchors(),
                "统计口径：四支意图动词锚总数（R1 终值 49→50，本代必须仍为 50）");
        assertEquals(3, RouteAnchors.WEIGHT_LEXICAL);
        assertEquals(2, RouteAnchors.WEIGHT_FACT);
        assertEquals(4, RouteAnchors.WEIGHT_ACTION);
        assertEquals(4, RouteConfidence.TOP_HIGH);
        assertEquals(2, RouteConfidence.MARGIN_HIGH);
        assertEquals(2, RouteConfidence.TOP_MEDIUM);
        assertEquals(1, RouteConfidence.MARGIN_MEDIUM);
    }

    @Test
    @DisplayName("RE-S-05 每支锚集非空枚数现算未变（防止给某支偷偷补锚）")
    void res_05_per_branch_anchor_counts() {
        assertEquals(14, RouteAnchors.lexicalAnchors(RouteBranch.KNOWLEDGE_QA).size(),
                "统计口径：知识问答支锚枚数");
        assertEquals(13, RouteAnchors.lexicalAnchors(RouteBranch.DEVICE_STATUS).size(),
                "统计口径：设备状态支锚枚数");
        assertEquals(11, RouteAnchors.lexicalAnchors(RouteBranch.TICKET_QUERY).size(),
                "统计口径：工单查询支锚枚数");
        assertEquals(12, RouteAnchors.lexicalAnchors(RouteBranch.TICKET_DRAFT).size(),
                "统计口径：工单草稿支锚枚数");
        assertEquals(List.of(), RouteAnchors.lexicalAnchors(RouteBranch.CLARIFY));
    }

    // ==== 入口侧接管形制 ====

    @Test
    @DisplayName("RE-S-06 入口协作者仍收敛在 4 枚以内，新增位只有派发器")
    void res_06_entry_collaborators_stay_collapsed() {
        List<String> types = new ArrayList<>();
        for (java.lang.reflect.Field field : com.zl.d68.equipment.EquipmentChatService.class
                .getDeclaredFields()) {
            if (field.isSynthetic() || java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            types.add(field.getType().getSimpleName());
        }

        assertTrue(types.contains("WorkflowMainline"), "主链位必须仍在：" + types);
        assertTrue(types.contains("RouteEntryDispatcher"), "R2 接管位必须已装配：" + types);
        // 4→5（D68 F8／DEC-09 甲）：新增的第五枚必须是恢复控制器本身，不接受别的类型——
        // 放宽上限而不钉住新增位的身份，等于把闸拆掉。
        assertTrue(types.contains("WorkflowRecoveryController"),
                "D68 恢复位必须已装配（灰度键控制是否生效，字段本身在位）：" + types);
        assertEquals(5, types.size(), "统计口径：入口实例字段枚数（ML-10-01 上限 5 枚，实=" + types + "）");
    }

    @Test
    @DisplayName("RE-S-07 入口保留前代两参构造（不推翻既有测试与装配形制）")
    void res_07_legacy_constructor_survives() {
        List<String> shapes = new ArrayList<>();
        for (java.lang.reflect.Constructor<?> ctor
                : com.zl.d68.equipment.EquipmentChatService.class.getDeclaredConstructors()) {
            shapes.add(String.join("+", java.util.Arrays.stream(ctor.getParameterTypes())
                    .map(Class::getSimpleName).toList()));
        }

        assertTrue(shapes.contains("WorkflowMainline+ChatHistoryService"),
                "前代两参形制必须保留（R1 的 8 处测试构造点不受影响）：" + shapes);
        assertTrue(shapes.stream().anyMatch(s -> s.contains("RouteEntryDispatcher")),
                "必须存在显式接管形制：" + shapes);
        assertTrue(shapes.stream().anyMatch(s -> s.contains("ObjectProvider")),
                "Spring 装配位必须经 ObjectProvider 取（缺件不炸容器）：" + shapes);
    }

    @Test
    @DisplayName("RE-S-08 入口先路由后主链，且主链调用点在源码里只有一处")
    void res_08_routing_happens_before_mainline_once() throws IOException {
        String code = codeOnly(read(ENTRY_SERVICE_SOURCE));

        assertTrue(code.contains("routeAtEntry"), "入口必须真调路由（R2 P0-1）");
        assertTrue(code.contains("mainline.run"), "既有主链调用必须保留（不推翻现实现）");
        assertEquals(1, count(code, "mainline.run"),
                "主链调用点必须唯一，接管不得造出第二条推进路径");
        assertTrue(code.indexOf("routeAtEntry(") < code.indexOf("mainline.run"),
                "顺序必须是先路由再主链（与 RouteRequest 在册注释的接管差异表一致）");
    }

    @Test
    @DisplayName("RE-S-09 入口零第二套判定：判定件与身份件一律不在入口出现")
    void res_09_entry_carries_no_second_decision_authority() throws IOException {
        String code = codeOnly(read(ENTRY_SERVICE_SOURCE));

        for (String forbidden : List.of("IntentScorer", "RouteAnchors", "RouteAuthorization",
                "RouteConfidence", "AuthContextHolder", "AccessGuard", "PermissionScope",
                "EquipmentInformationExtractor")) {
            assertFalse(code.contains(forbidden),
                    "入口出现判定／身份／抽取权威即造出第二套判据：" + forbidden);
        }
        assertTrue(read(ENTRY_SERVICE_SOURCE).contains("WorkflowMainline.SUPPORTED_SCENES"),
                "场景闸仍取主链单源（R1 纪律未破）");
    }

    @Test
    @DisplayName("RE-S-10 入口与派发件零自取时钟、零调试残留、零直连库面与 web 面")
    void res_10_hygiene_of_new_and_changed_files() throws IOException {
        String dispatcher = codeOnly(read(DISPATCHER_SOURCE));
        String config = codeOnly(read(CONFIG_SOURCE));
        String entry = codeOnly(read(ENTRY_SERVICE_SOURCE));

        for (String source : List.of(dispatcher, config, entry)) {
            for (String forbidden : List.of("System.out", "System.err", "printStackTrace",
                    "TODO", "FIXME", "XXX", "import java.sql", "JdbcTemplate", "RestTemplate",
                    "HttpServletRequest", "@RestController", "org.springframework.jdbc")) {
                assertFalse(source.contains(forbidden), "卫生闸命中：" + forbidden);
            }
        }
        for (String source : List.of(dispatcher, entry)) {
            assertFalse(source.contains("LocalDateTime.now()"), "时间必须来自注入时钟，禁组件内自取墙钟");
            assertFalse(source.contains("System.currentTimeMillis"), "入口与派发件禁自取墙钟");
        }
    }

    @Test
    @DisplayName("RE-S-11 派发件与主链零耦合（不引用 WorkflowMainline，接管不改链）")
    void res_11_dispatcher_is_decoupled_from_mainline() throws IOException {
        String dispatcher = codeOnly(read(DISPATCHER_SOURCE));

        assertFalse(dispatcher.contains("WorkflowMainline"),
                "派发件若引用主链就把判定层与执行层焊死，回滚面变成全链");
        assertTrue(dispatcher.contains("AuthContextHolder"),
                "身份唯一来源必须是在册上下文持有器");
    }

    @Test
    @DisplayName("RE-S-12 装配件的分支目标单源取 RouteCatalogBindings，零自建名单")
    void res_12_dispatch_targets_come_from_single_source() throws IOException {
        String config = codeOnly(read(CONFIG_SOURCE));

        assertTrue(config.contains("RouteCatalogBindings.toolsOf"),
                "分支→工具映射必须复用在册绑定表（禁第二份映射）");
        assertFalse(config.contains("new ToolInvocationRequest(") && config.contains("switch (branch"),
                "装配件不得按分支自建派发逻辑");
        assertTrue(config.contains("isWriteAdmitted"), "写面位必须取目录在册单点");
    }

    @Test
    @DisplayName("RE-S-13 派发器不接收对外 DTO，入参形制只有在册路由件")
    void res_13_dispatcher_signature_surface_is_closed() {
        List<String> parameterTypes = new ArrayList<>();
        for (java.lang.reflect.Method method : RouteEntryDispatcher.class.getDeclaredMethods()) {
            for (Class<?> type : method.getParameterTypes()) {
                parameterTypes.add(type.getSimpleName());
            }
        }

        assertFalse(parameterTypes.contains("ChatRequest"), "对外 DTO 不得成为路由入参");
        assertFalse(parameterTypes.contains("AuthContext"), "身份对象不得成为路由入参");
        assertTrue(parameterTypes.contains("RouteRequest"), "在册路由入参是唯一文本载体");
    }

    @Test
    @DisplayName("RE-S-14 在册样例集条数与歧义清单条数未被 R2 改动")
    void res_14_fixture_rosters_untouched() {
        assertEquals(24, com.zl.d68.workflow.route.RouteFixture.SAMPLES.size(),
                "统计口径：在册样例条数（R1 终值）");
        assertEquals(6, com.zl.d68.workflow.route.RouteFixture.AMBIGUOUS.size(),
                "统计口径：在册歧义／误分类条数");
        assertEquals(5L, com.zl.d68.workflow.route.RouteFixture.clarifySampleCount(),
                "统计口径：兜底轨样例条数（UNSUPPORTED 是出口形制，不改判定名册）");
    }

    private static int count(String source, String token) {
        int index = 0;
        int hits = 0;
        while ((index = source.indexOf(token, index)) >= 0) {
            hits++;
            index += token.length();
        }
        return hits;
    }
}
