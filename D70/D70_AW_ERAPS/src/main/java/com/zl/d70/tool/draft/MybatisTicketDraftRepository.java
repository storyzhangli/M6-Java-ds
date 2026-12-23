package com.zl.d70.tool.draft;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d70.tool.draft.TicketDraftDecision;
import com.zl.d70.tool.draft.TicketDraftIdempotencyPolicy;
import com.zl.d70.tool.draft.TicketDraftRepository;
import com.zl.d70.tool.draft.TicketDraftStatus;
import com.zl.d70.tool.draft.TwoTicketDraftPO;
import com.zl.d70.tool.draft.mapper.TwoTicketDraftMapper;
import com.zl.d70.tool.port.DataUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.LongAdder;

/**
 * 工单草稿仓储的真库实现（任务书 §7.1 N7、§3.1 写面先例修正形态）。
 *
 * <p><b>正确性落点声明（§6.1，本类最重要的一句话）</b>：
 * 「同键不产生第二行」<b>不靠</b>本类第 1 步 {@code check} 的运气，而靠
 * {@code uk_two_ticket_draft_key} 的唯一约束。check 只是把常见重复变成一次便宜的回读；
 * 并发下两条同键请求会双双穿过 check（此刻都查不到行），第二条必须被
 * {@code DuplicateKeyException} 挡下——所以第 3、4 步才是语义本体。</p>
 *
 * <p>由此产生一条<b>反直觉但必须遵守</b>的纪律：返回值<b>不得作为「本次是否新建」的唯一
 * 判据源</b>，新建/复用之分必须同时落到诊断计数，否则并发族只断言返回值就会退化成
 * 任务书 §9.2 否决线 3 所说的「没有异常抛出 ≠ 库里只有一行」。</p>
 *
 * <p><b>写面清单（ 起）</b>：{@code insertReturningExisting}（仅 INSERT，同 D51）与
 * {@code updateStatusIfPending}（唯一窄 CAS，WHERE 前置态硬编码，D-01 已批的流转面）。
 * <b>本类依旧无 delete/saveOrUpdate 方法</b>——D51 反射测试臂锁死的「无 update 面」在
 * 改判为「update 面存在且仅剩 CAS 一条窄轴」（任务书 §5.1 前代测试件处置 a 路线：
 * 语义不变、判据换轴）。{@code BaseMapper} 继承来的其余写方法在本类内零调用点。</p>
 */
