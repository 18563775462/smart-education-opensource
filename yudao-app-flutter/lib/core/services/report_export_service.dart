import 'dart:convert';
import 'dart:typed_data';

import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';

/// 本地生成自包含 HTML 报告，再交给系统应用打开或打印。
///
/// 不引入平台相关 PDF 插件，保证 Android/iOS/鸿蒙构建不被新依赖破坏。
abstract final class ReportExportService {
  static Future<bool> exportScoreReport({
    required List<Map<String, dynamic>> scores,
    required Map<String, dynamic> analysis,
    String studentName = '学生',
  }) {
    final overview = _map(analysis['overview']);
    final subjects = _list(analysis['subjects']);
    final trends = _list(analysis['trends']);
    final buffer = StringBuffer()
      ..writeln(_head('成绩单'))
      ..writeln('<h1>成绩单</h1>')
      ..writeln('<p class="meta">${_esc(studentName)} · 导出时间 ${_now()}</p>')
      ..writeln('<section><h2>学习概览</h2><table><tbody>');
    for (final entry in overview.entries) {
      buffer.writeln(
        '<tr><th>${_esc(_overviewLabel(entry.key))}</th><td>${_esc(entry.value)}</td></tr>',
      );
    }
    buffer
      ..writeln('</tbody></table></section>')
      ..writeln('<section><h2>各科表现</h2>');
    if (subjects.isEmpty) {
      buffer.writeln('<p class="empty">暂无各科表现数据</p>');
    } else {
      buffer.writeln(
        '<table><thead><tr><th>学科</th><th>平均得分率</th></tr></thead><tbody>',
      );
      for (final subject in subjects) {
        buffer.writeln(
          '<tr><td>${_esc(subject['subjectName'] ?? '学科')}</td><td>${_esc(_percent(subject['averageRate']))}</td></tr>',
        );
      }
      buffer.writeln('</tbody></table>');
    }
    buffer
      ..writeln('</section>')
      ..writeln('<section><h2>成绩记录</h2>');
    if (scores.isEmpty) {
      buffer.writeln('<p class="empty">暂无已发布成绩</p>');
    } else {
      buffer.writeln(
        '<table><thead><tr><th>考试</th><th>学科</th><th>成绩</th><th>满分</th><th>班级排名</th><th>年级排名</th></tr></thead><tbody>',
      );
      for (final score in scores) {
        buffer.writeln(
          '<tr><td>${_esc(score['examName'] ?? '考试')}</td>'
          '<td>${_esc(score['subjectName'] ?? '')}</td>'
          '<td>${_esc(score['score'] ?? '--')}</td>'
          '<td>${_esc(score['fullScore'] ?? '--')}</td>'
          // 后端 /education/mobile/me/scores 下发的键是 classRank /
          // classRankTotal / gradeRank / gradeRankTotal（见
          // EduMobilePortalService 中 row.put("classRank", ...)）。
          // 早期这里误写成 rankNo / gradeRankNo，导致导出排名恒为 "--"。
          '<td>${_esc(_rank(score['classRank'], score['classRankTotal']))}</td>'
          '<td>${_esc(_rank(score['gradeRank'], score['gradeRankTotal']))}</td></tr>',
        );
      }
      buffer.writeln('</tbody></table>');
    }
    buffer
      ..writeln('</section>')
      ..writeln('<section><h2>成绩趋势</h2>');
    if (trends.isEmpty) {
      buffer.writeln('<p class="empty">暂无趋势数据</p>');
    } else {
      buffer.writeln(
        '<table><thead><tr><th>考试</th><th>平均得分率</th></tr></thead><tbody>',
      );
      for (final trend in trends) {
        buffer.writeln(
          '<tr><td>${_esc(trend['label'] ?? trend['examDate'] ?? '考试')}</td><td>${_esc(_percent(trend['averageRate']))}</td></tr>',
        );
      }
      buffer.writeln('</tbody></table>');
    }
    buffer.writeln('</section></body></html>');
    return _open(buffer.toString(), '成绩单_${_dateStamp()}.html');
  }

