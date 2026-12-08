/// Agent 有时会按后端提示词输出 LaTeX（`$\frac{1}{x}+2=3$`），
/// 但移动端只用 Markdown 渲染，学生看到的是原始代码。
/// 这里把常见 LaTeX 数学写法转成学生看得懂的普通文本：
/// - `\frac{a}{b}` / `\dfrac{a}{b}` → `a/b`，复杂分子分母自动加括号
/// - `\sqrt{x}` → `√(x)`
/// - `x^{2}` → `x²`，`H_{2}O` → `H₂O`
/// - `\times` → `×`、`\leq` → `≤`、`\pi` → `π` 等符号
/// - 去掉 `$`、`\left`、`\right` 等标记
library;

const Map<String, String> _symbols = <String, String>{
  'times': '×',
  'div': '÷',
  'cdot': '·',
  'pm': '±',
  'mp': '∓',
  'leq': '≤',
  'le': '≤',
  'geq': '≥',
  'ge': '≥',
  'neq': '≠',
  'ne': '≠',
  'approx': '≈',
  'equiv': '≡',
  'infty': '∞',
  'pi': 'π',
  'alpha': 'α',
  'beta': 'β',
  'gamma': 'γ',
  'delta': 'δ',
  'theta': 'θ',
  'lambda': 'λ',
  'mu': 'μ',
  'sigma': 'σ',
  'phi': 'φ',
  'omega': 'ω',
  'angle': '∠',
  'triangle': '△',
  'perp': '⊥',
  'parallel': '∥',
  'because': '∵',
  'therefore': '∴',
  'degree': '°',
  'circ': '°',
  'cdots': '…',
  'ldots': '…',
  'dots': '…',
  'rightarrow': '→',
  'to': '→',
  'Rightarrow': '⇒',
  'leftarrow': '←',
  'sum': 'Σ',
  'prod': '∏',
  'int': '∫',
  'sin': 'sin',
  'cos': 'cos',
  'tan': 'tan',
  'log': 'log',
  'ln': 'ln',
  'exp': 'exp',
  'max': 'max',
  'min': 'min',
};

const Map<String, String> _superscriptMap = <String, String>{
  '0': '⁰',
  '1': '¹',
  '2': '²',
  '3': '³',
  '4': '⁴',
  '5': '⁵',
  '6': '⁶',
  '7': '⁷',
  '8': '⁸',
  '9': '⁹',
  '+': '⁺',
  '-': '⁻',
  'n': 'ⁿ',
  'i': 'ⁱ',
};

const Map<String, String> _subscriptMap = <String, String>{
  '0': '₀',
  '1': '₁',
  '2': '₂',
  '3': '₃',
  '4': '₄',
  '5': '₅',
  '6': '₆',
  '7': '₇',
  '8': '₈',
  '9': '₉',
  '+': '₊',
  '-': '₋',
  'a': 'ₐ',
  'e': 'ₑ',
  'o': 'ₒ',
  'x': 'ₓ',
};

String _superscript(String value) {
  final buffer = StringBuffer();
  for (final char in value.split('')) {
    final mapped = _superscriptMap[char];
    if (mapped == null) return '^($value)';
    buffer.write(mapped);
  }
  return buffer.toString();
}

String _subscript(String value) {
  final buffer = StringBuffer();
  for (final char in value.split('')) {
    final mapped = _subscriptMap[char];
    if (mapped == null) return '_($value)';
    buffer.write(mapped);
  }
  return buffer.toString();
}

bool _simple(String value) => RegExp(r'^[A-Za-z0-9.°√⁰-₉]+$').hasMatch(value);

String _wrap(String value) {
  final text = value.trim();
  if (text.isEmpty) return text;
  if (_simple(text)) return text;
  if (text.startsWith('(') && text.endsWith(')')) return text;
  return '($text)';
}

String _fraction(String numerator, String denominator) =>
    '${_wrap(numerator)}/${_wrap(denominator)}';

bool _looksLikeMath(String value) {
  final text = value.trim();
  if (text.isEmpty) return false;
  // $a$、$x$ 这类单字母变量也是公式
  if (RegExp(r'^[a-zA-Z]$').hasMatch(text)) return true;
  return RegExp(r'[\\^_=+\-*/]|\d').hasMatch(text);
}

/// 判断 `$...$` 里的内容更像公式还是普通文字，供渲染层决定是否走数学排版。
bool looksLikeLatexMath(String value) => _looksLikeMath(value);

