import 'dart:async';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';

/// 用户友好错误文案测试。
///
/// 背景：项目原有 50+ 处把 `$error`（异常的 toString）直接展示给用户，
/// 用户会看到 `DioException [connection error]: SocketException: ... errno = 61`
/// 这类技术细节。本文件验证统一转换层的行为。
void main() {
  group('服务端业务提示透传', () {
    test('面向用户的业务提示原样返回', () {
      const error = ApiException('作业已截止，无法提交');
      expect(errorReason(error), '作业已截止，无法提交');
      expect(userMessage(error, action: '提交'), '提交失败，作业已截止，无法提交');
    });

    test('技术性提示被替换为通用文案', () {
      const error = ApiException(
        'DioException [connection error]: SocketException errno = 61',
      );
      final reason = errorReason(error);
      expect(reason, isNot(contains('DioException')));
      expect(reason, isNot(contains('errno')));
      expect(reason, isNot(contains('SocketException')));
    });

    test('包含 URL 的提示被视为技术信息', () {
      const error = ApiException('failed to load https://api.example.com/x');
      expect(errorReason(error), isNot(contains('http')));
    });

    test('包含 package: 的提示被视为技术信息', () {
      const error = ApiException('at package:app/main.dart:12');
      expect(errorReason(error), isNot(contains('package:')));
    });
  });

  group('HTTP 状态码映射', () {
    test('401 → 登录失效', () {
      const error = ApiException('unauthorized', statusCode: 401);
      expect(errorReason(error), '登录状态已失效，请重新登录');
    });

    test('403 → 无权限', () {
      const error = ApiException('forbidden', statusCode: 403);
      expect(errorReason(error), '没有权限执行该操作');
    });

    test('404 → 内容不存在', () {
      const error = ApiException('not found', statusCode: 404);
      expect(errorReason(error), '请求的内容不存在');
    });

    test('409 → 数据已变更', () {
      const error = ApiException('conflict', statusCode: 409);
      expect(errorReason(error), '数据已被修改，请刷新后重试');
    });

    test('429 → 操作过频', () {
      const error = ApiException('too many', statusCode: 429);
      expect(errorReason(error), '操作过于频繁，请稍后再试');
    });

    test('5xx → 服务不可用', () {
      for (final code in <int>[500, 502, 503]) {
        expect(
          errorReason(ApiException('server error', statusCode: code)),
          '服务暂时不可用，请稍后重试',
        );
      }
    });

    test('未知状态码 → 透传服务端业务提示', () {
      // 418 无明确语义，此时服务端文案（若面向用户）比通用文案更有价值。
      const error = ApiException('本次作业不支持补交', statusCode: 418);
      expect(errorReason(error), '本次作业不支持补交');
    });

    test('未知状态码且文案像技术报错 → 通用文案', () {
      const error = ApiException('DioException errno = 5', statusCode: 418);
      expect(errorReason(error), '请稍后重试');
    });

    test('statusCode 缺失时回退到 code', () {
      const error = ApiException('unauthorized', code: 401);
      expect(errorReason(error), '登录状态已失效，请重新登录');
    });

    test('真实链路：HTTP 200 + body.code 仍按 code 映射（回归）', () {
      // 后端 GlobalExceptionHandler 不设 HTTP status，业务错误一律
      // HTTP 200 + body.code。若判据写成 `statusCode ?? code`，
      // 这里会错误地返回服务端文案，所有状态码映射沦为死代码。
      for (final entry in <int, String>{
        401: '登录状态已失效，请重新登录',
        403: '没有权限执行该操作',
        404: '请求的内容不存在',
        409: '数据已被修改，请刷新后重试',
        429: '操作过于频繁，请稍后再试',
        500: '服务暂时不可用，请稍后重试',
      }.entries) {
        final error = ApiException(
          '服务端原始文案',
          code: entry.key,
          statusCode: 200,
        );
        expect(
          errorReason(error),
          entry.value,
          reason: 'code=${entry.key} + statusCode=200 应按 code 映射',
        );
      }
    });
  });

  group('网络异常识别', () {
    test('SocketException', () {
      final error = const SocketException('Connection refused');
      expect(errorReason(error), '网络连接不可用，请检查网络后重试');
    });

    test('Failed host lookup', () {
      final error = Exception('SocketException: Failed host lookup: api.x.com');
      expect(errorReason(error), '网络连接不可用，请检查网络后重试');
    });

    test('TimeoutException', () {
      final error = TimeoutException('timed out');
      expect(errorReason(error), '请求超时，请稍后重试');
    });

    test('连接超时文案', () {
      final error = Exception('DioExceptionType.connectionTimeout');
      expect(errorReason(error), '请求超时，请稍后重试');
    });

    test('TLS 握手失败', () {
      final error = Exception('HandshakeException: CERTIFICATE_VERIFY_FAILED');
      expect(errorReason(error), '安全连接失败，请检查网络环境后重试');
    });

    test('网络原始报文不透出（回归：曾泄露 Connection refused）', () {
      for (final raw in <String>[
        '无法连接服务器：Connection refused',
        '无法连接服务器：Connection closed before full header was received',
        '无法连接服务器：Connection reset by peer',
      ]) {
        final reason = errorReason(ApiException(raw));
        expect(
          reason,
          isNot(contains('Connection')),
          reason: '"$raw" 不应把英文网络报错透给用户',
        );
      }
    });

    test('JSON 格式异常', () {
      final error = const FormatException('Unexpected character');
      expect(errorReason(error), '数据格式异常，请稍后重试');
    });

    test('操作取消', () {
      final error = Exception('request cancelled by user');
      expect(errorReason(error), '操作已取消');
    });
  });

  group('兜底不泄露技术细节', () {
    test('未知异常不返回原始 toString', () {
      final error = StateError('internal state broken at /Users/x/y.dart:42');
      final reason = errorReason(error);
      expect(reason, isNot(contains('StateError')));
      expect(reason, isNot(contains('/Users/')));
      expect(reason, '请稍后重试');
    });

    test('null 异常', () {
      expect(errorReason(null), '请稍后重试');
      expect(userMessage(null, action: '加载'), '加载失败，请稍后重试');
    });
  });

  group('userMessage 拼接', () {
    test('带动作前缀', () {
      expect(
        userMessage(const ApiException('作业已截止'), action: '提交'),
        '提交失败，作业已截止',
      );
    });

    test('无动作时只返回原因', () {
      expect(userMessage(const ApiException('作业已截止')), '作业已截止');
    });

    test('空动作等同无动作', () {
      expect(userMessage(const ApiException('作业已截止'), action: ''), '作业已截止');
    });

    test('返回值永不为空', () {
      for (final error in <Object?>[
        null,
        Exception('x'),
        const ApiException(''),
        StateError('y'),
      ]) {
        expect(userMessage(error, action: '加载'), isNotEmpty);
        expect(errorReason(error), isNotEmpty);
      }
    });
  });
}
