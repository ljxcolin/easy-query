package com.easyquery.core.sharding.impl;

import com.easyquery.core.enums.StrategyType;
import com.easyquery.core.model.ShardingRuleConfig;

/**
 * 按天分片策略。
 *
 * <p>物理表名形如 {@code t_order_1} ~ {@code t_order_31}（{@code padZero=true} 时为
 * {@code t_order_01} ~ {@code t_order_31}），后缀即「日」数字。后缀宽度以实际物理表为准，
 * 两种写法都可被识别，{@code padZero} 不参与路由计算。</p>
 *
 * <p>分片键值形式见 {@link AbstractTimeShardingStrategy}；另外也支持分片列直接存日数字
 * （{@code 1} ~ {@code 31}）。只有年月（如 {@code '2024-03'}）时无法确定是哪一天，退化为全部分片。</p>
 *
 * <p>注意：同一天数字会跨月/跨年复用（2024-03-15 与 2024-04-15 都落 {@code t_order_15}），
 * 这是按天分片的固有语义；如需唯一定位请使用 {@link YearMonthShardingStrategy}。</p>
 */
public class DayShardingStrategy extends AbstractTimeShardingStrategy {

    @Override
    public StrategyType getType() {
        return StrategyType.DAY;
    }

    @Override
    protected String suffixPattern() {
        return "0?[1-9]|[12]\\d|3[01]";
    }

    @Override
    protected Integer toShardNumber(ShardingRuleConfig shardingRuleConfig, Object value) {
        DateParts parts = toDateParts(value);
        if (parts != null) {
            return parts.getDay();
        }
        // 分片列直接存日数字（1~31）
        Long day = toLong(value);
        return day != null && day >= 1 && day <= 31 ? day.intValue() : null;
    }
}
