import 'package:yudao_smart_education_app/core/network/api_client.dart';

class PortalDashboardService {
  PortalDashboardService({ApiClient? apiClient})
    : _api = apiClient ?? ApiClient.shared;

  final ApiClient _api;

  Future<Map<String, dynamic>> getProfile() async {
    final data = await _api.get('/education/mobile/me/profile');
    return data is Map ? Map<String, dynamic>.from(data) : <String, dynamic>{};
  }

  Future<List<Map<String, dynamic>>> getChildren() async {
    final data = await _api.get('/education/mobile/parent/children');
    return data is List
        ? data
              .whereType<Map>()
              .map((item) => Map<String, dynamic>.from(item))
              .toList(growable: false)
        : const <Map<String, dynamic>>[];
  }

  Future<List<Map<String, dynamic>>> getScores({
    int? studentId,
    int pageSize = 12,
  }) async {
    final data = await _api.get(
      studentId == null
          ? '/education/mobile/me/scores'
          : '/education/mobile/parent/children/$studentId/scores',
    );
    return data is List
        ? data
              .whereType<Map>()
              .map((item) => Map<String, dynamic>.from(item))
              .take(pageSize)
              .toList(growable: false)
        : const <Map<String, dynamic>>[];
  }
}
