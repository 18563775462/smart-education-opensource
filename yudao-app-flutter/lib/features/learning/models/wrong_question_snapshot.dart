/// 错题本按题目合并多次失分，正文只能代表最近一次有核验证据的版本。
/// 不从 questionContent 或当前题库回填缺失的历史原文。
class WrongQuestionSnapshot {
  WrongQuestionSnapshot.fromMap(Map<String, dynamic> item)
    : isVerified = item['snapshotStatus'] == 'CAPTURED',
      isCorrupt = item['snapshotStatus'] == 'CORRUPT',
      sourceId = item['sourcePaperQuestionId']?.toString(),
      _stem = _text(item['questionStem']),
      _answer = _text(item['answer']),
      _analysis = _text(item['analysis']),
      wrongCount = item['wrongCount']?.toString();

  final bool isVerified;
  final bool isCorrupt;
  final String? sourceId;
  final String? _stem;
  final String? _answer;
  final String? _analysis;
  final String? wrongCount;

  String get sourceLabel => isVerified
      ? '最近一次考试错题'
      : isCorrupt
      ? '错题内容暂不可用'
      : '暂无历史题目';

  String get content => isVerified
      ? _stem ?? '题目内容缺失，请联系老师。'
      : isCorrupt
      ? '这道错题的内容暂时无法显示，请联系老师核实。'
      : '这条记录没有保留当时的题目，无法还原。当前题库里的题目不代表当时考题。';

  String? get answer => isVerified ? _answer : null;
  String? get analysis => isVerified ? _analysis : null;
  String get countLabel => '累计失分 ${wrongCount ?? '—'} 次';
  static const countNote = '累计次数包含同一道题在不同考试中重复出错的情况。';

  static String? _text(dynamic value) {
    final text = value?.toString().trim();
    return text == null || text.isEmpty ? null : text;
  }
}
