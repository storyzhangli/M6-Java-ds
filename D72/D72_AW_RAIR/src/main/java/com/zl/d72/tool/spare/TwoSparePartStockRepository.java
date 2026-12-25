package com.zl.d72.tool.spare;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

/**
 * 备件库存仓储（档① 唯一表面载体；P0-2 存在性探测闸 + Phase 1 只读查询面）。
 *
 * <p>命名合规（R2.2/§7.6/D-12/F20）：表名 {@code two_} 前缀、无代际号、以
 * {@code static final} 常量集中定义（对齐 TwoVectorChunkRepository 既有范式），
 * 禁散写字符串；历史 {@code d72_table_*} 表名保持原样且不为其新建（A5 废止）。</p>
 *
 * <p>P0-2 铁律：进入表格档前必须先 {@link #tableExists()} 探测——"表不存在"
 * 若被吞成业务空集，即需求②要防的"异常伪装成无库存"。探测唯一合法数据源为
 * {@code information_schema.tables}，只读、零 DDL/DML。</p>
 *
 * <p>投影纪律（D-15）：{@code STOCK_COLUMNS} <b>不含</b> {@code updated_at}
 * 与 {@code created_at}——行写入时间仅审计用途，禁流入任何工具视图；
 * 库存时间唯一合法载体＝{@code data_as_of}。</p>
 *
 * <p>夹具纪律（D-13④）：{@code insertFixture/deleteFixtures} 仅供测试 IT 使用，
 * 主键/编码统一 {@code two-fixture-} 前缀，清理按前缀，用后 count 对账归零；
 * 生产链路（适配器）只调用 SELECT 面。</p>
 */
public class TwoSparePartStockRepository {

    /** 本轮唯一新建表（A2 已建，0900_ai_ci/0 行；禁第二张，D-13）。 */
    public static final String STOCK_TABLE = "two_spare_part_stock";

    /** 夹具行前缀（清理与对账的唯一判据，D-13④）。 */
    public static final String FIXTURE_PREFIX = "two-fixture-";

    /** 存在性探测 SQL（P0-2 闸；DATABASE() 跟随当前连接 schema，禁硬编码库名）。 */
    static final String PROBE_SQL = "SELECT COUNT(*) FROM information_schema.tables"
            + " WHERE table_schema = DATABASE() AND table_name = ?";

    /**
     * 工具视图合法投影列（D-15：无 updated_at/created_at；NULL 语义原样保留，
     * stock_quantity 的 NULL＝无源与 0＝确实无货在库面即已分离）。public 供
     * 跨包守卫断言（SpareStaleDataTest/SpareFieldWhitelistTest 结构防呆臂）。
     */
    public static final String STOCK_COLUMNS = "id, part_code, part_name, device_model,"
            + " stock_quantity, stock_unit, data_as_of, source_ref,"
            + " tenant_id, dept_id, device_id, record_hash";

    /** 只读投影查询（谓词参数化；表名为编译期常量，无注入面）。 */
    static final String SELECT_BY_ID = "SELECT " + STOCK_COLUMNS + " FROM " + STOCK_TABLE
            + " WHERE id = ?";
    static final String SELECT_BY_MODEL_OR_KEYWORD = "SELECT " + STOCK_COLUMNS + " FROM "
            + STOCK_TABLE
            + " WHERE (device_model = ? OR part_code LIKE ? OR part_name LIKE ?)"
            + " ORDER BY id LIMIT ?";

    private final JdbcTemplate jdbcTemplate;

    public TwoSparePartStockRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 表格档入口探测：false → 调用方必须落档②/③（TOOL_DATA_UNAVAILABLE 语义），
     * 禁在缺失表上执行任何业务 SQL，禁把 false 解读为"无库存"（KP2/KP3）。
     */
    public boolean tableExists() {
        return probeTable(STOCK_TABLE);
    }

    /** 通用只读存在性探测（P0-2 同式；供历史表格轨 d72_table_* 的档位判定复用）。 */
    public boolean probeTable(String tableName) {
        Integer hits = jdbcTemplate.queryForObject(PROBE_SQL, Integer.class, tableName);
        return hits != null && hits > 0;
    }

    /** 详情面按行 id 取真值（partRef=TBL-n#m 的 n）；行缺失返回空列表（≠表缺失）。 */
    public List<Map<String, Object>> queryById(long id) {
        return jdbcTemplate.queryForList(SELECT_BY_ID, id);
    }

    /**
     * 检索面按型号/关键字取真值（型号精确等值，编码/名称 LIKE 包含；上限由
     * 调用方给硬顶，service 侧 maxResultItems 再截——谓词前移后权限过滤在此后、
     * 截断前，KP4）。
     */
    public List<Map<String, Object>> queryByModelOrKeyword(String deviceModel, String partKeyword,
                                                           int limit) {
        String like = "%" + (partKeyword == null ? "" : partKeyword) + "%";
        return jdbcTemplate.queryForList(SELECT_BY_MODEL_OR_KEYWORD,
                deviceModel == null ? "" : deviceModel, like, like, limit);
    }

    // ── 以下三法仅测试 IT 面（D-13④；生产适配器链路零调用，静态守卫用例锁边界）──

    /** 夹具行插入（列名→值；调用方保证 part_code 带 two-fixture- 前缀）。 */
    public int insertFixture(Map<String, Object> row) {
        StringBuilder cols = new StringBuilder();
        StringBuilder marks = new StringBuilder();
        Object[] values = new Object[row.size()];
        int i = 0;
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (i > 0) {
                cols.append(", ");
                marks.append(", ");
            }
            cols.append(e.getKey());
            marks.append('?');
            values[i++] = e.getValue();
        }
        return jdbcTemplate.update("INSERT INTO " + STOCK_TABLE + " (" + cols + ") VALUES ("
                + marks + ")", values);
    }

    /** 夹具清理（按前缀，D-13④：禁无条件 DELETE 全表——历史数据保护）。 */
    public int deleteFixtures() {
        return jdbcTemplate.update("DELETE FROM " + STOCK_TABLE + " WHERE part_code LIKE ?",
                FIXTURE_PREFIX + "%");
    }

    /** 表内总行数（IT 用后对账：夹具清理后应回到清理前的基线值）。 */
    public long countAll() {
        Long n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + STOCK_TABLE, Long.class);
        return n == null ? 0 : n;
    }
}
