import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart' show ProviderScope;
import 'package:yudao_smart_education_app/core/state/session_providers.dart';
import 'package:yudao_smart_education_app/core/routing/app_router.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/main.dart';

final IntegrationTestWidgetsFlutterBinding binding =
    IntegrationTestWidgetsFlutterBinding.ensureInitialized();

const String schoolName = '芋道源码';
const String password = String.fromEnvironment(
  'EDU_MOBILE_PASSWORD',
  defaultValue: '123456',
);
const String enabledRoles = String.fromEnvironment(
  'EDU_MOBILE_ROLES',
  defaultValue: 'student,parent,teacher',
);

/// 每个角色的账号与需要覆盖的底部导航 / 快捷入口。
const Map<String, Map<String, Object>> roles = <String, Map<String, Object>>{
  'student': <String, Object>{
    'username': String.fromEnvironment(
      'EDU_MOBILE_STUDENT',
      defaultValue: 'demo_student',
    ),
    'tabs': <String>['首页', '学习', 'AI助手', '我的'],
    'actions': <String>['我的作业', '成绩分析', '课程表', '考试安排', '心理评测', '心灵树洞', '每日刷题'],
    'homeMarker': '学习服务',
  },
  'parent': <String, Object>{
    'username': String.fromEnvironment(
      'EDU_MOBILE_PARENT',
      defaultValue: 'demo_parent',
    ),
    'tabs': <String>['首页', '孩子', 'AI助手', '我的'],
    'actions': <String>['成绩趋势', '作业进度', '课程表', '考试安排'],
    'homeMarker': '学习概览',
  },
  'teacher': <String, Object>{
    'username': String.fromEnvironment(
      'EDU_MOBILE_TEACHER',
      defaultValue: 'demo_teacher',
    ),
    'tabs': <String>['工作台', '班级', '作业', '我的'],
    'actions': <String>['发布作业', '成绩学情', '我的课表'],
    'homeMarker': '教师工作台',
  },
};

final List<String> _results = <String>[];

void logResult(String role, String step, bool ok, [String detail = '']) {
  final line = 'RESULT|$role|$step|${ok ? 'PASS' : 'FAIL'}|$detail';
  _results.add(line);
  debugPrint(line);
}

Future<bool> waitFor(
  WidgetTester tester,
  Finder finder, {
  Duration timeout = const Duration(seconds: 40),
}) async {
  final DateTime deadline = DateTime.now().add(timeout);
  while (DateTime.now().isBefore(deadline)) {
    await tester.pump(const Duration(milliseconds: 250));
    if (finder.evaluate().isNotEmpty) return true;
  }
  return false;
}

Future<void> shot(String name) async {
  try {
    await binding.takeScreenshot(name);
  } catch (error) {
    debugPrint('SHOT_FAIL|$name|$error');
  }
}

Future<void> settle(WidgetTester tester, [int seconds = 3]) async {
  final DateTime deadline = DateTime.now().add(Duration(seconds: seconds));
  while (DateTime.now().isBefore(deadline)) {
    await tester.pump(const Duration(milliseconds: 250));
  }
}

Future<bool> reveal(WidgetTester tester, Finder target) async {
  if (target.evaluate().isNotEmpty) {
    await tester.ensureVisible(target.first);
    await tester.pump(const Duration(milliseconds: 300));
    return true;
  }
  final scroll = find.byType(Scrollable);
  if (scroll.evaluate().isEmpty) return false;
  for (var i = 0; i < 8; i++) {
    await tester.drag(scroll.first, const Offset(0, -350));
    await tester.pump(const Duration(milliseconds: 350));
    if (target.evaluate().isNotEmpty) {
      await tester.ensureVisible(target.first);
      await tester.pump(const Duration(milliseconds: 300));
      return true;
    }
  }
  return false;
}

bool pageHasError() => find
    .byWidgetPredicate(
      (widget) =>
          widget is Text &&
          RegExp('加载失败|请求失败|服务器内部错误|系统异常|服务异常').hasMatch(widget.data ?? ''),
    )
    .evaluate()
    .isNotEmpty;

