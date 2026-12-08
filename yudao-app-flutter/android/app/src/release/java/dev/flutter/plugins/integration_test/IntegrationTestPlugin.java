package dev.flutter.plugins.integration_test;

import androidx.annotation.NonNull;
import io.flutter.embedding.engine.plugins.FlutterPlugin;

/**
 * Release 变体的占位实现。
 *
 * 背景：Flutter 3.41.9 的 `integration_test` 声明在 dev_dependencies，
 * 工具会把它从 release 的 compile classpath 中排除，但仍会在生成的
 * GeneratedPluginRegistrant 里写入对
 * `dev.flutter.plugins.integration_test.IntegrationTestPlugin` 的引用，
 * 导致 `flutter build apk --release` 编译失败：
 *   package dev.flutter.plugins.integration_test does not exist
 *
 * 这个类只存在于 release 源集（android/app/src/release/），为编译器提供
 * 一个可解析的同名同包类型。它不会被真正注册到 FlutterEngine（因为
 * release 下该插件不在依赖中，本类也仅满足编译期符号解析），
 * 集成测试能力仅存在于 debug/profile 变体，符合预期。
 *
 * 说明：本类必须保持与真实插件相同的全限定名，否则编译仍然失败。
 */
public final class IntegrationTestPlugin implements FlutterPlugin {
  @Override
  public void onAttachedToEngine(@NonNull FlutterPluginBinding binding) {
    // release 变体不启用集成测试，空实现。
  }

  @Override
  public void onDetachedFromEngine(@NonNull FlutterPluginBinding binding) {
    // release 变体不启用集成测试，空实现。
  }
}
