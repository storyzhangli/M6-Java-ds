package com.zl.d73.workflow.observ;

import com.zl.d73.logging.AccessLogProperties;
import com.zl.d73.workflow.failure.LoopGuard;
import com.zl.d73.workflow.mainline.MainlinePhase;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.model.WorkflowStage;
import com.zl.d73.workflow.model.WorkflowVerdict;
import com.zl.d73.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * OS 族｜结构闸（恒执行，无库依赖）。
 *
 * <p>本族不测行为，只钉形制：轨册枚数与轴声明、判定键封闭集、机读码归属、
 * 记录守卫的每条抛码、在册敏感清单枚数、以及本代新增源码的禁令面。
 * 目的＝让「以后有人改了轴面/加了键」当场判红，而不是等交付物数字对不上再查
 * （线级 §6：不得把建议级规范升级为强制门禁，也不得把硬约束弱化为警告）。</p>
 */
@DisplayName("OS 族｜可观测与安全面结构闸")
class ObservStructureTest {

    /** 本包 main 源码目录（结构闸扫描范围）。 */
    private static final Path OBS_SRC = Path.of("src", "main", "java", "com", "zl", "d73", "workflow", "observ");

    // ---------- OS-01 ----------

    @Test
    @DisplayName("OS-01 轨册封闭集：9 枚＝直轴 7＋二跳 2，无轴轨为 0，桥接键只在二跳轨出现")
    void trackRosterIsClosed() {
        assertEquals(9, ObservTrack.values().length, "统计口径：ObservTrack 枚举常量枚数");
        assertEquals(7, ObservTrack.directTracks().size(),
                "统计口径：库面自带 trace_id 的轨（run/step/state/tool/route/approval/resume）");
        assertEquals(2, ObservTrack.bridgeTracks().size(),
                "统计口径：须经桥接键反查的轨（draft/recovery），现扫 schema-two-*.sql 得证");
        for (ObservTrack t : ObservTrack.values()) {
            assertFalse(t.table().isEmpty(), "轨 " + t.name() + " 必须声明在册落点");
            assertFalse(t.cnLabel().isEmpty(), "轨 " + t.name() + " 必须声明中文名（交付物渲染用）");
            assertFalse(t.statusAxis().isEmpty(), "轨 " + t.name() + " 必须声明状态轴权威");
            if (t.traceAxis() == ObservTraceAxis.BRIDGE) {
                assertFalse(t.bridgeKey().isEmpty(), "二跳轴轨必须声明桥接列名：" + t.name());
            } else {
                assertEquals("", t.bridgeKey(), "直轴轨的桥接列名必须为空：" + t.name());
            }
        }
    }

    // ---------- OS-02 ----------

    @Test
    @DisplayName("OS-02 耗时轴与序号轴声明和来源串互为充要，禁止有轴无源／有源无轴")
    void axisSourcesMatchBearingFlags() {
        for (ObservTrack t : ObservTrack.values()) {
            assertEquals(t.durationSource().isEmpty(), !t.durationBearing(),
                    "轨 " + t.name() + " 的耗时轴与来源串必须同真假");
            assertEquals(t.sequenceSource().isEmpty(), !t.sequenceBearing(),
                    "轨 " + t.name() + " 的序号轴与来源串必须同真假");
        }
        assertEquals(List.of("RUN", "STEP", "STATE", "TOOL", "RESUME"), durationBearingNames(),
                "统计口径：带耗时轴的轨名序（现扫列面：started_at/finished_at 或 elapsedMillis 或 claimed_at→finished_at）");
        assertEquals(List.of("STEP", "STATE", "TOOL", "RESUME", "RECOVERY"), sequenceBearingNames(),
                "统计口径：带序号轴的轨名序（step_seq/attempt_count/attempt_no）");
        assertEquals(0, ObservTrack.RECOVERY.durationSource().length(),
                "恢复轨库面只有 decided_at 单点戳与 budget_remained_ms（预算余额非耗时），必须无耗时轴");
    }

    private static List<String> durationBearingNames() {
        List<String> out = new ArrayList<>();
        for (ObservTrack t : ObservTrack.values()) {
            if (t.durationBearing()) {
                out.add(t.name());
            }
        }
        return out;
    }

    private static List<String> sequenceBearingNames() {
        List<String> out = new ArrayList<>();
        for (ObservTrack t : ObservTrack.values()) {
            if (t.sequenceBearing()) {
                out.add(t.name());
            }
        }
        return out;
    }

    // ---------- OS-03 ----------