Future<void> selectSchool(WidgetTester tester) async {
  final Finder dropdown = find.byType(DropdownButtonFormField<int>);
  if (dropdown.evaluate().isEmpty) {
    debugPrint('SELECT_SCHOOL|no_dropdown');
    return;
  }
  await settle(tester, 3);
  if (find.text(schoolName).evaluate().isNotEmpty) {
    debugPrint('SELECT_SCHOOL|already_selected');
    return;
  }
  await tester.tap(dropdown.first);
  await settle(tester, 1);
  final int itemCount = find.byType(DropdownMenuItem).evaluate().length;
  debugPrint('SELECT_SCHOOL|expanded items=$itemCount');
  final Finder item = find.text(schoolName);
  if (item.evaluate().isNotEmpty) {
    await tester.tap(item.last);
  } else if (itemCount > 0) {
    await tester.tap(find.byType(DropdownMenuItem).first);
  }
  await settle(tester, 1);
  debugPrint(
    'SELECT_SCHOOL|after selected=${find.text(schoolName).evaluate().isNotEmpty}',
  );
}

/// 验证码坐标桥地址：模拟器内 127.0.0.1 指向自身，需用 10.0.2.2 访问宿主。
const String captchaBridgeHost = String.fromEnvironment(
  'EDU_CAPTCHA_BRIDGE',
  defaultValue: '10.0.2.2:8787',
);

/// 从本机验证码坐标桥读取当前滑块缺口坐标。
Future<Map<String, dynamic>?> latestCaptcha(String username) async {
  final HttpClient client = HttpClient();
  try {
    for (var attempt = 0; attempt < 8; attempt++) {
      try {
        final HttpClientRequest request = await client.getUrl(
          Uri.parse('http://$captchaBridgeHost/captcha/latest'),
        );
        final HttpClientResponse response = await request.close();
        final String body = await response.transform(utf8.decoder).join();
        final Object? decoded = jsonDecode(body);
        if (decoded is Map && decoded['x'] != null) {
          debugPrint(
            'CAPTCHA_BRIDGE|$username|token=${decoded['token']} x=${decoded['x']}',
          );
          return Map<String, dynamic>.from(decoded);
        }
      } catch (error) {
        debugPrint('CAPTCHA_BRIDGE_FAIL|$error');
      }
      await Future<void>.delayed(const Duration(milliseconds: 500));
    }
    return null;
  } finally {
    client.close(force: true);
  }
}

/// 拖动滑块对齐缺口：先用两点标定轨道映射，再精确移动到目标比例。
Future<bool> solveCaptcha(WidgetTester tester, String username) async {
  final Finder sliderFinder = find.byType(Slider);
  if (!await waitFor(
    tester,
    sliderFinder,
    timeout: const Duration(seconds: 20),
  )) {
    debugPrint('CAPTCHA_SLIDE|slider_not_found');
    return false;
  }
  final Map<String, dynamic>? challenge = await latestCaptcha(username);
  if (challenge == null) {
    debugPrint('CAPTCHA_SLIDE|no_coordinate');
    return false;
  }
  final double target = (challenge['x'] as num).toDouble() / (310 - 47);
  debugPrint('CAPTCHA_SLIDE|target=${target.toStringAsFixed(4)}');

  final Rect rect = tester.getRect(sliderFinder);
  final double y = rect.center.dy;
  final TestGesture gesture = await tester.startGesture(
    Offset(rect.left + 2, y),
  );
  await tester.pump(const Duration(milliseconds: 120));

  double read() {
    return tester.widget<Slider>(find.byType(Slider)).value;
  }

  final double x1 = rect.left + rect.width * 0.2;
  await gesture.moveTo(Offset(x1, y));
  await tester.pump(const Duration(milliseconds: 100));
  final double v1 = read();

  final double x2 = rect.left + rect.width * 0.75;
  await gesture.moveTo(Offset(x2, y));
  await tester.pump(const Duration(milliseconds: 100));
  final double v2 = read();

  if ((v2 - v1).abs() < 0.0001) {
    await gesture.up();
    debugPrint('CAPTCHA_SLIDE|calibration_failed v1=$v1 v2=$v2');
    return false;
  }
  final double trackWidth = (x2 - x1) / (v2 - v1);
  final double trackLeft = x1 - v1 * trackWidth;

  double targetX = trackLeft + target * trackWidth;
  await gesture.moveTo(Offset(targetX, y));
  await tester.pump(const Duration(milliseconds: 80));
  double actual = read();
  for (var i = 0; i < 3 && (actual - target).abs() > 0.0015; i++) {
    targetX += (target - actual) * trackWidth;
    await gesture.moveTo(Offset(targetX, y));
    await tester.pump(const Duration(milliseconds: 80));
    actual = read();
  }
  debugPrint(
    'CAPTCHA_SLIDE|track=${trackLeft.toStringAsFixed(1)},${trackWidth.toStringAsFixed(1)} '
    'targetX=${targetX.toStringAsFixed(1)} actual=${actual.toStringAsFixed(4)}',
  );
  await gesture.up();
  await tester.pump(const Duration(milliseconds: 500));
  return true;
}

