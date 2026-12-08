package cn.iocoder.yudao.module.education.controller.admin.vo;

import java.math.BigDecimal;
import java.util.List;

public record EduReportSummaryRespVO(
        String reportType,
        List<Metric> metrics,
        List<Distribution> distribution,
        List<Trend> trends,
        List<Comparison> comparisons) {

    public record Metric(String code, String label, BigDecimal value, String unit) {}
    public record Distribution(String name, long value) {}
    public record Trend(String period, long primaryValue, long secondaryValue) {}
    public record Comparison(Long id, String name, long primaryValue, long secondaryValue) {}
}