    @Test
    @DisplayName("OS-03 用户轴列面事实：只有运行台账与状态机两表带 user_id 列")
    void userColumnTrackSetIsExact() {
        List<String> withUser = new ArrayList<>();
        for (ObservTrack t : ObservTrack.values()) {
            if (t.carriesUserColumn()) {
                withUser.add(t.name());
            }
        }
        assertEquals(List.of("RUN", "STATE"), withUser,
                "统计口径：schema-two-*.sql 现扫 user_id 列命中的轨（其余轨落用户值即 USER_COLUMN_FOREIGN 判红）");
    }

    // ---------- OS-04 ----------

    @Test
    @DisplayName("OS-04 判定键封闭集 11 枚，且 codesOf 把 18 枚机读码全数归属、无重无漏")
    void verdictKeysOwnEveryFindingCode() {
        assertEquals(11, WorkflowObservationLedger.VERDICT_KEYS.size(),
                "统计口径：VERDICT_KEYS 枚数（基线 10 ＋ R1 增 SOURCE_SEPARATION）");
        Set<ObservFinding.Code> owned = new LinkedHashSet<>();
        for (String key : WorkflowObservationLedger.VERDICT_KEYS) {
            List<ObservFinding.Code> codes = WorkflowObservationLedger.codesOf(key);
            assertFalse(codes.isEmpty() && !"TRACE_FORM".equals(key),
                    "判定键 " + key + " 不得无主码（TRACE_FORM 为形态统计键，无码属设计）");
            for (ObservFinding.Code c : codes) {
                assertTrue(owned.add(c), "机读码 " + c.name() + " 被两枚判定键重复归属");
            }
        }
        assertEquals(ObservFinding.Code.values().length, owned.size(),
                "统计口径：归属码枚数须等于枚举枚数 " + ObservFinding.Code.values().length + "，实=" + owned.size());
        assertThrows(IllegalArgumentException.class,
                () -> WorkflowObservationLedger.codesOf("MADE_UP_KEY"),
                "未在册判定键必须抛 WF_OBS_REJECT_VERDICT_KEY（禁运行时自增键）");
    }

    // ---------- OS-05 ----------

    @Test
    @DisplayName("OS-05 机读码 18 枚：前缀统一 WF_OBS_、码名唯一、严重级三级皆有")
    void findingCodesAreMachineReadable() {
        Set<String> codes = new LinkedHashSet<>();
        int block = 0;
        int warn = 0;
        int info = 0;
        for (ObservFinding.Code c : ObservFinding.Code.values()) {
            assertTrue(c.machineCode().startsWith("WF_OBS_"),
                    "机读码前缀必须为 WF_OBS_，实=" + c.machineCode());
            assertTrue(codes.add(c.machineCode()), "机读码重复：" + c.machineCode());
            assertNotNull(c.severity(), "机读码必须带严重级：" + c.name());
            assertFalse(c.severity().cnLabel().isEmpty(), "严重级必须带中文名：" + c.severity().name());
        }
        for (ObservFinding.Code c : ObservFinding.Code.values()) {
            switch (c.severity()) {
                case BLOCK -> block++;
                case WARN -> warn++;
                case INFO -> info++;
            }
        }
        assertEquals(18, ObservFinding.Code.values().length,
                "统计口径：ObservFinding.Code 枚数（基线 16 ＋ R1 来源分离 2 枚）");
        assertEquals(11, block, "统计口径：BLOCK 级码枚数（现算枚举声明序逐枚计数，基线 10＋SOURCE_MIXED）");
        assertEquals(5, warn, "统计口径：WARN 级码枚数（基线 4＋SOURCE_FIXTURE_ONLY）");
        assertEquals(2, info, "统计口径：INFO 级码枚数");
        assertEquals(3, ObservFinding.Severity.values().length, "统计口径：严重级枚数");
        // R1：真实/夹具分离码必须一硬一软——混装会误判真实面，仅夹具是口径问题而非安全破口。
        assertEquals(ObservFinding.Severity.BLOCK, ObservFinding.Code.SOURCE_MIXED.severity(),
                "同轨混装真实与夹具记录必须打红，否则 AC-R1-5 的'分栏统计'可被夹具冒充蒙过");
        assertEquals(ObservFinding.Severity.WARN, ObservFinding.Code.SOURCE_FIXTURE_ONLY.severity(),
                "真实臂内某轨仅有夹具只打黄，避免把历史夹具口径整面打红");
    }

    // ---------- OS-06 ----------