Future<bool> login(WidgetTester tester, String roleKey, String username) async {
  final Finder loginButton = find.text('安全登录');
  final bool ready = await waitFor(tester, loginButton);
  if (!ready) return false;

  await selectSchool(tester);

  final Finder fields = find.byType(TextFormField);
  if (fields.evaluate().length < 2) return false;
  await tester.enterText(fields.at(0), username);
  await tester.pump(const Duration(milliseconds: 200));
  await tester.enterText(fields.at(1), password);
  await tester.pump(const Duration(milliseconds: 200));

  // 登录前需勾选同意协议，否则登录按钮处于禁用态。
  final Finder consentBox = find.byType(Checkbox);
  if (consentBox.evaluate().isNotEmpty &&
      !(tester.widget<Checkbox>(consentBox.first).value ?? false)) {
    await tester.ensureVisible(consentBox.first);
    await tester.tap(consentBox.first);
    await settle(tester, 1);
  }

  FocusManager.instance.primaryFocus?.unfocus();
  await settle(tester, 1);
  await tester.ensureVisible(loginButton);
  await settle(tester, 1);
  await tester.tap(loginButton);
  await settle(tester, 2);

  // 线上环境启用滑块验证码：出现弹窗时自动取坐标并拖动滑块。
  for (var attempt = 0; attempt < 2; attempt++) {
    final bool dialogVisible = await waitFor(
      tester,
      find.text('安全验证'),
      timeout: const Duration(seconds: 10),
    );
    if (!dialogVisible) break;
    final bool solved = await solveCaptcha(tester, username);
    logResult(roleKey, '滑块验证码($username)', solved, attempt == 0 ? '' : 'retry');
    await settle(tester, 3);
    if (find.text('安全登录').evaluate().isEmpty) break;
  }

  final Finder errorSnack = find.textContaining('登录失败');
  if (errorSnack.evaluate().isNotEmpty) {
    return false;
  }
  // 验证码弹窗未关闭说明登录未完成，不能只凭登录按钮被遮挡判断成功。
  final bool captchaStillOpen = find.text('安全验证').evaluate().isNotEmpty;
  final bool leftLoginPage = find.text('安全登录').evaluate().isEmpty;
  return !captchaStillOpen && leftLoginPage;
}

Future<void> logout(WidgetTester tester, Map<String, Object> role) async {
  final List<String> tabs = (role['tabs']! as List<String>);
  final String profileTab = tabs.last;
  final Finder profile = find.text(profileTab);
  if (profile.evaluate().isNotEmpty) {
    await tester.tap(profile.last);
    await settle(tester, 2);
  }
  final Finder logoutButton = find.textContaining('退出登录');
  if (await reveal(tester, logoutButton)) {
    await tester.tap(logoutButton.first);
    await settle(tester, 2);
    final Finder confirm = find.textContaining('确认');
    if (confirm.evaluate().isNotEmpty) {
      await tester.tap(confirm.last);
      await settle(tester, 2);
    }
  }
}

