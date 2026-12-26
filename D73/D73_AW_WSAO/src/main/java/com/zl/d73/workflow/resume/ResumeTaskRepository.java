package com.zl.d73.workflow.resume;

import com.zl.d73.workflow.resume.ResumeTaskRecord;
import com.zl.d73.workflow.resume.ResumeTaskStatus;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 恢复任务的持久化端口（P1-02 的库面接缝）。
 *
 * <p><b>端口形状是刻意设计的结果，不是 CRUD 习惯</b>：</p>
 * <ul>
 *   <li><b>无 {@code delete*}／无 {@code updateAll}／无「按 id 改」</b>：本表允许状态推进，
 *       但每次改写必须带 CAS 谓词（{@code version}），否则并发双消费者会互相覆盖，
 *       「只有一个有效恢复」就无法证明。清理一律走测试侧显式 SQL 并留痕（沿用 D68 纪律）。</li>
 *   <li><b>写入只有 {@link #insertIfAbsent} 一种</b>：撞唯一键返回 {@code false} 而非抛穿，
 *       让「同一审批重复落任务」在调用方就是可判定的幂等事实（P1-02 第 11 条）。</li>
 *   <li><b>认领与推进分离</b>：{@link #claim} 是唯一能把行取进 PROCESSING 的入口，
 *       并自带 {@code attempt_no < max_attempts} 谓词——重试上限因此在库面上成立，
 *       而不只写在 Java 注释里。</li>
 * </ul>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public interface ResumeTaskRepository {

    /**
     * 幂等建行（{@code uk_two_approval_resume_task_key}）。
     *
     * @return {@code true}＝本次新建；{@code false}＝同键已存在（重复落任务，视为幂等命中）
     */
    boolean insertIfAbsent(ResumeTaskRecord task);

    /** 按任务键回读（无行返回 {@code null}，由调用方显形，禁静默当成 PENDING）。 */
    ResumeTaskRecord findByKey(String taskKey);

    /** 按（租户，草稿）列出该草稿的全部恢复任务（审计与「同一草稿不重复承诺」对账用）。 */
    List<ResumeTaskRecord> findByDraft(String tenantId, String draftId);

    /**
     * 认领：PENDING／FAILED → PROCESSING 的唯一入口。
     *
     * <p>并发谓词＝{@code task_key = ? AND version = ? AND attempt_no = ? AND status IN
     * (PENDING, FAILED) AND attempt_no < max_attempts}；命中后 {@code attempt_no}＋1、
     * {@code version}＋1、落 {@code claimed_at}。判负返回 {@code false}，调用方<b>让位</b>，
     * 禁重试成「第二个消费者也跑了恢复」。</p>
     */
    boolean claim(String taskKey, int expectedVersion, int expectedAttemptNo, LocalDateTime claimedAt);

    /**
     * 状态推进（PROCESSING → SUCCEEDED／FAILED／TERMINAL），CAS 同 {@link #claim}。
     *
     * <p>非法迁移（如 PENDING 直接 → SUCCEEDED）在实现内先过
     * {@code ResumeTaskStatus.assertLegal}，禁「库里写成功但状态机不认」。</p>
     *
     * @param nextAttemptAt 重试排队时刻；{@code null}＝不排队（成功与终止必传 {@code null}）
     * @param errorCode     失败封闭码（成功写空串）
     * @param errorSummary  已净化的安全摘要
     */
    boolean transition(String taskKey, ResumeTaskStatus from, ResumeTaskStatus to, int expectedVersion,
                       LocalDateTime at, LocalDateTime nextAttemptAt, String errorCode,
                       String errorSummary);

    /**
     * 租约回收：把「认领后进程退出」留下的 PROCESSING 行回置 FAILED，使其可被重新认领。
     *
     * <p>谓词＝{@code status = PROCESSING AND claimed_at < leaseDeadline}，逐行 CAS，
     * 返回真正回置成功的行数（不是候选行数）——P1-02 重点场景「恢复任务执行期间进程退出」
     * 的可测落点。</p>
     */
    int reclaimStale(LocalDateTime leaseDeadline, LocalDateTime at, String errorCode,
                     String errorSummary, int limit);

    /** 到点可试集（{@code status IN (PENDING, FAILED) AND next_attempt_at <= now}，按建行序取）。 */
    List<ResumeTaskRecord> findDue(LocalDateTime now, int limit);

    /** 按态计数（审计矩阵与「本租户残留任务数应为 0」的收尾对账用）。 */
    long countByTenantAndStatus(String tenantId, ResumeTaskStatus status);
}
