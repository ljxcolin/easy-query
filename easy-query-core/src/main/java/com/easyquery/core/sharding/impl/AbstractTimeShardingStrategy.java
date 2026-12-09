package com.easyquery.core.sharding.impl;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 基于「日期时间」定位分片的策略基类，供 MONTH / DAY / YEAR_MONTH 复用。
 *
 * <p>与 {@link YearShardingStrategy} 一样，所有解析失败的情况都返回 {@code null} 而不是抛异常，
 * 由 {@link AbstractNumericSuffixShardingStrategy#doSharding} 退化为全分片扫描。</p>
 *
 * <p>支持的分片键值形式：</p>
 * <ul>
 *     <li>日期时间类型：{@link LocalDate}、{@link LocalDateTime}、{@link YearMonth}、
 *     {@link ZonedDateTime}、{@link Instant}、{@link java.util.Date}（含 sql Date/Timestamp）</li>
 *     <li>日期文本：{@code '2024-03'}、{@code '2024-03-15'}、{@code '2024/03/15'}、
 *     {@code '2024-03-15 10:30:00'}、{@code '2024-03-15T10:30:00'} 等</li>
 *     <li>纯数字：{@code 202403}（yyyyMM）、{@code 20240315}（yyyyMMdd）、
 *     {@code 202403151030}（yyyyMMddHHmm）、{@code 20240315103000}（yyyyMMddHHmmss）、
 *     13 位毫秒时间戳</li>
 * </ul>
 *
 * <p>只拿到年份（如 {@code 2024}）时无法定位到月/日，返回 {@code null} 退化为全分片，
 * 避免漏扫其他月份/日期。<b>实现类必须无状态</b>。</p>
 */
abstract class AbstractTimeShardingStrategy extends AbstractNumericSuffixShardingStrategy {

    /**
     * 允许的年份下界
     */
    private static final int MIN_YEAR = 1900;

    /**
     * 允许的年份上界
     */
    private static final int MAX_YEAR = 2999;

    /**
     * 带分隔符的日期文本：年[-/. ]月[(-/. )日]，日期之后的内容（时分秒、时区等）忽略
     */
    private static final Pattern SEPARATED_DATE = Pattern.compile(
            "^(\\d{4})\\s*[-/.]\\s*(\\d{1,2})(?:\\s*[-/.]\\s*(\\d{1,2}))?.*$");

    /**
     * 把分片键值解析成「年 + 月 + 日（可能缺失）」。
     *
     * @param value 分片键值
     * @return 至少包含年月的日期片段；无法识别（含只有年份）时返回 {@code null}
     */
    protected DateParts toDateParts(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime) {
            return DateParts.of(((LocalDateTime) value).toLocalDate());
        }
        if (value instanceof LocalDate) {
            return DateParts.of((LocalDate) value);
        }
        if (value instanceof YearMonth) {
            YearMonth yearMonth = (YearMonth) value;
            return validParts(yearMonth.getYear(), yearMonth.getMonthValue(), null);
        }
        if (value instanceof Year) {
            // 只有年份，无法收窄到月/日
            return null;
        }
        if (value instanceof Instant) {
            return DateParts.of(((Instant) value).atZone(ZoneId.systemDefault()).toLocalDate());
        }
        if (value instanceof ZonedDateTime) {
            return DateParts.of(((ZonedDateTime) value).toLocalDate());
        }
        if (value instanceof OffsetDateTime) {
            return DateParts.of(((OffsetDateTime) value).toLocalDate());
        }
        if (value instanceof java.util.Date) {
            Instant instant = Instant.ofEpochMilli(((java.util.Date) value).getTime());
            return DateParts.of(instant.atZone(ZoneId.systemDefault()).toLocalDate());
        }
        if (value instanceof TemporalAccessor) {
            return fromTemporal((TemporalAccessor) value);
        }
        if (value instanceof Number) {
            return fromDigits(Long.toString(((Number) value).longValue()));
        }
        return fromText(value.toString());
    }

    private DateParts fromTemporal(TemporalAccessor temporal) {
        if (!temporal.isSupported(ChronoField.YEAR) || !temporal.isSupported(ChronoField.MONTH_OF_YEAR)) {
            return null;
        }
        Integer day = temporal.isSupported(ChronoField.DAY_OF_MONTH)
                ? temporal.get(ChronoField.DAY_OF_MONTH)
                : null;
        return validParts(temporal.get(ChronoField.YEAR), temporal.get(ChronoField.MONTH_OF_YEAR), day);
    }

    /**
     * 纯数字文本 → 日期片段。按长度区分 yyyyMM / yyyyMMdd / yyyyMMddHHmm / yyyyMMddHHmmss / 毫秒时间戳。
     */
    private DateParts fromDigits(String digits) {
        if (digits.isEmpty() || digits.charAt(0) == '-') {
            return null;
        }
        try {
            switch (digits.length()) {
                case 6:
                    return validParts(Integer.parseInt(digits.substring(0, 4)),
                            Integer.parseInt(digits.substring(4)), null);
                case 8:
                case 12:
                case 14:
                    return validParts(Integer.parseInt(digits.substring(0, 4)),
                            Integer.parseInt(digits.substring(4, 6)),
                            Integer.parseInt(digits.substring(6, 8)));
                case 13:
                    Instant instant = Instant.ofEpochMilli(Long.parseLong(digits));
                    return DateParts.of(instant.atZone(ZoneId.systemDefault()).toLocalDate());
                default:
                    return null;
            }
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private DateParts fromText(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.matches("\\d+")) {
            return fromDigits(trimmed);
        }
        Matcher matcher = SEPARATED_DATE.matcher(trimmed);
        if (!matcher.matches()) {
            return null;
        }
        try {
            Integer day = matcher.group(3) == null ? null : Integer.parseInt(matcher.group(3));
            return validParts(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)), day);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 校验年月日的合法性，非法值统一返回 {@code null}（不再抛出异常）。
     */
    private static DateParts validParts(int year, int month, Integer day) {
        if (year < MIN_YEAR || year > MAX_YEAR || month < 1 || month > 12) {
            return null;
        }
        if (day != null) {
            if (day < 1 || day > 31) {
                return null;
            }
            try {
                LocalDate.of(year, month, day);
            } catch (DateTimeException e) {
                // 如 2024-02-30
                return null;
            }
        }
        return new DateParts(year, month, day);
    }

    /**
     * 日期片段：年、月必有，日可能缺失（值里只有 yyyyMM 时）。
     */
    protected static final class DateParts {

        private final int year;
        private final int month;
        private final Integer day;

        private DateParts(int year, int month, Integer day) {
            this.year = year;
            this.month = month;
            this.day = day;
        }

        static DateParts of(LocalDate date) {
            return validParts(date.getYear(), date.getMonthValue(), date.getDayOfMonth());
        }

        public int getYear() {
            return year;
        }

        public int getMonth() {
            return month;
        }

        public Integer getDay() {
            return day;
        }
    }
}
