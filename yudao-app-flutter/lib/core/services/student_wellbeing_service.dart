import 'dart:typed_data';

import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/network/byte_lru_cache.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart' show MobilePage;

class StudentWellbeingService {
  StudentWellbeingService({ApiClient? apiClient})
    : _api = apiClient ?? ApiClient.shared;
  final ApiClient _api;

  Future<List<Map<String, dynamic>>> scales() async =>
      _list(await _api.get('/education/mobile/me/psych/scales'));
  Future<Map<String, dynamic>> scale(int id) async =>
      _map(await _api.get('/education/mobile/me/psych/scale/$id'));

  Future<List<Map<String, dynamic>>> assessments() async {
    final data = _map(
      await _api.get(
        '/education/mobile/me/psych/assessments',
        query: const <String, dynamic>{'pageNo': 1, 'pageSize': 100},
      ),
    );
    return _list(data['list']);
  }

  /// 提交心理评测。
  ///
  /// [submissionToken] 必须由调用方在进入评测时生成一次并全程复用，
  /// 服务端依赖它做幂等（`selectBySubmissionToken` + 唯一键）。
  /// 若在这里按当前时间现生成，重试会变成一次全新提交，导致同一份
  /// 问卷产生多条评测记录并重复触发心理预警。
  Future<void> submitAssessment({
    required int scaleId,
    required Map<int, int> answers,
    required String submissionToken,
  }) => _api.post(
    '/education/mobile/me/psych/assessment/submit',
    body: <String, dynamic>{
      'studentId': 0,
      'scaleId': scaleId,
      'submissionToken': submissionToken,
      'answers': answers.entries
          .map(
            (e) => <String, dynamic>{'questionId': e.key, 'optionId': e.value},
          )
          .toList(),
    },
  );

  /// 生成一次性提交令牌，供页面在进入评测时调用并保存。
  static String newSubmissionToken(int scaleId) =>
      '${DateTime.now().microsecondsSinceEpoch}-$scaleId';

  /// 树洞列表分页查询。
  ///
  /// 返回 [MobilePage] 以便调用方知道总数、判断是否还有下一页。
  /// 此前固定 `pageNo: 1, pageSize: 50` 且丢弃 `total`，导致第 51 条起
  /// 永久不可见，且分类筛选只能在已加载的 50 条内本地过滤。
  Future<MobilePage> treeholePage({
    bool mine = false,
    int pageNo = 1,
    int pageSize = 20,
    String? category,
  }) async {
    final data = _map(
      await _api.get(
        '/education/psychology/treehole/page',
        query: <String, dynamic>{
          'pageNo': pageNo,
          'pageSize': pageSize,
          'mine': mine,
          // 后端 EduTreeholePageReqVO 已支持 category，筛选交给服务端，
          // 避免"本地只过滤已加载部分"导致分类下明明有内容却显示为空。
          if (category != null && category.isNotEmpty) 'category': category,
        },
      ),
    );
    return MobilePage(
      items: _list(data['list']),
      total: (data['total'] as num?)?.toInt() ?? 0,
    );
  }

  /// 兼容旧调用：只取第一页。
  Future<List<Map<String, dynamic>>> treehole({bool mine = false}) async {
    final data = _map(
      await _api.get(
        '/education/psychology/treehole/page',
        query: <String, dynamic>{'pageNo': 1, 'pageSize': 50, 'mine': mine},
      ),
    );
    return _list(data['list']);
  }

  Future<int> createPost(
    String category,
    String content, {
    List<int> mediaFileIds = const <int>[],
  }) async =>
      (await _api.post(
                '/education/psychology/treehole/create',
                body: <String, dynamic>{
                  'category': category,
                  'content': content,
                  'shareMode': 2,
                  'mediaFileIds': mediaFileIds,
                },
              )
              as num)
          .toInt();

  Future<Map<String, dynamic>> uploadTreeholeMedia(
    Uint8List bytes,
    String fileName,
  ) async => _map(
    await _api.upload(
      '/education/psychology/treehole/media/upload',
      bytes,
      fileName,
    ),
  );

  Future<Uint8List> treeholeMediaBytes(int mediaId) async {
    final key = protectedMediaKey('treehole:$mediaId');
    final cached = protectedMediaCache.get(key);
    if (cached != null) return cached;
    final bytes = await _api.downloadBytes(
      '/education/psychology/treehole/media/content',
      query: <String, dynamic>{'id': mediaId},
    );
    protectedMediaCache.put(key, bytes);
    return bytes;
  }

  Future<ProtectedResource> treeholeMediaResource(int mediaId) =>
      _api.protectedResource(
        '/education/psychology/treehole/media/content',
        query: <String, dynamic>{'id': mediaId},
      );
  Future<void> deletePost(int id) => _api.delete(
    '/education/psychology/treehole/delete',
    query: <String, dynamic>{'id': id},
  );
  Future<List<Map<String, dynamic>>> comments(int postId) async {
    final data = _map(
      await _api.get(
        '/education/psychology/treehole/comment/page',
        query: <String, dynamic>{
          'pageNo': 1,
          'pageSize': 100,
          'postId': postId,
        },
      ),
    );
    return _list(data['list']);
  }

  Future<void> comment(int postId, String content) => _api.post(
    '/education/psychology/treehole/comment/create',
    body: <String, dynamic>{'postId': postId, 'content': content},
  );

  static Map<String, dynamic> _map(dynamic value) =>
      value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};
  static List<Map<String, dynamic>> _list(dynamic value) => value is List
      ? value
            .whereType<Map>()
            .map((item) => Map<String, dynamic>.from(item))
            .toList(growable: false)
      : const <Map<String, dynamic>>[];
}
