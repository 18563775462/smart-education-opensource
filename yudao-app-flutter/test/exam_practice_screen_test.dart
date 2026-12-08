import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/homework/screens/homework_list_screen.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_practice_screen.dart';

Map<String, dynamic> _fixture({
  String state = 'PUBLISHED',
  String stage = 'PRACTICE',
  String? submissionState,
  int revision = 0,
  bool expired = false,
  dynamic earnedScore,
  dynamic sourceRate,
  dynamic practiceRate,
  int? practiceReviewRevision,
}) => <String, dynamic>{
  'id': 7,
  'title': '方程巩固练习',
  'state': state,
  'stage': stage,
  'deadline': DateTime.now()
      .add(Duration(days: expired ? -1 : 1))
      .millisecondsSinceEpoch,
  'questions': <Map<String, dynamic>>[
    <String, dynamic>{
      'questionId': 21,
      'stem': '<p>选择正确结果</p><script>evil()</script>',
      'optionsJson': jsonEncode(<Map<String, String>>[
        <String, String>{'key': 'A', 'content': '<p>5 &lt; 9</p>'},
        <String, String>{'key': 'B', 'content': '<p>9</p>'},
      ]),
      'fullScore': 10,
      // Even a malformed response must not leak these before reviewed/released.
      'answer': '<p>A</p>',
      'analysis': '<p>合成答案解析</p>',
    },
  ],
  'submissions': <Map<String, dynamic>>[
    if (submissionState != null)
      <String, dynamic>{
        'state': submissionState,
        'revision': revision,
        'answers': <Map<String, dynamic>>[
          <String, dynamic>{'questionId': 21, 'text': '服务器旧答案'},
        ],
        'marks': <Map<String, dynamic>>[
          <String, dynamic>{
            'questionId': 21,
            'score': earnedScore,
            'comment': null,
          },
        ],
        'earnedScore': earnedScore,
        'fullScore': 10,
      },
  ],
  'feedback': <Map<String, dynamic>>[
    <String, dynamic>{
      'sourceRate': sourceRate,
      'practiceRate': practiceRate,
      'retestRate': null,
      'practiceReviewRevision': practiceReviewRevision,
      'description': '不同题目难度未校准，不代表掌握',
    },
  ],
};

class _PracticeApi extends ApiClient {
  final calls =
      <
        ({
          String method,
          String path,
          Map<String, dynamic>? query,
          Object? body,
          bool authenticated,
        })
      >[];
  final json = _fixture(submissionState: 'SUBMITTED', revision: 3);
  @override
  Future<dynamic> get(
    String path, {
    Map<String, dynamic>? query,
    bool authenticated = true,
    int? tenantId,
  }) async {
    calls.add((
      method: 'GET',
      path: path,
      query: query,
      body: null,
      authenticated: authenticated,
    ));
    return path.endsWith('/list') ? <Map<String, dynamic>>[json] : json;
  }

  @override
  Future<dynamic> post(
    String path, {
    Map<String, dynamic>? query,
    Object? body,
    bool authenticated = true,
    int? tenantId,
  }) async {
    calls.add((
      method: 'POST',
      path: path,
      query: query,
      body: body,
      authenticated: authenticated,
    ));
    return json;
  }
}

class _PracticeService extends ExamPracticeService {
  _PracticeService(this.json, {this.failSubmit = false, this.failList = false});
  final Map<String, dynamic> json;
  final bool failSubmit;
  bool failList;
  int listCalls = 0;
  int getCalls = 0;
  final attempts = <Map<int, String>>[];
  @override
  Future<List<ExamPractice>> list() async {
    listCalls++;
    if (failList) throw StateError('网络失败');
    return <ExamPractice>[];
  }

  @override
  Future<ExamPractice> get(int id) async {
    getCalls++;
    return ExamPractice.fromJson(json);
  }

  @override
  Future<ExamPractice> submit(
    ExamPractice practice,
    Map<int, String> answers,
  ) async {
    attempts.add(Map<int, String>.of(answers));
    if (failSubmit) throw StateError('网络未确认');
    return ExamPractice.fromJson(json);
  }
}

class _HomeworkService extends MobilePortalService {
  int? selectedChild;
  @override
  Future<List<Map<String, dynamic>>> homeworks({
    int? childId,
    int? status,
    bool teacher = false,
  }) async {
    selectedChild = childId;
    return <Map<String, dynamic>>[];
  }
}

