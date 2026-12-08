library;

import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// Android FileProvider 路径契约测试。
///
/// 背景：`FileProvider.getUriForFile` 要求被分享的文件**必须**位于
/// `res/xml/file_paths.xml` 声明的根目录之下，否则抛
/// "Failed to find configured root that contains ..."。
///
/// 本项目在 P3-2 把 FileProvider 从 `path="."`（暴露整个私有目录）
/// 收窄到 `path="shared/"`，同时 Dart 侧写入位置必须同步改到
/// `<cache>/shared`。这两处一旦漂移，附件预览会**静默失效**
/// （`openDownloadedFile` 的 catch 把异常吞成 `false`，用户只看到
/// "打不开"，没有任何日志线索）。
///
/// 本测试直接读取两侧配置并断言一致，防止未来单边修改。
/// 剥离 Dart 单行与块注释，避免注释里的反例说明被误判为实际代码。
String _stripDartComments(String source) => source
    .replaceAll(RegExp(r'/\*.*?\*/', dotAll: true), '')
    .replaceAll(RegExp(r'//[^\n]*'), '');

void main() {
  group('FileProvider 路径契约', () {
    late String filePathsXml;

    setUpAll(() {
      final file = File('android/app/src/main/res/xml/file_paths.xml');
      expect(
        file.existsSync(),
        isTrue,
        reason: 'file_paths.xml 必须存在，否则 FileProvider 无任何可用根目录',
      );
      // 剥离注释：注释里会提到 path="." 作为反例说明，不应被当作实际配置。
      filePathsXml = file
          .readAsStringSync()
          .replaceAll(RegExp(r'<!--.*?-->', dotAll: true), '');
    });

    test('不得暴露整个私有目录（path="."）', () {
      // path="." 会把 cache/files 根全部置于可授权范围，
      // 拿到一个 Uri 授权就能顺着目录读同级其它文件（草稿、日志等）。
      expect(
        filePathsXml.contains('path="."'),
        isFalse,
        reason: 'FileProvider 不应暴露 cache/files 根目录',
      );
    });

    test('必须声明 cache-path 且子目录为 shared/', () {
      expect(
        RegExp(
          r'<cache-path[^>]*path="shared/"',
        ).hasMatch(filePathsXml),
        isTrue,
        reason: 'Dart 侧写入 <cache>/shared，此处必须声明同一子目录',
      );
    });

    test('不得使用 Directory.systemTemp（Android 上是 code_cache 而非 cache）', () {
      // 这是验证者实测发现的关键盲区：只比对叶子目录名会假通过。
      // Android 上 `Directory.systemTemp` = `/data/user/0/<pkg>/code_cache`，
      // 而 FileProvider 的 `<cache-path>` 根固定为 `getCacheDir()`
      // （`/data/user/0/<pkg>/cache`）。两者不同 → getUriForFile 抛
      // "Failed to find configured root"，附件预览静默失效。
      // 剥离注释：注释里会提到 systemTemp 作为反例说明。
      final dart = _stripDartComments(
        File('lib/core/platform/mobile_platform_adapter.dart').readAsStringSync(),
      );
      expect(
        dart.contains('Directory.systemTemp'),
        isFalse,
        reason:
            '必须用 getTemporaryDirectory()（= getCacheDir()）取 base 目录，'
            'systemTemp 在 Android 上指向 code_cache，与 <cache-path> 根不匹配',
      );
    });

    test('必须使用 path_provider 的 getTemporaryDirectory', () {
      final dart = _stripDartComments(
        File('lib/core/platform/mobile_platform_adapter.dart').readAsStringSync(),
      );
      expect(
        dart.contains('getTemporaryDirectory'),
        isTrue,
        reason: 'getTemporaryDirectory() 在 Android 上返回 getCacheDir()',
      );
      expect(
        dart.contains("import 'package:path_provider/path_provider.dart';"),
        isTrue,
        reason: 'path_provider 必须是显式依赖（不能只靠 transitive）',
      );
    });

    test('Dart 侧写入目录名与 XML 声明一致', () {
      // 从 Dart 源码里提取实际拼出的子目录名，与 XML 的 path 比对。
      final dart = File(
        'lib/core/platform/mobile_platform_adapter.dart',
      ).readAsStringSync();

      // _sharedPreviewDirectory 里应为 '${base.parent.path}/shared'
      final match = RegExp(
        r"Directory\('\$\{base\.path\}/([^']+)'\)",
      ).firstMatch(dart);
      expect(
        match,
        isNotNull,
        reason: '未能从 _sharedPreviewDirectory 解析出子目录名',
      );
      final dartSubdir = match!.group(1)!;

      final xmlMatch = RegExp(
        r'<cache-path[^>]*path="([^"]+)"',
      ).firstMatch(filePathsXml);
      expect(xmlMatch, isNotNull);
      final xmlSubdir = xmlMatch!.group(1)!;

      // XML 里的 path 末尾可带 "/"，语义与不带相同（都表示该目录本身）。
      String normalize(String v) =>
          v.endsWith('/') ? v.substring(0, v.length - 1) : v;

      expect(
        normalize(dartSubdir),
        normalize(xmlSubdir),
        reason:
            'Dart 写入 "$dartSubdir" 与 XML 声明 "$xmlSubdir" 不一致，'
            'FileProvider 会抛 Failed to find configured root',
      );
    });

    test('iOS 侧使用 tmp 目录不受影响（FileProvider 仅 Android）', () {
      // 该契约只约束 Android；iOS 走的是 UIDocumentInteractionController
      // 或系统分享，不依赖 file_paths.xml。此测试仅作文档性断言。
      expect(Platform.isAndroid || Platform.isIOS || Platform.isMacOS, isTrue);
    });
  });
}