@Repository
public class MybatisTicketDraftRepository implements TicketDraftRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisTicketDraftRepository.class);

    /** MySQL 重复键错误号（SQLState 23000），§7.4 注 2 与 T3-5 的判定值。 */
    public static final int MYSQL_DUPLICATE_ENTRY = 1062;

    /** 约束类 SQLState（SQL Standard：integrity constraint violation）。 */
    public static final String SQLSTATE_INTEGRITY = "23000";

    private final TwoTicketDraftMapper mapper;

    // ==== 诊断计数（范式同 ToolBudgetGuard.rejectedTotal()：内存态、重启归零、不进台账） ====
    // 必须用 LongAdder：并发族的正确性不依赖这些计数，但它们的<b>读数</b>要能充当
    // 「第 3 步真的被执行过」的证明面；普通 long++ 在 N 路并发下会丢数，
    // 丢数即等于「分支未命中」的假阴性（任务书 §9.2 否决线 2）。

    /** 第 1 步 check 命中既有行的次数（便宜路径）。 */
    private final LongAdder checkHit = new LongAdder();
    /** 真正执行 INSERT 且影响行数为 1 的次数（＝本进程新建草稿次数）。 */
    private final LongAdder inserted = new LongAdder();
    /** 撞唯一键被 {@link DuplicateKeyException} 挡下的次数（＝库层保护真正生效次数）。 */
    private final LongAdder duplicateCaught = new LongAdder();
    /** 撞键后回读为空／影响行数异常的次数（理论不应出现，出现即库层异常，必须可见）。 */
    private final LongAdder readBackEmpty = new LongAdder();

    /** CAS 生效累计影响行数（T5「胜方恰 1」的进程内证明面；诊断用，不进台账）。 */
    private final LongAdder casWin = new LongAdder();

    public MybatisTicketDraftRepository(TwoTicketDraftMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper 不得为空");
    }

    /**
     * 第 1 步／第 4 步共用的回读：只按幂等键取行。
     *
     * <p>租户轴不在此重复拼装：{@code idempotencyKey} 的构成已含 {@code tenantId}
     * （§6.2-1），且本表唯一键为单列，故「按全轮唯一键检索」与「租户内检索」在本代等价。
     * 该等价性是否需要再加一道库层 {@code eq(tenantId)} 见 ADR 第 6 节
     * （任务书 §14 D-07 已批：Java 层身份校验为主，库层策略留待 ADR 记录）。</p>
     */
    @Override
    public TwoTicketDraftPO findByKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("回读禁以空键检索（空键会命中全表首行）");
        }
        LambdaQueryWrapper<TwoTicketDraftPO> query = Wrappers.<TwoTicketDraftPO>lambdaQuery()
                .eq(TwoTicketDraftPO::getIdempotencyKey, idempotencyKey)
                .orderByAsc(TwoTicketDraftPO::getId);
        List<TwoTicketDraftPO> rows = mapper.selectList(query);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 幂等插入四步（check → insert → catch → read-back）。
     *
     * <p>与四态表的对应（任务书 §6.3）：</p>
     * <ul>
     * <li>同键已有行（无论来自 check 还是 read-back）→ {@code reused=true}，
     *     <b>不抛</b>——重复不是错误，返回同一份即成功；</li>
     * <li>插入成功 → {@code created}；</li>
     * <li>撞键后回读为空／影响行数异常 → 抛 {@link DataUnavailableException}
     *     （由 service 既有映射落 {@code TOOL_DATA_UNAVAILABLE}，禁新码）。</li>
     * </ul>
     */
    @Override
    public TicketDraftDecision insertReturningExisting(TwoTicketDraftPO po) {
        Objects.requireNonNull(po, "草稿行不得为空");
        String key = po.getIdempotencyKey();
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("幂等键不得为空（空键会使唯一约束退化为 NULL 多重共存）");
        }
        if (po.getDraftId() == null || !po.getDraftId().equals(TicketDraftIdempotencyPolicy.draftIdOf(key))) {
            throw new IllegalArgumentException("draftId 必须由幂等键派生（§7.4 注 2），禁外部传入任意标识");
        }

        TwoTicketDraftPO existing = findByKey(key);
        if (existing != null) {
            checkHit.increment();
            LOG.info("ticket-draft 幂等命中（check 路径）key={} draftId={} 既有状态={} 既有桶={} 正文不入日志",
                    key, existing.getDraftId(), existing.getStatus(), existing.getFaultWindowBucket());
            return TicketDraftDecision.reused(existing.getDraftId(), TicketDraftIdempotencyPolicy.KEY_PREFIX);
        }

        try {
            int affected = mapper.insert(po);
            if (affected != 1) {
                // 影响行数非 1 不可推断为成功：§9.4-4「建表成功≠数据可查」的写面对偶
                readBackEmpty.increment();
                LOG.error("ticket-draft 插入影响行数异常 affected={} key={}（按不可确认处理，禁返回成功）",
                        affected, key);
                throw new DataUnavailableException(
                        "草稿插入影响行数异常（实测=" + affected + "），无法确认单行语义");
            }
            inserted.increment();
            LOG.info("ticket-draft 新建草稿 draftId={} 桶={} 状态={}（正文不入日志）",
                    po.getDraftId(), po.getFaultWindowBucket(), po.getStatus());
            return TicketDraftDecision.created(po.getDraftId(), TicketDraftIdempotencyPolicy.KEY_PREFIX);
        } catch (DuplicateKeyException e) {
            duplicateCaught.increment();
            // §7.4 注 2：必须留一条「真实 DuplicateKeyException 被捕获」的日志作为约束生效证据。
            // 只打键与错误号（键是单向摘要，不含正文/PII），禁打印 symptomSummary。
            LOG.warn("ticket-draft 撞唯一约束（同键并发，属预期保护路径，非失败）key={} error={} sqlState={} 约束原文={}",
                    key, errorCode(e), sqlState(e), constraintText(e));
            TwoTicketDraftPO back = findByKey(key);
            if (back == null) {
                readBackEmpty.increment();
                LOG.error("ticket-draft 撞键后回读为空（禁返回 null、禁伪装命中）key={} error={} cause={}",
                        key, errorCode(e), e.getMessage());
                throw new DataUnavailableException(
                        "同键草稿撞约束后回读为空，无法确认唯一既有行（并发删除或库层异常）：cause="
                                + e.getMessage());
            }
            return TicketDraftDecision.reused(back.getDraftId(), TicketDraftIdempotencyPolicy.KEY_PREFIX);
        }
    }

    @Override
    public long countByKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("计数禁以空键检索");
        }
        Long count = mapper.selectCount(Wrappers.<TwoTicketDraftPO>lambdaQuery()
                .eq(TwoTicketDraftPO::getIdempotencyKey, idempotencyKey));
        return count == null ? 0L : count;
    }

    // ==== 诊断读数（单测与并发族断言面；不进台账、不进视图） ====

    public long checkHitCount() {
        return checkHit.sum();
    }

    public long insertedCount() {
        return inserted.sum();
    }

    /**
     * 真实撞键被库层挡下的次数——§9.3「read-back 分支被命中」的唯一证明面。
     *
     * <p>并发族若本值为 0，说明所有请求都走了第 1 步 check（即串行假并发），
     * 该臂必须判 <b>PARTIAL</b> 而非 PASS（任务书 §9.2 否决线 1「线程复用的串行假并发」）。</p>
     */
    public long duplicateCaughtCount() {
        return duplicateCaught.sum();
    }

    public long readBackEmptyCount() {
        return readBackEmpty.sum();
    }

    /**
     * CAS 抢审（任务书 §5.2，A8）：影响行数即胜负，1=生效、0=已被裁决/非待审。
     *
     * <p>WHERE 三条件缺一不可：{@code draft_id} 定位、{@code tenant_id} 归属轴
     * （跨租户=不可见，I7 与不存在同型）、{@code status='PENDING_APPROVAL'} 前置态。
     * {@code updated_at} 交给库层 {@code ON UPDATE CURRENT_TIMESTAMP(6)}，Java 不重复
     * 设值（单一时钟权威，D51 DDL 注 3）。</p>
     */
    @Override
    public int updateStatusIfPending(String draftId, String tenantId, TicketDraftStatus target) {
        if (draftId == null || draftId.isBlank() || tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("CAS 必填 draftId/tenantId（空轴会扩大 UPDATE 命中面）");
        }
        if (target != TicketDraftStatus.APPROVED && target != TicketDraftStatus.REJECTED) {
            throw new IllegalArgumentException("CAS 目标态仅允许 APPROVED/REJECTED（实测=" + target
                    + "；PENDING_APPROVAL 自环与 EXPIRED 落库同为违令）");
        }
        int affected = mapper.update(null, Wrappers.<TwoTicketDraftPO>lambdaUpdate()
                .set(TwoTicketDraftPO::getStatus, target.name())
                .eq(TwoTicketDraftPO::getDraftId, draftId)
                .eq(TwoTicketDraftPO::getTenantId, tenantId)
                .eq(TwoTicketDraftPO::getStatus, TicketDraftStatus.PENDING_APPROVAL.name()));
        casWin.add(affected);
        return affected;
    }

    /** CAS 生效累计行数（诊断面；T5 断言「胜方恰 1」的进程内证明）。 */
    public long casWinCount() {
        return casWin.sum();
    }

    private static String sqlState(Throwable e) {
        SQLException sql = sqlOf(e);
        return sql == null ? "n/a" : String.valueOf(sql.getSQLState());
    }

    private static Integer errorCode(Throwable e) {
        SQLException sql = sqlOf(e);
        return sql == null ? null : sql.getErrorCode();
    }

    private static String constraintText(Throwable e) {
        SQLException sql = sqlOf(e);
        String msg = sql == null ? e.getMessage() : sql.getMessage();
        return msg == null ? "n/a" : msg.replace('\n', ' ').replace('\r', ' ');
    }

    /** cause 链最多下探 8 层（防自引用 cause 死循环）。 */
    private static SQLException sqlOf(Throwable e) {
        Throwable cursor = e;
        for (int depth = 0; cursor != null && depth < 8; depth++) {
            if (cursor instanceof SQLException sql) {
                return sql;
            }
            cursor = cursor.getCause();
        }
        return null;
    }
}
