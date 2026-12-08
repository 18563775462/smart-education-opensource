import 'dart:async';
import 'dart:io';

import 'package:file_picker_ohos/file_picker_ohos.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:path_provider/path_provider.dart';

/// Android、iOS 与 OpenHarmony 的系统能力统一入口。
///
/// 页面通过适配器选择文件、拍摄和调用系统通知。OpenHarmony 优先使用系统相机，
/// 相机不可用时回到 PhotoViewPicker。
abstract final class MobilePlatformAdapter {
  static const MethodChannel _appChannel = MethodChannel(
    'cn.iocoder.yudao.education/appRetain',
  );

  static Future<bool> openWebsite(Uri uri) async {
    if (!const {'https', 'http'}.contains(uri.scheme) ||
        uri.host.isEmpty ||
        uri.userInfo.isNotEmpty) {
      return false;
    }
    try {
      return await _appChannel.invokeMethod<bool>(
            'openWebsite',
            uri.toString(),
          ) ??
          false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  static bool get isOpenHarmony =>
      !kIsWeb && Platform.operatingSystem.toLowerCase() == 'ohos';

  static bool get supportsCameraRecovery => !kIsWeb && Platform.isAndroid;

  static Future<List<XFile>> recoverCameraFiles() async {
    if (!supportsCameraRecovery) return const [];
    final recovery = await ImagePicker().retrieveLostData();
    if (recovery.exception != null) throw recovery.exception!;
    return recovery.files ?? const [];
  }

  static bool get supportsImageInput => !kIsWeb;

  static bool get supportsDirectCamera =>
      !kIsWeb && (Platform.isAndroid || Platform.isIOS || isOpenHarmony);

  static String get imageInputTooltip =>
      supportsDirectCamera ? '拍照识别' : '选择图片识别';

  static Future<List<XFile>> pickAgentFiles({bool photo = false}) async {
    if (kIsWeb) return const [];
    if (photo && isOpenHarmony) {
      try {
        final path = await _appChannel.invokeMethod<String>('capturePhotoPath');
        return path == null ? const [] : [XFile(path)];
      } on PlatformException {
        // Choose an existing photo when the system camera cannot be opened.
      } on MissingPluginException {
        // Older native builds can still select an existing photo.
      }
    }
    if (photo && (Platform.isAndroid || Platform.isIOS)) {
      final image = await ImagePicker().pickImage(
        source: ImageSource.camera,
        imageQuality: 88,
        maxWidth: 2200,
      );
      return image == null ? const [] : [image];
    }
    final result = await FilePicker.platform.pickFiles(
      allowMultiple: !photo,
      type: photo ? FileType.image : FileType.any,
    );
    return [
      for (final file in result?.files ?? const <PlatformFile>[])
        if (file.path != null && file.path!.isNotEmpty)
          XFile(file.path!, name: file.name),
    ];
  }

  static Future<MobilePickedImage?> captureOrChooseImage() async {
    if (!supportsImageInput) return null;
    if (Platform.isAndroid || Platform.isIOS) {
      final image = await ImagePicker().pickImage(
        source: ImageSource.camera,
        imageQuality: 88,
        maxWidth: 2200,
      );
      if (image == null) return null;
      return MobilePickedImage(
        name: image.name,
        bytes: await image.readAsBytes(),
      );
    }

    // OpenHarmony 的本地 file_picker_ohos 使用 PhotoViewPicker，支持读取字节，
    // 可直接上传给 Agent V2 做 OCR、图片问答和文档识别。
    final result = await FilePicker.platform.pickFiles(
      type: FileType.image,
      allowMultiple: false,
      withData: true,
    );
    if (result == null || result.files.isEmpty) return null;
    final file = result.files.first;
    final bytes = file.bytes;
    if (bytes == null) return null;
    return MobilePickedImage(name: file.name, bytes: bytes);
  }

  /// 统一文件选择入口。页面只接收字节，不直接依赖具体平台的 picker 实现。
  static Future<List<MobilePickedFile>> pickFiles({
    bool allowMultiple = true,
    bool imagesOnly = false,
    bool mediaOnly = false,
  }) async {
    if (kIsWeb) return const <MobilePickedFile>[];
    final result = await FilePicker.platform.pickFiles(
      allowMultiple: allowMultiple,
      withData: true,
      type: imagesOnly
          ? FileType.image
          : mediaOnly
          ? FileType.media
          : FileType.any,
    );
    if (result == null) return const <MobilePickedFile>[];
    return result.files
        .where((file) => file.bytes != null)
        .map((file) => MobilePickedFile(name: file.name, bytes: file.bytes!))
        .toList(growable: false);
  }

  static Future<void> sendToBackground() async {
    if (!kIsWeb && Platform.isAndroid) {
      try {
        await _appChannel.invokeMethod<void>('sendToBackground');
        return;
      } on PlatformException {
        // 使用 Flutter 的标准导航退出作为降级路径。
      } on MissingPluginException {
        // iOS/OpenHarmony 不注册 Android 专用通道。
      }
    }
    await SystemNavigator.pop();
  }

  /// 将已鉴权下载的文件写入临时目录，再交给系统应用打开。
  ///
  /// 不拼接公开下载地址，避免绕过业务权限；Android/iOS 原生层打开失败时返回 false，
  /// 由页面提示用户改用桌面端。
  static Future<bool> openDownloadedFile({
    required Uint8List bytes,
    required String fileName,
  }) async {
    if (kIsWeb) return false;
    File? file;
    try {
      // 写入专用的 shared/ 子目录：Android 的 FileProvider 只声明了
      // cache/shared 与 files/shared（见 res/xml/file_paths.xml），
      // 若写到其它位置会因 "Failed to find configured root" 而无法打开。
      final directory = await _sharedPreviewDirectory();
      final safeName = fileName.replaceAll(RegExp(r'[\\/:*?"<>|]'), '_').trim();
      file = File(
        '${directory.path}/${safeName.isEmpty ? 'attachment' : safeName}',
      );
      await file.writeAsBytes(bytes, flush: true);
      final opened = await _appChannel.invokeMethod<bool>('openFilePath', {
        'path': file.path,
        'fileName': safeName,
      });
      return opened == true;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    } on FileSystemException {
      return false;
    } finally {
      // 清理上一次预览遗留的临时文件（本次刚写的文件保留，交给系统在
      // 打开它的应用释放后由下次清理）。原先全项目 0 处删除，
      // 每次预览都会在 cache 里留下一个副本，长期累积占用空间。
      unawaited(_cleanupSharedPreviews(keep: file?.path));
    }
  }

  /// 预览/分享用临时目录（Android 上对应 cache/shared，iOS 上对应 tmp/shared）。
  static Future<Directory> _sharedPreviewDirectory() async {
    // ⚠️ 必须用 `getTemporaryDirectory()`（Android 上是 `getCacheDir()`），
    // **不能**用 `Directory.systemTemp`。
    //
    // 实测（Android API 35）：`Directory.systemTemp` 返回的是
    // `/data/user/0/<pkg>/code_cache`，而 FileProvider 的 `<cache-path>`
    // 根固定为 `getCacheDir()`（`/data/user/0/<pkg>/cache`）。两者不同，
    // `getUriForFile` 会抛
    //   IllegalArgumentException: Failed to find configured root that contains ...
    // 且该异常在 MainActivity 里被 catch 成 false，用户只会看到"打不开"，
    // 附件预览 / 成绩单导出 / 成长报告导出会全部静默失效。
    //
    // 路径还必须与 `res/xml/file_paths.xml` 的
    // `<cache-path name="shared_cache" path="shared/" />` 严格一致，
    // 即 `<cache>/shared`。
    final base = await getTemporaryDirectory();
    final shared = Directory('${base.path}/shared');
    if (!await shared.exists()) {
      await shared.create(recursive: true);
    }
    return shared;
  }

  /// 删除除 [keep] 之外的预览临时文件。
  static Future<void> _cleanupSharedPreviews({String? keep}) async {
    try {
      final shared = await _sharedPreviewDirectory();
      if (!await shared.exists()) return;
      await for (final entity in shared.list()) {
        if (entity is! File) continue;
        if (keep != null && entity.path == keep) continue;
        try {
          await entity.delete();
        } on FileSystemException {
          // 单个文件删不掉（如仍被其它应用占用）不影响其它清理。
        }
      }
    } on Object {
      // 清理失败不影响主流程。
    }
  }

  /// 申请本地通知权限；不支持该能力的平台返回 false，不阻塞业务。
  static Future<bool> requestNotificationPermission() async {
    if (kIsWeb) return false;
    try {
      final granted = await _appChannel.invokeMethod<bool>(
        'requestNotificationPermission',
      );
      return granted == true;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }

  /// 在系统通知栏展示站内消息提醒。
  static Future<bool> showNotification({
    required int id,
    required String title,
    required String body,
    String? payload,
  }) async {
    if (kIsWeb) return false;
    try {
      final shown = await _appChannel.invokeMethod<bool>('showNotification', {
        'id': id,
        'title': title,
        'body': body,
        'payload': payload,
      });
      return shown == true;
    } on MissingPluginException {
      return false;
    } on PlatformException {
      return false;
    }
  }

  /// 接收原生通知点击事件，payload 为业务类型与业务编号。
  static void setNotificationTapHandler(
    Future<void> Function(String? payload) handler,
  ) {
    _appChannel.setMethodCallHandler((call) async {
      if (call.method == 'onNotificationTap') {
        await handler(call.arguments?.toString());
        return true;
      }
      return null;
    });
  }

  /// 读取并清除 App 启动前积压的通知点击 payload。
  static Future<String?> consumePendingNotificationTap() async {
    if (kIsWeb) return null;
    try {
      return await _appChannel.invokeMethod<String>(
        'consumePendingNotificationTap',
      );
    } on MissingPluginException {
      return null;
    } on PlatformException {
      return null;
    }
  }
}

class MobilePickedImage {
  const MobilePickedImage({required this.name, required this.bytes});

  final String name;
  final Uint8List bytes;
}

class MobilePickedFile {
  const MobilePickedFile({required this.name, required this.bytes});

  final String name;
  final Uint8List bytes;
}
