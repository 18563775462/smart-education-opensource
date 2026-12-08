library;

import 'package:flutter_test/flutter_test.dart';

/// 流式回答缓冲区同步的回归测试。
///
/// 背景：P2-4 把流式拼接从「每次重建整段字符串」改为「只追加的 StringBuffer」。
/// 缓冲一旦与 `messages[index].content` 失同步，下次追加就会在**旧内容**上
/// 继续写，导致回答重复（旧全文 + 新增量）或已消失的错误文本"复活"。
///
/// 因此凡是**整体替换** content 的路径都必须重置缓冲。本文件用等价状态机
/// 锁定该不变量，覆盖验证者指出的 3 处曾经遗漏的路径。
/// 与 `agent_v2_session_manager.dart` 的 `_answerBuffer` 逻辑等价的模型。
class AnswerBufferModel {
  final StringBuffer _buffer = StringBuffer();
  int _bufferIndex = -1;

  /// 当前 content（模拟 `messages[index].content`）。
  final Map<int, String> content = <int, String>{};

  /// 等价于 `_appendToAnswer(index, delta)`。
  void append(int index, String delta) {
    if (delta.isEmpty) return;
    if (_bufferIndex != index) {
      _buffer
        ..clear()
        ..write(content[index] ?? '');
      _bufferIndex = index;
    }
    _buffer.write(delta);
    content[index] = _buffer.toString();
  }

  /// 等价于 `_resetAnswerBuffer()`。
  void reset() {
    _buffer.clear();
    _bufferIndex = -1;
  }

  /// 等价于"整体替换 content"（如 `messages[i] = saved`）。
  void replaceWhole(int index, String value, {required bool resetBuffer}) {
    if (resetBuffer) reset();
    content[index] = value;
  }

  /// 等价于"清空 content"（如 `_replaceAssistant(i, '')`）。
  void clearContent(int index, {required bool resetBuffer}) {
    if (resetBuffer) reset();
    content[index] = '';
  }
}

void main() {
  group('正常追加', () {
    test('连续追加得到完整文本', () {
      final m = AnswerBufferModel();
      m.append(0, '本次');
      m.append(0, '分析');
      m.append(0, '建议');
      expect(m.content[0], '本次分析建议');
    });

    test('切换回答下标会重建缓冲', () {
      final m = AnswerBufferModel();
      m.append(0, 'AAA');
      m.append(1, 'BBB');
      expect(m.content[0], 'AAA');
      expect(m.content[1], 'BBB');
    });
  });

  group('整体替换后必须重置（P2-4 修复的 3 处路径）', () {
    test('路径 1：_syncHistoryMetadata 整体覆盖后追加不重复', () {
      final m = AnswerBufferModel();
      // 本地流式累积
      m.append(0, '本地内容');
      // 服务端返回不同内容，整体替换（必须 reset）
      m.replaceWhole(0, '服务端内容', resetBuffer: true);
      // 继续追加
      m.append(0, '追加');
      expect(
        m.content[0],
        '服务端内容追加',
        reason: '不重置会变成"本地内容服务端内容追加"（内容重复）',
      );
    });

    test('路径 2：recoverTurn 清空错误占位后追加不复活旧错误', () {
      final m = AnswerBufferModel();
      m.append(0, '请求失败，请重试');
      // 恢复本轮前清空（必须 reset）
      m.clearContent(0, resetBuffer: true);
      m.append(0, '真正的回答');
      expect(
        m.content[0],
        '真正的回答',
        reason: '不重置会让旧错误文本复活',
      );
    });

    test('路径 3：stop() 合并队列后重置，再追加不重复', () {
      final m = AnswerBufferModel();
      m.append(0, '已生成');
      // stop 时把队列并入并重置
      m.append(0, '的内容');
      m.reset();
      // 之后 recoverTurn 重放
      m.append(0, '重放');
      expect(m.content[0], '已生成的内容重放');
    });

    test('反例：不重置会产生重复（证明该不变量必要）', () {
      final m = AnswerBufferModel();
      m.append(0, '本地内容');
      // 故意不重置
      m.replaceWhole(0, '服务端内容', resetBuffer: false);
      m.append(0, '追加');
      expect(
        m.content[0],
        '本地内容追加',
        reason: '未重置时缓冲里的旧全文会覆盖服务端内容，这就是缺陷形态',
      );
    });
  });

  group('缓冲重置不影响其他回答', () {
    test('重置后追加按当前 content 重建', () {
      final m = AnswerBufferModel();
      m.append(0, 'AAA');
      m.append(1, 'BBB');
      m.reset();
      m.append(1, 'CCC');
      expect(m.content[1], 'BBBCCC');
      expect(m.content[0], 'AAA', reason: '其他回答不应受影响');
    });
  });
}