void main() {
  test('练习API只走鉴权self路径，不接受studentId；提交绑定题号和已读取版本', () async {
    final api = _PracticeApi();
    final service = ExamPracticeService(api: api);
    final listed = await service.list();
    final current = await service.get(listed.single.id);
    await service.submit(current, <int, String>{21: ' A ', 999: '不能注入的答案'});
    expect(api.calls.map((c) => c.path), <String>[
      '/education/exam-practice/student/list',
      '/education/exam-practice/student/get',
      '/education/exam-practice/student/submit',
    ]);
    expect(api.calls.every((c) => c.authenticated), true);
    expect(api.calls.first.query, isNull);
    expect(api.calls[1].query, <String, dynamic>{'id': 7});
    expect(api.calls.last.query, isNull);
    expect(api.calls.last.body, <String, dynamic>{
      'id': 7,
      'expectedRevision': 3,
      'answers': <Map<String, dynamic>>[
        <String, dynamic>{'questionId': 21, 'text': 'A'},
      ],
    });
    await service.submit(ExamPractice.fromJson(_fixture()), <int, String>{
      21: 'A',
    });
    expect((api.calls.last.body as Map)['expectedRevision'], 0);
  });

  test('可读题干安全转文字、选择题逐项显示、不把损坏选项JSON直接呈现', () {
    expect(
      practiceReadableText('<p>1 &lt; 2</p><script>evil()</script><p>继续</p>'),
      '1 < 2\n继续',
    );
    expect(practiceOptionLabels('[{"key":"A","content":"<b>5</b>"}]'), <String>[
      'A. 5',
    ]);
    expect(practiceOptionLabels('not-json'), <String>['选项格式无法识别，请联系老师核查。']);
    expect(practiceOptionLabels('{"A":"5"}'), <String>['选项格式无法识别，请联系老师核查。']);
    expect(practiceRateLabel(null, '暂无证据'), '暂无证据');
    expect(practiceRateLabel(0, '暂无证据'), '0%');
  });

  testWidgets('未复核练习不显示答案、解析或评分，空率不伪装为0%', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: ExamPracticeDetailScreen(
          id: 7,
          service: _PracticeService(_fixture(submissionState: 'SUBMITTED')),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('选择正确结果'), findsOneWidget);
    expect(find.text('A. 5 < 9'), findsOneWidget);
    expect(find.textContaining('evil()'), findsNothing);
    expect(find.textContaining('optionsJson'), findsNothing);
    expect(find.textContaining('参考答案：'), findsNothing);
    expect(find.textContaining('解析：合成答案解析'), findsNothing);
    expect(find.textContaining('老师评分'), findsNothing);
    await tester.scrollUntilVisible(
      find.textContaining('原考试关联题：暂无数据'),
      250,
      scrollable: find.byType(Scrollable).first,
    );
    expect(find.textContaining('原考试关联题：暂无数据'), findsOneWidget);
    expect(find.textContaining('练习：暂无记录'), findsOneWidget);
    expect(find.textContaining('0%'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('复核后的零分和零率保留，空分明确未提供', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: ExamPracticeDetailScreen(
          id: 7,
          service: _PracticeService(
            _fixture(
              submissionState: 'REVIEWED',
              earnedScore: 0,
              sourceRate: 0,
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('老师复核总分：0 / 10'), findsOneWidget);
    await tester.scrollUntilVisible(
      find.textContaining('原考试关联题：0%'),
      250,
      scrollable: find.byType(Scrollable).first,
    );
    expect(find.textContaining('原考试关联题：0%'), findsOneWidget);
    expect(find.textContaining('练习：暂无记录'), findsOneWidget);
    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(
      MaterialApp(
        home: ExamPracticeDetailScreen(
          id: 8,
          service: _PracticeService(_fixture(submissionState: 'REVIEWED')),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('老师复核总分：未提供 / 10'), findsOneWidget);
    expect(find.textContaining('老师评分 未提供 / 10'), findsOneWidget);
    expect(find.text('参考答案：A'), findsOneWidget);
  });

  testWidgets('再测已复核但未截止仍不显示参考答案', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: ExamPracticeDetailScreen(
          id: 7,
          service: _PracticeService(
            _fixture(stage: 'RETEST', submissionState: 'REVIEWED'),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('参考答案：'), findsNothing);
    expect(find.textContaining('解析：合成答案解析'), findsNothing);
    expect(
      find.byType(TextField).evaluate().single.widget,
      isA<TextField>().having((f) => f.enabled, 'disabled', false),
    );
  });

  testWidgets('再测反馈不展示内部复核版本号，也不泄露参考答案', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: ExamPracticeDetailScreen(
          id: 7,
          service: _PracticeService(
            _fixture(
              stage: 'RETEST',
              submissionState: 'REVIEWED',
              practiceReviewRevision: 2,
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.textContaining('前次练习冻结复核版本'), findsNothing);
    expect(find.textContaining('参考答案：'), findsNothing);
  });

  test('再测答案必须本人复核且截止或关闭，未知stage不能提前解锁', () {
    expect(
      ExamPractice.fromJson(
        _fixture(stage: 'RETEST', expired: true),
      ).canSeeReference,
      false,
    );
    expect(
      ExamPractice.fromJson(
        _fixture(stage: 'RETEST', submissionState: 'REVIEWED', expired: true),
      ).canSeeReference,
      true,
    );
    expect(
      ExamPractice.fromJson(
        _fixture(stage: 'RETEST', state: 'CLOSED', submissionState: 'REVIEWED'),
      ).canSeeReference,
      true,
    );
    expect(
      ExamPractice.fromJson(
        _fixture(stage: 'UNKNOWN', submissionState: 'REVIEWED'),
      ).canSeeReference,
      false,
    );
  });

  testWidgets('空答案不提交，成功提交可更新界面且没有Future setState异常', (tester) async {
    final service = _PracticeService(_fixture());
    await tester.pumpWidget(
      MaterialApp(home: ExamPracticeDetailScreen(id: 7, service: service)),
    );
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(
      find.text('提交作答'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.tap(find.text('提交作答'));
    await tester.pumpAndSettle();
    expect(service.attempts, isEmpty);
    expect(find.text('请完成每一道题，不能用空答案替代作答'), findsOneWidget);
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), 'A，完整步骤');
    await tester.scrollUntilVisible(
      find.text('提交作答'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.tap(find.text('提交作答'));
    await tester.pumpAndSettle();
    expect(service.attempts.single[21], 'A，完整步骤');
    expect(find.text('已提交，等待老师人工批改'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('弱网提交失败、刷新版本和重试均保留本页输入', (tester) async {
    final service = _PracticeService(
      _fixture(submissionState: 'SUBMITTED', revision: 2),
      failSubmit: true,
    );
    await tester.pumpWidget(
      MaterialApp(home: ExamPracticeDetailScreen(id: 7, service: service)),
    );
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), '保留完整解题步骤');
    await tester.scrollUntilVisible(
      find.text('重新提交（未复核且截止前）'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.tap(find.text('重新提交（未复核且截止前）'));
    await tester.pumpAndSettle();
    expect(service.attempts.single[21], '保留完整解题步骤');
    expect(find.textContaining('提交还没成功'), findsOneWidget);
    expect(
      (tester.widget<TextField>(find.byType(TextField))).controller!.text,
      '保留完整解题步骤',
    );
    await tester.tap(find.byTooltip('刷新（保留作答）'));
    await tester.pumpAndSettle();
    expect(service.getCalls, 2);
    expect(
      (tester.widget<TextField>(find.byType(TextField))).controller!.text,
      '保留完整解题步骤',
    );
    await tester.scrollUntilVisible(
      find.text('重新提交（未复核且截止前）'),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.tap(find.text('重新提交（未复核且截止前）'));
    await tester.pumpAndSettle();
    expect(service.attempts.length, 2);
    expect(service.attempts.last[21], '保留完整解题步骤');
  });

  testWidgets('学生作业入口能打开本人练习，家长不展示入口也不请求练习', (tester) async {
    final practice = _PracticeService(_fixture());
    final homework = _HomeworkService();
    await tester.pumpWidget(
      MaterialApp(
        home: HomeworkListScreen(service: homework, practiceService: practice),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('分层练习'), findsOneWidget);
    await tester.tap(find.text('分层练习'));
    await tester.pumpAndSettle();
    expect(find.text('分层练习与再测'), findsOneWidget);
    expect(find.text('暂无老师发布给你的练习'), findsOneWidget);
    expect(practice.listCalls, 1);
    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(
      MaterialApp(
        home: HomeworkListScreen(
          childId: 99,
          service: homework,
          practiceService: practice,
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('分层练习'), findsNothing);
    expect(homework.selectedChild, 99);
    expect(practice.listCalls, 1);
  });

  testWidgets('列表加载失败有重试而不是伪装为空', (tester) async {
    final service = _PracticeService(_fixture(), failList: true);
    await tester.pumpWidget(
      MaterialApp(home: ExamPracticeScreen(service: service)),
    );
    await tester.pumpAndSettle();
    expect(find.text('练习加载失败，请检查网络后重试'), findsOneWidget);
    expect(find.text('暂无老师发布给你的练习'), findsNothing);
    await tester.tap(find.text('重试'));
    await tester.pumpAndSettle();
    expect(find.text('练习加载失败，请检查网络后重试'), findsOneWidget);
    expect(find.text('暂无老师发布给你的练习'), findsNothing);
    expect(tester.takeException(), isNull);
    service.failList = false;
    await tester.tap(find.text('重试'));
    await tester.pumpAndSettle();
    expect(find.text('暂无老师发布给你的练习'), findsOneWidget);
    expect(service.listCalls, 3);
  });
}
