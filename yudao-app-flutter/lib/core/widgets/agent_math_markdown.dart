import 'package:flutter/material.dart';
import 'package:flutter_math_fork/flutter_math.dart';
import 'package:flutter_markdown_plus/flutter_markdown_plus.dart';
import 'package:markdown/markdown.dart' as md;
import 'package:yudao_smart_education_app/utils/latex_text.dart';

/// 聊天回答的数学排版：
/// - `$...$`、`\(...\)` 走行内公式（WidgetSpan，保持在句子里）
/// - `$$...$$`、`\[...\]` 走独立公式块（竖排分式、居中显示）
/// - 解析失败时自动降级成 [latexToReadable] 的可读文本，不会露出原始代码
class AgentMathMarkdown extends StatelessWidget {
  const AgentMathMarkdown({
    super.key,
    required this.data,
    required this.styleSheet,
    required this.bodyStyle,
    this.selectable = true,
  });

  final String data;
  final MarkdownStyleSheet styleSheet;
  final TextStyle? bodyStyle;
  final bool selectable;

  @override
  Widget build(BuildContext context) {
    final blocks = _splitDisplayMath(data);
    if (blocks.length == 1 && !blocks.first.isMath) {
      return _buildMarkdown(blocks.first.text);
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: <Widget>[
        for (final block in blocks)
          if (block.isMath)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 8),
              child: _MathBlock(latex: block.latex, style: bodyStyle),
            )
          else
            _buildMarkdown(block.text),
      ],
    );
  }

  Widget _buildMarkdown(String text) {
    final latex = <String>[];
    final tokenized = _tokenizeInlineMath(text, latex);
    final plain = latexToReadable(tokenized);
    return MarkdownBody(
      data: plain,
      selectable: selectable,
      styleSheet: styleSheet,
      builders: latex.isEmpty
          ? const <String, MarkdownElementBuilder>{}
          : <String, MarkdownElementBuilder>{
              'code': _InlineMathBuilder(latex, bodyStyle),
            },
    );
  }
}

class _MathBlock extends StatelessWidget {
  const _MathBlock({required this.latex, this.style});

  final String latex;
  final TextStyle? style;

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      child: _cachedMath(latex, display: true, style: style),
    );
  }
}

/// 流式回答会频繁 rebuild，同一个公式不必每次重新解析 TeX。
/// 以「公式 + 展示模式 + 字号/颜色」为键做 FIFO 缓存，限制数量避免无限增长。
final Map<String, Widget> _mathCache = <String, Widget>{};
const int _mathCacheLimit = 200;

@visibleForTesting
int debugMathCacheSize() => _mathCache.length;

@visibleForTesting
void debugClearMathCache() => _mathCache.clear();

Widget _cachedMath(
  String expression, {
  required bool display,
  TextStyle? style,
}) {
  final key = '${display ? 'd' : 'i'}|${style.hashCode}|$expression';
  final cached = _mathCache[key];
  if (cached != null) return cached;
  final widget = Math.tex(
    expression,
    mathStyle: display ? MathStyle.display : MathStyle.text,
    textStyle: style,
    onErrorFallback: (Object error) =>
        Text(latexToReadable(expression), style: style),
  );
  if (_mathCache.length >= _mathCacheLimit) {
    _mathCache.remove(_mathCache.keys.first);
  }
  _mathCache[key] = widget;
  return widget;
}

class _InlineMathBuilder extends MarkdownElementBuilder {
  _InlineMathBuilder(this.latexList, this.style);

  final List<String> latexList;
  final TextStyle? style;

  static final RegExp _token = RegExp('^\u0001(\\d+)\u0001\$');

  @override
  Widget? visitElementAfterWithContext(
    BuildContext context,
    md.Element element,
    TextStyle? preferredStyle,
    TextStyle? parentStyle,
  ) {
    final match = _token.firstMatch(element.textContent.trim());
    if (match == null) return null;
    final index = int.tryParse(match.group(1)!);
    if (index == null || index < 0 || index >= latexList.length) {
      return null;
    }
    final expression = latexList[index];
    return RichText(
      text: TextSpan(
        children: <InlineSpan>[
          WidgetSpan(
            alignment: PlaceholderAlignment.middle,
            child: _cachedMath(expression, display: false, style: style),
          ),
        ],
      ),
    );
  }
}

class _MathBlockData {
  const _MathBlockData.text(this.text) : latex = '', isMath = false;
  const _MathBlockData.math(this.latex) : text = '', isMath = true;

  final String text;
  final String latex;
  final bool isMath;
}

/// 先按独立公式切块，块内的行内公式再单独处理，避免 Markdown 把
/// `x_1`、`a*b` 当成强调或列表语法。
List<_MathBlockData> _splitDisplayMath(String data) {
  final pattern = RegExp(r'\$\$([\s\S]*?)\$\$|\\\[([\s\S]*?)\\\]');
  final blocks = <_MathBlockData>[];
  var last = 0;
  for (final match in pattern.allMatches(data)) {
    if (match.start > last) {
      blocks.add(_MathBlockData.text(data.substring(last, match.start)));
    }
    final latex = (match.group(1) ?? match.group(2) ?? '').trim();
    if (latex.isNotEmpty) blocks.add(_MathBlockData.math(latex));
    last = match.end;
  }
  if (last < data.length) {
    blocks.add(_MathBlockData.text(data.substring(last)));
  }
  if (blocks.isEmpty) blocks.add(_MathBlockData.text(data));
  return blocks;
}

String _tokenizeInlineMath(String text, List<String> latexList) {
  var result = text;
  result = result.replaceAllMapped(RegExp(r'\$([^$\n]{1,500}?)\$'), (match) {
    final inner = match.group(1)!.trim();
    if (!looksLikeLatexMath(inner)) return match.group(0)!;
    latexList.add(inner);
    return '`\u0001${latexList.length - 1}\u0001`';
  });
  result = result.replaceAllMapped(RegExp(r'\\\((.{1,500}?)\\\)'), (match) {
    final inner = match.group(1)!.trim();
    if (inner.isEmpty) return match.group(0)!;
    latexList.add(inner);
    return '`\u0001${latexList.length - 1}\u0001`';
  });
  return result;
}
