import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/utils/formula_text.dart';

void main() {
  group('formatFormulaText', () {
    test('化学方程式转下标', () {
      expect(formatFormulaText('2H2+O2→2H2O'), '2H₂+O₂→2H₂O');
      expect(formatFormulaText('Fe2O3 与 CO2'), 'Fe₂O₃ 与 CO₂');
    });

    test('括号基团转下标', () {
      expect(formatFormulaText('Ca(OH)2'), 'Ca(OH)₂');
      expect(formatFormulaText('(NH4)2SO4'), '(NH₄)₂SO₄');
    });

    test('幂次与电荷转上标', () {
      expect(formatFormulaText('x^2 + 1'), 'x² + 1');
      expect(formatFormulaText('Fe^{3+}'), 'Fe³⁺');
    });

    test('普通文本不被误转', () {
      expect(formatFormulaText('A4纸'), 'A4纸');
      expect(formatFormulaText('Java8'), 'Java8');
      expect(formatFormulaText('sin²60° + cos²60°'), 'sin²60° + cos²60°');
      expect(formatFormulaText('系数比 2:1:2'), '系数比 2:1:2');
    });
  });
}