    @Test
    @DisplayName("OS-06 记录守卫逐枚抛码：轴不符、直轴空 trace、租户空、步骤空、耗时与序号伪造或缺失、状态空")
    void recordGuardsRejectEveryViolation() {
        String trace = ObservFixtures.hex32("guard-trace");
        IllegalArgumentException axis = assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.DRAFT, trace, ObservTraceAxis.DIRECT, "R", "T", "",
                        "s", ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "轨轴与声明不符必须拒收");
        assertTrue(axis.getMessage().startsWith("WF_OBS_REJECT_AXIS"), "实=" + axis.getMessage());

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.RUN, "", ObservTraceAxis.DIRECT, "R", "T", "",
                        "s", 1L, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "直轴轨禁匿名 TraceId").getMessage().startsWith("WF_OBS_REJECT_TRACE_BLANK"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT, "R", " ", "",
                        "s", 1L, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "租户空必须拒收").getMessage().startsWith("WF_OBS_REJECT_IDENTITY_BLANK"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT, "R", "T", "",
                        " ", 1L, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "步骤名空必须拒收").getMessage().startsWith("WF_OBS_REJECT_STEP_NAME"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT, "R", "T", "",
                        "s", -5L, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "负耗时必须拒收").getMessage().startsWith("WF_OBS_REJECT_DURATION"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT, "R", "T", "",
                        "s", ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "带耗时轴的轨不得用占位绕过").getMessage().startsWith("WF_OBS_REJECT_DURATION_MISSING"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.ROUTE, trace, ObservTraceAxis.DIRECT, "", "T", "",
                        "s", 5L, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "无耗时轴的轨不得伪造耗时").getMessage().startsWith("WF_OBS_REJECT_DURATION_FOREIGN"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.STEP, trace, ObservTraceAxis.DIRECT, "R", "T", "",
                        "s", 5L, 0, "S", "", true, true),
                "序号 <1 必须拒收").getMessage().startsWith("WF_OBS_REJECT_SEQUENCE"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.STEP, trace, ObservTraceAxis.DIRECT, "R", "T", "",
                        "s", 5L, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                "带序号轴的轨不得占位绕过").getMessage().startsWith("WF_OBS_REJECT_SEQUENCE_MISSING"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.APPROVAL, trace, ObservTraceAxis.DIRECT, "", "T", "",
                        "s", ObservRecord.NO_DURATION, 1, "S", "", true, true),
                "无序数轴的轨不得伪造序号").getMessage().startsWith("WF_OBS_REJECT_SEQUENCE_FOREIGN"));

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT, "R", "T", "",
                        "s", 1L, ObservRecord.NO_SEQUENCE, " ", "", true, true),
                "状态码空必须拒收").getMessage().startsWith("WF_OBS_REJECT_STATUS_BLANK"));

        ObservRecord nullSafe = new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT, null, "T",
                null, "s", 1L, null == null ? ObservRecord.NO_SEQUENCE : 0, "S", null, true, true);
        assertEquals("", nullSafe.runId(), "runId 为 null 归一为空串（对齐库面 NO_ID）");
        assertEquals("", nullSafe.userId(), "userId 为 null 归一为空串");
        assertEquals(ObservRecord.NO_FAILURE, nullSafe.failureCode(), "failureCode 为 null 归一为空串");
        assertFalse(nullSafe.failed(), "空串失败码视为无失败");
    }

    // ---------- OS-07 ----------

    @Test
    @DisplayName("OS-07 TraceId 形态四态判定与注入字符拒收（含 CR/LF/空白/分号/中文）")
    void traceShapeIsClassifiedAndForeignRejected() {
        assertEquals(ObservRecord.TraceShape.HEX32, ObservFixtures.traceA().get(0).traceShape(),
                "本代自生形态应为 32 位小写十六进制");
        ObservRecord prefixed = new ObservRecord(ObservTrack.RUN, "REQ-0123456789abcdef",
                ObservTraceAxis.DIRECT, "R", "T", "", "s", 1L, ObservRecord.NO_SEQUENCE, "S", "", true, true);
        assertEquals(ObservRecord.TraceShape.PREFIXED, prefixed.traceShape());
        ObservRecord loose = new ObservRecord(ObservTrack.RUN, "abc_123-XYZ", ObservTraceAxis.DIRECT,
                "R", "T", "", "s", 1L, ObservRecord.NO_SEQUENCE, "S", "", true, true);
        assertEquals(ObservRecord.TraceShape.LOOSE, loose.traceShape());
        for (String evil : List.of("a b", "a\tb", "a\nb", "a\rb", "a;b", "oké", " trace", "trace ")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new ObservRecord(ObservTrack.RUN, evil, ObservTraceAxis.DIRECT, "R", "T", "",
                            "s", 1L, ObservRecord.NO_SEQUENCE, "S", "", true, true),
                    "非法 TraceId 必须在构造期拒收：" + evil.replace("\n", "\\n").replace("\r", "\\r"));
        }
        assertTrue(ObservRecord.TRACE_HEX32.matcher(ObservFixtures.TRACE_A).matches(),
                "夹具 TraceId 必须过在册 HEX32 形制");
        assertTrue(LoopGuard.CHAIN_ID_PATTERN.matcher(ObservFixtures.CHAIN_B).matches(),
                "夹具链号必须过在册 WFC-＋32hex 形制");
    }

    // ---------- OS-08 ----------

    @Test
    @DisplayName("OS-08 本包源码禁令面：零调度器、零消息队列、零 DDL、零新建表名（先剥注释与字符串）")
    void newSourceCarriesNoForbiddenConstructs() throws IOException {
        assertTrue(Files.isDirectory(OBS_SRC), "统计口径：结构闸扫描范围必须存在，实=" + OBS_SRC.toAbsolutePath());
        List<String> hits = new ArrayList<>();
        List<Path> files;
        try (var s = Files.list(OBS_SRC)) {
            files = s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        assertEquals(16, files.size(),
                "统计口径：本代 main 新增件数（workflow.observ 包基线 10 件＋R1 新增 6 件："
                        + "ObservSource／ObservationFailureLedger／RuntimeObservationAdapter／"
                        + "WorkflowObservationQueryService／WorkflowObservationConfiguration／"
                        + "WorkflowObservationController；现扫非引用历史数字）");
        for (Path p : files) {
            String code = stripNonCode(Files.readString(p, StandardCharsets.UTF_8));
            for (String forbidden : List.of("@Scheduled", "@EnableScheduling", "ScheduledExecutorService",
                    "new Thread(", "ExecutorService", "MessageQueue", "RabbitTemplate", "KafkaTemplate",
                    "JmsTemplate", "CREATE TABLE", "ALTER TABLE", "DROP TABLE", "TRUNCATE TABLE",
                    "@Insert", "@Select", "@Update", "java.sql.", "javax.sql.", "JdbcTemplate")) {
                if (code.contains(forbidden)) {
                    hits.add(p.getFileName() + " 命中禁用形制：" + forbidden);
                }
            }
        }
        assertEquals(List.of(), hits, "本代主题为可观测与安全，按 DEC-03／DEC-09 零新表零 DDL 零调度零 MQ 零直连库；实=" + hits);
    }

    // ---------- OS-09 ----------

    @Test
    @DisplayName("OS-09 在册脱敏配置枚数锁定：敏感头 11（R1 扩列）／敏感字段 15／精确字段 6，占位符与截断上界同轴")
    void maskingDefaultsAreLockedToInBookValues() {
        AccessLogProperties props = new AccessLogProperties();
        assertEquals(11, props.getSensitiveHeaders().size(),
                "统计口径：sensitiveHeaders 枚数（基线 7 ＋ R1 按任务书 P0-2 补入 apikey／api-key／password／token 四枚）");
        assertTrue(props.getSensitiveHeaders().containsAll(
                        List.of("apikey", "api-key", "password", "token")),
                "R1 扩列成员逐项在场，缺一即视为脱敏面回退：" + props.getSensitiveHeaders());
        assertEquals(15, props.getSensitiveFields().size(), "统计口径：sensitiveFields 枚数（现读源码清单）");
        assertEquals(6, props.getSensitiveExactFields().size(), "统计口径：sensitiveExactFields 枚数");
        assertEquals("*****", props.getMaskText());
        assertEquals(2048, props.getMaxPayloadLength());
        assertEquals(64, props.getRequestIdMaxLength());
        assertEquals("X-Request-Id", props.getRequestIdHeader());
        assertEquals("X-Trace-Id", props.getTraceIdHeader());
        assertTrue(props.isEnabled() && props.isIncludeHeaders() && props.isIncludeRequestBody()
                && props.isIncludeResponseBody() && props.isIncludeMethodArgs(),
                "在册开箱值：访问日志与正文记录默认开启（脱敏与截断由 LogMaskingUtils 兜底）");
        assertEquals(List.of("/error", "/favicon.ico"), props.getExcludePaths());
        MaskingProbe probe = MaskingProbe.onDefaults();
        assertEquals(Map.of("sensitiveHeaders", 11, "sensitiveFields", 15, "sensitiveExactFields", 6),
                probe.listSizes(), "探针报告的枚数必须与在册配置同值（禁两处各自硬编码）");
    }

    // ---------- OS-10 ----------

    @Test
    @DisplayName("OS-10 状态轴权威封闭枚举枚数现算：节点 8／相位 5／运行态 8／阶段 18／结论 6／失败码 18")
    void statusAxisEnumsAreCountedNotAssumed() {
        assertEquals(8, WorkflowNode.values().length, "统计口径：WorkflowNode 枚数");
        assertEquals(5, MainlinePhase.values().length, "统计口径：MainlinePhase 枚数");
        assertEquals(8, WorkflowRunState.values().length, "统计口径：WorkflowRunState 枚数");
        assertEquals(18, WorkflowStage.values().length, "统计口径：WorkflowStage 枚数");
        assertEquals(6, WorkflowVerdict.values().length, "统计口径：WorkflowVerdict 枚数");
        assertEquals(18, WorkflowFailureCode.values().length, "统计口径：WorkflowFailureCode 枚数");
    }

    // ---------- OS-11 ----------

    @Test
    @DisplayName("OS-11 轮数上界单源：账本上界等于 LoopGuard.CHAIN_REDRIVE_CAP＋1，禁本代自定阈值")
    void roundBoundIsSingleSourced() {
        assertEquals(LoopGuard.CHAIN_REDRIVE_CAP + 1, WorkflowObservationLedger.CHAIN_ATTEMPT_BOUND,
                "统计口径：链重驱允许尝试数＝cap＋1（cap 现读 LoopGuard）");
        assertEquals(1, LoopGuard.CHAIN_REDRIVE_CAP, "在册默认重驱上限为 1（改动即红，须同步交付物）");
        assertEquals(1, LoopGuard.FIRST_ATTEMPT, "首尝试号在册为 1，与 step_seq 起始同轴");
        assertEquals(2, WorkflowObservationLedger.CHAIN_ATTEMPT_BOUND,
                "推导值：允许尝试数＝cap＋1；上界单源来自 LoopGuard，禁本代自定阈值");
    }

    // ---------- OS-12 ----------

    @Test
    @DisplayName("OS-12 交付物表头与记录渲染列数一致（样例 13 列／轨迹 8 列／审计 6 列／脱敏 6 列）")
    void renderHeadersAlignWithRowWidth() {
        assertEquals(13, ObservationSample.COLUMNS.size(),
                "统计口径：样例表头列数（基线 12 列＋R1 末列“来源”）");
        assertEquals(14, ObservationSample.headerRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：表头竖线数＝列数＋1（13 列＝14 竖线）");
        assertEquals(14, ObservationSample.separatorRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：分隔行竖线数须与表头同值");
        assertEquals(14, ObservFixtures.traceA().get(0).toRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：单行渲染竖线数＝列数＋1（表头与行不同构即交付物错列）");
        assertEquals(9, EventStateTrace.headerRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：轨迹表头列数（seq／事件／步骤／前态／后态／耗时／结论／失败＝8 列）");
        assertEquals(7, SecurityAuditCase.headerRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：审计册表头列数（用例／轴／名称／期望／实算／判定＝6 列）");
        assertEquals(7, MaskingProbe.headerRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：脱敏探针表头列数（取样／轴／输出／截断／单行／判定＝6 列）");
        assertEquals(9, EventStateTrace.separatorRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：轨迹分隔行竖线数");
        assertEquals(7, SecurityAuditCase.separatorRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：审计册分隔行竖线数");
        assertEquals(7, MaskingProbe.separatorRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：脱敏探针分隔行竖线数");
    }

    /**
     * 单趟字符扫描剥除块注释、行注释、字符串与字符字面量（线级 §5＋D72 死路②）。
     *
     * <p>不用正则：javadoc 里的 {@code @Scheduled} 与注释里的「队列」二字
     * 会让正则版产生假命中。</p>
     */
    private static String stripNonCode(String src) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                int end = src.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                out.append(' ');
            } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                int end = src.indexOf('\n', i);
                i = end < 0 ? n : end;
            } else if (c == '"') {
                i++;
                while (i < n && src.charAt(i) != '"') {
                    i += src.charAt(i) == '\\' ? 2 : 1;
                }
                i++;
                out.append("\"STR\"");
            } else if (c == '\'') {
                i++;
                while (i < n && src.charAt(i) != '\'') {
                    i += src.charAt(i) == '\\' ? 2 : 1;
                }
                i++;
                out.append("'CHR'");
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** 暴露给同族其它测试复用的在册集长度自检（防枚举被误删）。 */
    static Set<String> nodeNames() {
        Set<String> out = new LinkedHashSet<>();
        for (WorkflowNode n : WorkflowNode.values()) {
            out.add(n.name());
        }
        return out;
    }
}
