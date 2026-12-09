package com.easyquery.core.sharding.impl;

import com.easyquery.core.enums.StrategyType;
import com.easyquery.core.model.ShardingRuleConfig;

/**
 * 按月分片策略。
 *
 * <p>物理表名形如 {@code t_order_1} ~ {@code t_order_12}（{@code padZero=true} 时为
 * {@code t_order_01} ~ {@code t_order_12}），后缀即月份数字。后缀宽度以实际物理表为准，
 * 两种写法都可被识别，{@code padZero} 不参与路由计算。</p>
 *
 * <p>分片键值形式见 {@link AbstractTimeShardingStrategy}；另外也支持分片列直接存月份数字
 * （{@code 1} ~ {@code 12}）。只拿到年份（如 {@code 2024}）时无法确定月份，退化为全部分片。</p>
 *
 * <p>注意：同一个月数字会跨年复用（2024-03 与 2025-03 都落 {@code t_order_03}），
 * 这是按月分片的固有语义；如需跨年唯一定位请使用 {@link YearMonthShardingStrategy}。</p>
 */
public class MonthShardingStrategy extends AbstractTimeShardingStrategy {

    @Override
    public StrategyType getType() {
        return StrategyType.MONTH;
    }

    @Override
    protected String suffixPattern() {
        return "0?[1-9]|1[0-2]";
    }

    @Override
    protected Integer toShardNumber(ShardingRuleConfig shardingRuleConfig, Object value) {
        DateParts parts = toDateParts(value);
        if (parts != null) {
            return parts.getMonth();
        }
        // 分片列直接存月份数字（1~12）
        Long month = toLong(value);
        return month != null && month >= 1 && month <= 12 ? month.intValue() : null;
    }
}
