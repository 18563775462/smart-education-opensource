import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';

class _FakeApiClient extends ApiClient {
  String? path;
  Map<String, dynamic>? query;

  @override
  Future<dynamic> get(
    String path, {
    Map<String, dynamic>? query,
    bool authenticated = true,
    int? tenantId,
  }) async {
    this.path = path;
    this.query = query;
    return <String, dynamic>{
      'list': <Map<String, dynamic>>[
        <String, dynamic>{'id': 91},
      ],
      'total': 65,
    };
  }
}

class _HomeworkApiClient extends ApiClient {
  final List<String> requestedPaths = <String>[];

  @override
  Future<dynamic> get(
    String path, {
    Map<String, dynamic>? query,
    bool authenticated = true,
    int? tenantId,
  }) async {
    requestedPaths.add(path);
    if (path == '/education/mobile/parent/children') {
      return <Map<String, dynamic>>[
        <String, dynamic>{'id': 2},
        <String, dynamic>{'id': 3},
      ];
    }
    if (path == '/education/mobile/parent/children/2/homeworks') {
      return <Map<String, dynamic>>[];
    }
    if (path == '/education/mobile/parent/children/3/homeworks') {
      return <Map<String, dynamic>>[
        <String, dynamic>{'id': 42, 'title': '数学作业'},
      ];
    }
    throw StateError('不应请求 $path');
  }
}

void main() {
  test('家长成长记录分页保持孩子路径与页码', () async {
    final api = _FakeApiClient();
    final page = await MobilePortalService(
      apiClient: api,
    ).growthPage(childId: 12, pageNo: 3);

    expect(api.path, '/education/mobile/parent/children/12/growth');
    expect(api.query, <String, dynamic>{'pageNo': 3, 'pageSize': 30});
    expect(page.total, 65);
    expect(page.items.single['id'], 91);
  });

  test('消息分页传递筛选条件和页码', () async {
    final api = _FakeApiClient();
    final page = await MobilePortalService(
      apiClient: api,
    ).messagesPage(unread: true, pageNo: 2, pageSize: 20);

    expect(api.path, '/education/mobile/messages/page');
    expect(api.query, <String, dynamic>{
      'pageNo': 2,
      'pageSize': 20,
      'unread': true,
    });
    expect(page.total, 65);
  });

  test('教师成长记录分页保留班级、学生和任教学科约束', () async {
    final api = _FakeApiClient();
    final page = await MobilePortalService(
      apiClient: api,
    ).studentClassGrowthPage(7, 23, subjectId: 4, pageNo: 2);

    expect(api.path, '/education/mobile/teacher/classes/7/students/23/growth');
    expect(api.query, <String, dynamic>{
      'pageNo': 2,
      'pageSize': 30,
      'subjectId': 4,
    });
    expect(page.total, 65);
  });

  test('教师选题查询始终带任教班级、学科及题库条件', () async {
    final api = _FakeApiClient();
    final service = MobilePortalService(apiClient: api);
    await service.teacherQuestionBanksPage(17, subjectId: 8, pageNo: 2);
    expect(api.path, '/education/mobile/teacher/classes/17/question-banks');
    expect(api.query, <String, dynamic>{
      'pageNo': 2,
      'pageSize': 20,
      'subjectId': 8,
    });

    await service.teacherQuestionsPage(
      17,
      subjectId: 8,
      bankId: 92,
      keyword: ' 二次函数 ',
      pageNo: 3,
    );
    expect(api.path, '/education/mobile/teacher/classes/17/questions');
    expect(api.query, <String, dynamic>{
      'pageNo': 3,
      'pageSize': 20,
      'subjectId': 8,
      'bankId': 92,
      'keyword': '二次函数',
    });
  });

  test('家长作业消息只在仍绑定的孩子中查找', () async {
    final api = _HomeworkApiClient();
    final homework = await MobilePortalService(
      apiClient: api,
    ).homeworkForMessage(42, parentMode: true, preferredChildId: 999);

    expect(homework?['title'], '数学作业');
    expect(api.requestedPaths.where((path) => path.contains('/999/')), isEmpty);
  });
}