/// 把一段 LaTeX 数学内容转成普通文本。
String _mathToText(String raw) {
  var text = raw;

  // 兼容被转义过的双反斜杠（\\frac）
  text = text.replaceAllMapped(RegExp(r'\\\\(?=[a-zA-Z])'), (m) => r'\');

  // 分式：由内向外反复替换，支持一层嵌套
  final fracPattern = RegExp(r'\\(?:d|t)?frac\{([^{}]*)\}\{([^{}]*)\}');
  for (var i = 0; i < 4; i++) {
    if (!fracPattern.hasMatch(text)) break;
    text = text.replaceAllMapped(
      fracPattern,
      (m) => _fraction(m.group(1)!, m.group(2)!),
    );
  }

  // 根式
  text = text.replaceAllMapped(
    RegExp(r'\\sqrt\[([^\]]*)\]\{([^{}]*)\}'),
    (m) => '${_superscript(m.group(1)!)}√(${m.group(2)})',
  );
  text = text.replaceAllMapped(
    RegExp(r'\\sqrt\{([^{}]*)\}'),
    (m) => '√(${m.group(1)})',
  );

  // \text{...} 之类只保留内容
  text = text.replaceAllMapped(
    RegExp(r'\\(?:text|mathrm|mathbf|mathit|operatorname)\{([^{}]*)\}'),
    (m) => m.group(1)!,
  );

  // 上下标
  text = text.replaceAllMapped(
    RegExp(r'\^\{([^{}]*)\}'),
    (m) => _superscript(m.group(1)!),
  );
  text = text.replaceAllMapped(
    RegExp(r'_\{([^{}]*)\}'),
    (m) => _subscript(m.group(1)!),
  );
  text = text.replaceAllMapped(
    RegExp(r'\^(\w)'),
    (m) => _superscript(m.group(1)!),
  );
  text = text.replaceAllMapped(
    RegExp(r'_(\w)'),
    (m) => _subscript(m.group(1)!),
  );

  // 转义字符
  const escaped = <String, String>{
    r'\%': '%',
    r'\&': '&',
    r'\$': r'$',
    r'\#': '#',
    r'\{': '{',
    r'\}': '}',
    r'\_': '_',
  };
  escaped.forEach((key, value) => text = text.replaceAll(key, value));

  // 符号命令
  text = text.replaceAllMapped(RegExp(r'\\([a-zA-Z]+)'), (match) {
    final name = match.group(1)!;
    if (name == 'left' || name == 'right') return '';
    if (name == 'quad' || name == 'qquad') return ' ';
    if (name == 'displaystyle' || name == 'limits' || name == 'nolimits') {
      return '';
    }
    return _symbols[name] ?? name;
  });

  // 间距与换行
  text = text
      .replaceAll(RegExp(r'\\[,;:! ]'), ' ')
      .replaceAll(r'\\', '\n')
      .replaceAll(RegExp(r'[{}]'), '')
      .replaceAll(RegExp(r'[ \t]{2,}'), ' ')
      .trim();

  return text;
}

/// 把整段回答中的 LaTeX 公式转成学生可读的普通写法。
/// 普通文本、Markdown 结构不受影响。
String latexToReadable(String input) {
  if (input.isEmpty || !input.contains(r'\')) {
    return _convertDollarMath(input);
  }
  var text = _convertDollarMath(input);
  // 兜底：没有 $ 包裹但残留 \frac、\sqrt 等命令
  if (RegExp(
    r'\\(?:d|t)?frac|\\sqrt|\\times|\\leq|\\geq|\\pi\b',
  ).hasMatch(text)) {
    text = text.replaceAllMapped(
      RegExp(r'(\\(?:d|t)?frac\{[^{}]*\}\{[^{}]*\})'),
      (m) => _mathToText(m.group(1)!),
    );
  }
  return text;
}

String _convertDollarMath(String input) {
  var text = input;
  // 独立公式
  text = text.replaceAllMapped(
    RegExp(r'\$\$([\s\S]*?)\$\$'),
    (m) => '\n${_mathToText(m.group(1)!)}\n',
  );
  // 行内公式
  text = text.replaceAllMapped(RegExp(r'\$([^$\n]{1,400}?)\$'), (m) {
    final inner = m.group(1)!;
    if (!_looksLikeMath(inner)) return m.group(0)!;
    return _mathToText(inner);
  });
  // \[...\] 与 \(...\)
  text = text.replaceAllMapped(
    RegExp(r'\\\[([\s\S]*?)\\\]'),
    (m) => '\n${_mathToText(m.group(1)!)}\n',
  );
  text = text.replaceAllMapped(
    RegExp(r'\\\(([\s\S]*?)\\\)'),
    (m) => _mathToText(m.group(1)!),
  );
  return text;
}