Future<void> runRole(WidgetTester tester, String roleKey) async {
  final Map<String, Object> role = roles[roleKey]!;
  final String username = role['username']! as String;

  await SessionStorage().clear();

  await tester.pumpWidget(const SmartEducationApp());
  await settle(tester, 1);

  final bool loggedIn = await login(tester, roleKey, username);
  logResult(roleKey, '登录($username)', loggedIn);
  if (!loggedIn) {
    await shot('${roleKey}_00_login_failed');
    return;
  }

  final String marker = role['homeMarker']! as String;
  final bool homeReady = await waitFor(
    tester,
    find.textContaining(marker),
    timeout: const Duration(seconds: 30),
  );
  logResult(roleKey, '首页加载($marker)', homeReady);
  await settle(tester, 2);
  await shot('${roleKey}_01_home');
  if (!homeReady) return;
  logResult(roleKey, '首页真实数据无错误', !pageHasError());

  // 系统消息入口应位于首页右上角铃铛，而不是底部导航。
  final Finder bell = find.byIcon(Icons.notifications_none_rounded);
  if (bell.evaluate().isNotEmpty) {
    await tester.tap(bell.first);
    await settle(tester, 3);
    final bool opened = await waitFor(
      tester,
      find.text('消息中心'),
      timeout: const Duration(seconds: 15),
    );
    logResult(roleKey, '右上角铃铛打开系统消息', opened);
    if (opened) {
      // 消息中心使用自定义头部，没有系统返回键，直接关闭该路由。
      final NavigatorState navigator = tester.state<NavigatorState>(
        find.byType(Navigator).first,
      );
      navigator.pop();
      await settle(tester, 2);
    }
  } else {
    logResult(roleKey, '右上角铃铛打开系统消息', false, '未找到铃铛');
  }

  if (const bool.fromEnvironment('CHECK_ROLE_VISIBILITY')) {
    final container = ProviderScope.containerOf(
      tester.element(find.byType(Scaffold).first),
    );
    final user = container.read(mobileSessionProvider);
    logResult(
      roleKey,
      '服务端角色与登录账号一致',
      user?.role.name == roleKey && user?.username == username,
    );
    logResult(
      roleKey,
      '角色首页路由正确',
      appRouter.routeInformationProvider.value.uri.path == '/$roleKey',
    );
    logResult(roleKey, '角色档案绑定正确', switch (roleKey) {
      'student' => user?.studentId != null && user!.studentId! > 0,
      'parent' =>
        user?.guardianId != null &&
            user!.guardianId! > 0 &&
            user.childStudentIds.isNotEmpty,
      'teacher' =>
        user != null && user.studentId == null && user.guardianId == null,
      _ => false,
    });
    final visibleTexts = <String>{};
    for (var pass = 0; pass < 7; pass++) {
      visibleTexts.addAll(
        tester
            .widgetList<Text>(find.byType(Text))
            .map((widget) => widget.data ?? ''),
      );
      final scroll = find.byType(Scrollable);
      if (scroll.evaluate().isEmpty) break;
      await tester.drag(scroll.first, const Offset(0, -400));
      await tester.pump(const Duration(milliseconds: 250));
    }
    final forbidden = switch (roleKey) {
      'student' => <String>['发布作业', '成绩学情', '孩子'],
      'parent' => <String>[
        '错题本',
        '我的错题',
        '学习计划',
        '心理评测',
        '心灵树洞',
        '发布作业',
        '成绩学情',
      ],
      'teacher' => <String>['心理评测', '心灵树洞', '孩子'],
      _ => <String>[],
    };
    final leaked = forbidden.where(visibleTexts.contains).toList();
    logResult(roleKey, '首页未显示其他角色专属入口', leaked.isEmpty, leaked.join('、'));
    final scroll = find.byType(Scrollable);
    if (scroll.evaluate().isNotEmpty) {
      await tester.drag(scroll.first, const Offset(0, 5000));
      await settle(tester, 1);
    }
  }

  final List<String> tabs = (role['tabs']! as List<String>);
  for (int i = 1; i < tabs.length; i++) {
    final String tab = tabs[i];
    final Finder finder = find.text(tab);
    if (finder.evaluate().isEmpty) {
      logResult(roleKey, '导航-$tab', false, '未找到标签');
      continue;
    }
    await tester.tap(finder.last);
    await settle(tester, 3);
    final Object? error = tester.takeException();
    logResult(
      roleKey,
      '导航-$tab',
      error == null && !pageHasError(),
      error?.toString() ?? '',
    );
    await shot('${roleKey}_tab_${i}_$tab');
    // 底部栏目直接切换，返回首页不应产生新的路由。
    await tester.tap(find.text(tabs.first).last);
    await settle(tester, 1);
  }

  // 回到首页再逐一点击快捷入口。
  final Finder homeTab = find.text(tabs.first);
  if (homeTab.evaluate().isNotEmpty) {
    await tester.tap(homeTab.last);
    await settle(tester, 2);
  }

  final List<String> actions = (role['actions']! as List<String>);
  for (int i = 0; i < actions.length; i++) {
    final String action = actions[i];
    final Finder finder = find.text(action);
    final scroll = find.byType(Scrollable);
    if (scroll.evaluate().isNotEmpty) {
      await tester.drag(scroll.first, const Offset(0, 1600));
      await tester.pump(const Duration(milliseconds: 350));
    }
    if (!await reveal(tester, finder)) {
      logResult(roleKey, '入口-$action', false, '首页未找到入口');
      continue;
    }
    try {
      await tester.ensureVisible(finder.first);
      await tester.pump(const Duration(milliseconds: 300));
      await tester.tap(finder.first, warnIfMissed: false);
    } catch (error) {
      logResult(roleKey, '入口-$action', false, '点击异常 $error');
      continue;
    }
    await settle(tester, 4);
    final Object? error = tester.takeException();
    logResult(
      roleKey,
      '入口-$action',
      error == null && !pageHasError(),
      error?.toString() ?? '',
    );
    await shot('${roleKey}_act_${i + 1}_$action');

    // 返回首页；部分页面没有 AppBar 返回键，直接回到角色首页路由。
    try {
      await tester.pageBack();
    } catch (_) {
      // 部分页面使用自定义返回，退化为系统返回。
    }
    await settle(tester, 2);
    if (find.text(tabs.first).evaluate().isEmpty) {
      appRouter.go('/$roleKey');
      await settle(tester, 2);
    }
  }

  await logout(tester, role);
  logResult(roleKey, '退出登录', find.text('安全登录').evaluate().isNotEmpty);
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  setUpAll(() async {
    try {
      await binding.convertFlutterSurfaceToImage();
    } catch (error) {
      debugPrint('CONVERT_SURFACE_FAIL|$error');
    }
  });

  final Set<String> selectedRoles = enabledRoles
      .split(',')
      .map((String value) => value.trim())
      .where((String value) => value.isNotEmpty)
      .toSet();
  for (final String roleKey in roles.keys.where(
    (String key) => selectedRoles.contains(key),
  )) {
    testWidgets('角色流程: $roleKey', (WidgetTester tester) async {
      await runRole(tester, roleKey);
      final int failed = _results
          .where(
            (String line) =>
                line.startsWith('RESULT|$roleKey|') && line.contains('|FAIL|'),
          )
          .length;
      debugPrint('SUMMARY|$roleKey|failures=$failed');
      expect(
        failed,
        0,
        reason: _results
            .where((line) => line.startsWith('RESULT|$roleKey|'))
            .join('\n'),
      );
    });
  }
}
