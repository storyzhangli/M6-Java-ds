package com.zl.d66.workflow.mainline;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 主链时钟（任务书 §2.4：组件内禁自取系统时钟；与 D65 状态机同纪律）。
 *
 * <p>本代把时间面收成两件事——<b>台账列需要墙钟</b>（{@code two_mainline_step.started_at}／
 * {@link #now()}）与<b>步耗时需要单调钟</b>（{@link #nanoTime()}，不受 NTP 回拨影响）。
 * 把两者放进同一接口而不是用 {@code Clock}：{@code Clock} 无法表达单调读数，
 * 而若为了耗时去减两个 {@code LocalDateTime}，同毫秒内的步会得到 0 甚至负值——
 * 本代耗时列的判据是「非负」，不能靠运气。</p>
 *
 * <p>确定性判据（ML-2／ML-3）一律走 {@link #fixed(long, long)}：同一入参两次跑，
 * 步序、阶段序、链长必须逐格相同，耗时列则由固定纳秒差给出固定毫秒值。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
public interface MainlineClock {

    /** 墙钟读数（台账时间列唯一来源）。 */
    LocalDateTime now();

    /** 单调读数（步耗时唯一来源）。 */
    long nanoTime();

    /** 生产装配用系统钟——必须显式注入，禁在节点实现里直接调 {@code LocalDateTime.now()}。 */
    static MainlineClock system() {
        return new MainlineClock() {
            @Override
            public LocalDateTime now() {
                return LocalDateTime.now();
            }

            @Override
            public long nanoTime() {
                return System.nanoTime();
            }
        };
    }

    /**
     * 固定时钟（单测与可重放证据件用）：墙钟恒为 {@code epochMillis}，
     * 单调钟从 {@code startNanos} 起每读一次前进 {@code 1_000_000ns}（即 1ms/步）。
     *
     * <p>递进而非恒定：步耗时若恒为 0，"耗时非负且可观测"这条判据就无从验证；
     * 1ms 递进让耗时既有确定值又不依赖真实调度。</p>
     */
    static MainlineClock fixed(long epochMillis, long startNanos) {
        return new MainlineClock() {
            private long ticks = 0L;

            @Override
            public LocalDateTime now() {
                return LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(epochMillis + ticks), ZoneId.of("UTC"));
            }

            @Override
            public synchronized long nanoTime() {
                ticks++;
                return startNanos + ticks * 1_000_000L;
            }
        };
    }
}