  static Future<bool> exportGrowthReport({
    required List<Map<String, dynamic>> growth,
    required List<Map<String, dynamic>> quality,
    String studentName = '学生',
  }) {
    final buffer = StringBuffer()
      ..writeln(_head('成长报告'))
      ..writeln('<h1>成长报告</h1>')
      ..writeln('<p class="meta">${_esc(studentName)} · 导出时间 ${_now()}</p>')
      ..writeln('<section><h2>成长记录</h2>');
    if (growth.isEmpty) {
      buffer.writeln('<p class="empty">暂无成长记录</p>');
    } else {
      for (final item in growth) {
        buffer
          ..writeln(
            '<article><h3>${_esc(item['recordTitle'] ?? item['title'] ?? '成长记录')}</h3>',
          )
          ..writeln(
            '<p class="meta">${_esc(item['recordDate'] ?? '')} ${_esc(item['organizationName'] ?? '')}</p>',
          )
          ..writeln(
            '<p>${_esc(item['recordContent'] ?? item['content'] ?? item['description'] ?? '')}</p></article>',
          );
      }
    }
    buffer
      ..writeln('</section>')
      ..writeln('<section><h2>综合素质评价</h2>');
    if (quality.isEmpty) {
      buffer.writeln('<p class="empty">暂无综合素质评价</p>');
    } else {
      for (final item in quality) {
        buffer
          ..writeln(
            '<article><h3>${_esc(item['evaluationName'] ?? '综合素质评价')}</h3>',
          )
          ..writeln(
            '<p class="meta">等级：${_esc(item['evaluationLevel'] ?? item['levelName'] ?? '—')}'
            '${item['totalScore'] == null ? '' : ' · 得分：${_esc(item['totalScore'])}'}</p>',
          );
        if ((item['strengths']?.toString() ?? '').isNotEmpty) {
          buffer.writeln('<p>优势：${_esc(item['strengths'])}</p>');
        }
        if ((item['improvementAdvice']?.toString() ?? '').isNotEmpty) {
          buffer.writeln('<p>建议：${_esc(item['improvementAdvice'])}</p>');
        }
        buffer.writeln('</article>');
      }
    }
    buffer.writeln('</section></body></html>');
    return _open(buffer.toString(), '成长报告_${_dateStamp()}.html');
  }

  static Future<bool> _open(String html, String fileName) =>
      MobilePlatformAdapter.openDownloadedFile(
        bytes: Uint8List.fromList(utf8.encode(html)),
        fileName: fileName,
      );

  static String _head(String title) =>
      '''
<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${_esc(title)}</title>
<style>
body{font-family:-apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;color:#1f2937;margin:24px;line-height:1.6}
h1{font-size:26px;margin:0 0 4px}h2{font-size:18px;border-left:4px solid #2563eb;padding-left:8px;margin:24px 0 10px}
h3{font-size:15px;margin:0 0 4px}.meta{color:#6b7280;font-size:12px;margin:0 0 8px}
table{width:100%;border-collapse:collapse;font-size:13px}th,td{border:1px solid #e5e7eb;padding:7px 8px;text-align:left}
th{background:#f3f6fb;color:#374151}article{border-bottom:1px solid #eef2f7;padding:10px 0}
.empty{color:#9ca3af;font-size:13px}@media print{body{margin:0}h2{page-break-after:avoid}article{page-break-inside:avoid}}
</style></head><body>''';

  static String _overviewLabel(String key) => switch (key) {
    'examCount' => '考试次数',
    'averageRate' => '平均得分率',
    'passRate' => '及格率',
    'studentCount' => '学生人数',
    'classRank' => '班级排名',
    'gradeRank' => '年级排名',
    _ => key,
  };

  static String _percent(Object? value) {
    if (value is num) {
      return '${value.toStringAsFixed(value == value.roundToDouble() ? 0 : 1)}%';
    }
    return value?.toString() ?? '—';
  }

  static String _rank(Object? no, Object? total) =>
      no == null || total == null ? '--' : '$no / $total';

  static String _esc(Object? value) =>
      const HtmlEscape().convert(value?.toString() ?? '');

  static String _now() {
    final now = DateTime.now();
    return '${now.year}-${now.month.toString().padLeft(2, '0')}-${now.day.toString().padLeft(2, '0')} '
        '${now.hour.toString().padLeft(2, '0')}:${now.minute.toString().padLeft(2, '0')}';
  }

  static String _dateStamp() {
    final now = DateTime.now();
    return '${now.year}${now.month.toString().padLeft(2, '0')}${now.day.toString().padLeft(2, '0')}';
  }

  static Map<String, dynamic> _map(Object? value) => value is Map
      ? Map<String, dynamic>.from(value)
      : const <String, dynamic>{};

  static List<Map<String, dynamic>> _list(Object? value) => value is List
      ? value
            .whereType<Map>()
            .map((item) => Map<String, dynamic>.from(item))
            .toList(growable: false)
      : const <Map<String, dynamic>>[];
}
