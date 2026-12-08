import 'dart:convert';
import 'dart:typed_data';

import 'package:http/http.dart' as http;
import 'package:pointycastle/export.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/utils/constants.dart';

class BlockPuzzleCaptcha {
  const BlockPuzzleCaptcha({
    required this.token,
    required this.secretKey,
    required this.originalImageBase64,
    required this.jigsawImageBase64,
  });

  final String token;
  final String secretKey;
  final String originalImageBase64;
  final String jigsawImageBase64;
}

/// 移动端登录使用的滑块拼图验证码。
///
/// aj-captcha 的响应使用 `repCode`，不是芋道通用的 `code` 包装，
/// 因此这里直接调用 HTTP 接口并单独解析，避免复用 ApiClient 的通用解包逻辑。
class CaptchaService {
  CaptchaService({http.Client? client}) : _client = client ?? http.Client();

  final http.Client _client;
  static const int _imageWidth = 310;
  static const int _pieceWidth = 47;
  static const int _pointY = 5;

  Future<BlockPuzzleCaptcha> fetch() async {
    final data = await _post('/system/captcha/get', <String, dynamic>{
      'captchaType': 'blockPuzzle',
    });
    final challenge = _map(data['repData']);
    final token = challenge['token']?.toString() ?? '';
    final secretKey = challenge['secretKey']?.toString() ?? '';
    final original = _imageBase64(challenge['originalImageBase64']);
    final jigsaw = _imageBase64(challenge['jigsawImageBase64']);
    if (token.isEmpty ||
        secretKey.isEmpty ||
        original.isEmpty ||
        jigsaw.isEmpty) {
      throw const ApiException('验证码加载失败，请重试');
    }
    return BlockPuzzleCaptcha(
      token: token,
      secretKey: secretKey,
      originalImageBase64: original,
      jigsawImageBase64: jigsaw,
    );
  }

  /// [ratio] 为拼图块可移动范围的比例（0 表示最左，1 表示最右）。
  Future<String> verify(BlockPuzzleCaptcha captcha, double ratio) async {
    final x = (ratio.clamp(0.0, 1.0) * (_imageWidth - _pieceWidth)).round();
    final pointJson = jsonEncode(<String, int>{'x': x, 'y': _pointY});
    final encryptedPoint = _aesEncrypt(pointJson, captcha.secretKey);

    final data = await _post('/system/captcha/check', <String, dynamic>{
      'captchaType': 'blockPuzzle',
      'token': captcha.token,
      'pointJson': encryptedPoint,
    });
    if (data['repCode']?.toString() != '0000') {
      throw ApiException(data['repMsg']?.toString() ?? '验证码校验失败，请重试');
    }

    // check 成功后的二次校验凭证由客户端按服务端相同算法生成。
    return _aesEncrypt('${captcha.token}---$pointJson', captcha.secretKey);
  }

  Future<Map<String, dynamic>> _post(
    String path,
    Map<String, dynamic> body,
  ) async {
    final uri = Uri.parse('${ApiConstants.baseUrl}$path');
    final response = await _client
        .post(
          uri,
          headers: const <String, String>{
            'Accept': 'application/json',
            'Content-Type': 'application/json; charset=UTF-8',
          },
          body: jsonEncode(body),
        )
        .timeout(const Duration(seconds: 20));
    if (response.statusCode < 200 || response.statusCode >= 300) {
      throw ApiException('验证码服务暂不可用', statusCode: response.statusCode);
    }
    dynamic decoded;
    try {
      decoded = jsonDecode(utf8.decode(response.bodyBytes));
    } on FormatException {
      throw const ApiException('验证码服务返回格式错误');
    }
    if (decoded is! Map) throw const ApiException('验证码服务返回格式错误');
    return Map<String, dynamic>.from(decoded);
  }

  static Map<String, dynamic> _map(Object? value) =>
      value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};

  static String _imageBase64(Object? value) {
    final text = value?.toString().trim() ?? '';
    if (text.isEmpty) return '';
    final comma = text.indexOf(',');
    return text.startsWith('data:') && comma >= 0
        ? text.substring(comma + 1)
        : text;
  }

  /// 与服务端 aj-captcha 保持一致的 AES/ECB/PKCS5Padding（16 字节分组）。
  static String _aesEncrypt(String plainText, String keyText) {
    final keyBytes = Uint8List.fromList(utf8.encode(keyText));
    final cipher = PaddedBlockCipherImpl(PKCS7Padding(), AESEngine());
    cipher.init(
      true,
      PaddedBlockCipherParameters<KeyParameter, CipherParameters?>(
        KeyParameter(keyBytes),
        null,
      ),
    );
    final encrypted = cipher.process(
      Uint8List.fromList(utf8.encode(plainText)),
    );
    return base64Encode(encrypted);
  }
}
