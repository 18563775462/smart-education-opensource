import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/utils/latex_text.dart';

void main() {
  group('latexToReadable', () {
    test('行内分式转成可读写法', () {
      expect(latexToReadable(r'例如 $3x+5=20$ 是'), '例如 3x+5=20 是');
      expect(latexToReadable(r'$\frac{1}{x}+2=3$ 不是'), '1/x+2=3 不是');
      expect(
        latexToReadable(r'$\dfrac{x-1}{2}-\dfrac{2x+1}{3}=1$'),
        '(x-1)/2-(2x+1)/3=1',
      );
      expect(latexToReadable(r'$-\dfrac{2x+1}{3}$'), '-(2x+1)/3');
    });

    test('根式与上下标', () {
      expect(latexToReadable(r'$\sqrt{9}=3$'), '√(9)=3');
      expect(latexToReadable(r'$x^{2}+1$'), 'x²+1');
      expect(latexToReadable(r'$H_{2}O$'), 'H₂O');
    });

    test('符号命令', () {
      expect(latexToReadable(r'$a\times b \leq c$'), 'a× b ≤ c');
      expect(latexToReadable(r'$S=\pi r^{2}$'), 'S=π r²');
    });

    test('普通文本与金额不受影响', () {
      expect(latexToReadable('价格 100 元'), '价格 100 元');
      expect(latexToReadable('**加粗** 和 - 列表'), '**加粗** 和 - 列表');
    });

    test('完整段落里的多个公式', () {
      const input =
          r'解方程 $\dfrac{x-1}{2}-\dfrac{2x+1}{3}=1$，'
          r'去分母得 $3(x-1)-2(2x+1)=6$。';
      expect(
        latexToReadable(input),
        '解方程 (x-1)/2-(2x+1)/3=1，去分母得 3(x-1)-2(2x+1)=6。',
      );
    });

    test('单字母变量与 \\(...\\) 写法', () {
      expect(latexToReadable(r'两边同除以 $a$。'), '两边同除以 a。');
      expect(latexToReadable(r'其中 \(ax^2\) 是二次项'), '其中 ax² 是二次项');
    });
  });
}
