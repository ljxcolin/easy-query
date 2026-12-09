package com.easyquery.core.sharding.impl;

import com.easyquery.core.enums.StrategyType;
import com.easyquery.core.model.ShardingRuleConfig;

/**
 * 按年月分片策略。
 *
 * <p>物理表名形如 {@code t_order_202403}，后缀为 6 位 {@code yyyyMM}，天然按时间递增，
 * 因此比较类条件（{@code >}、{@code BETWEEN} 等）能精确收窄到月份区间。</p>
 *
 * <p>分片键值形式见 {@link AbstractTimeShardingStrategy}；{@code yyyyMM} 形式的数字
 * （如 {@code 202403}）可直接命中。只拿到年份（如 {@code 2024}）时无法确定月份，退化为全部分片。</p>
 */
public class YearMonthShardingStrategy extends AbstractTimeShardingStrategy {

    @Override
    public StrategyType getType() {
        return StrategyType.YEAR_MONTH;
    }

    @Override
    protected String suffixPattern() {
        // 1900-2999 年 + 合法的 01-12 月，避免把 6 位数字表后缀误收进来
        return "(?:19\\d{2}|2\\d{3})(?:0[1-9]|1[0-2])";
    }

    @Override
    protected Integer toShardNumber(ShardingRuleConfig shardingRuleConfig, Object value) {
        DateParts parts = toDateParts(value);
        if (parts == null) {
            return null;
        }
        return parts.getYear() * 100 + parts.getMonth();
    }
}
