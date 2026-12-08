/// 题库里的化学式、幂次目前是纯文本（如 `2H2+O2→2H2O`、`x^2`）。
/// 这里把它们转换成教学排版所用的下标 / 上标字符，供 Text 直接渲染。
///
/// 规则：
/// - 元素符号后的数字转下标：`H2O` → `H₂O`，`Fe2O3` → `Fe₂O₃`
/// - 括号基团后的数字转下标：`Ca(OH)2` → `Ca(OH)₂`
/// - `^2` / `^{2+}` 转上标：`x^2` → `x²`，`Fe^{3+}` → `Fe³⁺`
/// - 只对白名单内的元素符号生效，避免把 `A4纸`、`Java8` 这类文本误转
library;

const Set<String> _elements = <String>{
  'H',
  'He',
  'Li',
  'Be',
  'B',
  'C',
  'N',
  'O',
  'F',
  'Ne',
  'Na',
  'Mg',
  'Al',
  'Si',
  'P',
  'S',
  'Cl',
  'Ar',
  'K',
  'Ca',
  'Sc',
  'Ti',
  'V',
  'Cr',
  'Mn',
  'Fe',
  'Co',
  'Ni',
  'Cu',
  'Zn',
  'Ga',
  'Ge',
  'As',
  'Se',
  'Br',
  'Kr',
  'Rb',
  'Sr',
  'Y',
  'Zr',
  'Nb',
  'Mo',
  'Tc',
  'Ru',
  'Rh',
  'Pd',
  'Ag',
  'Cd',
  'In',
  'Sn',
  'Sb',
  'Te',
  'I',
  'Xe',
  'Cs',
  'Ba',
  'La',
  'Ce',
  'Pr',
  'Nd',
  'Pm',
  'Sm',
  'Eu',
  'Gd',
  'Tb',
  'Dy',
  'Ho',
  'Er',
  'Tm',
  'Yb',
  'Lu',
  'Hf',
  'Ta',
  'W',
  'Re',
  'Os',
  'Ir',
  'Pt',
  'Au',
  'Hg',
  'Tl',
  'Pb',
  'Bi',
  'Po',
  'At',
  'Rn',
  'Fr',
  'Ra',
  'Ac',
  'Th',
  'Pa',
  'U',
  'Np',
  'Pu',
  'Am',
  'Cm',
  'Bk',
  'Cf',
  'Es',
  'Fm',
  'Md',
  'No',
  'Lr',
};

const Map<String, String> _subscripts = <String, String>{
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
};

const Map<String, String> _superscripts = <String, String>{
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
};

String _toSubscript(String digits) =>
    digits.split('').map((c) => _subscripts[c] ?? c).join();

String _toSuperscript(String digits) =>
    digits.split('').map((c) => _superscripts[c] ?? c).join();

/// 把题干/选项中的公式转成教学排版。
String formatFormulaText(String input) {
  if (input.isEmpty) return input;
  var text = input;

  // x^2、Fe^{3+}
  text = text.replaceAllMapped(
    RegExp(r'\^\{?([0-9+\-]+)\}?'),
    (match) => _toSuperscript(match.group(1)!),
  );

  // Ca(OH)2、(NH4)2SO4 里的括号基团
  text = text.replaceAllMapped(
    RegExp(r'\(([A-Z][A-Za-z0-9]*)\)(\d+)'),
    (match) => '(${match.group(1)})${_toSubscript(match.group(2)!)}',
  );

  // H2O、Fe2O3 这类元素符号 + 数字
  text = text.replaceAllMapped(RegExp(r'([A-Z][a-z]?)(\d+)'), (match) {
    final symbol = match.group(1)!;
    if (!_elements.contains(symbol)) return match.group(0)!;
    return '$symbol${_toSubscript(match.group(2)!)}';
  });

  return text;
}
