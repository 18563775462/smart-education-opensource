import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/models/agent_v2_models.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_service.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_session_manager.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_homework_editor_screen.dart';

class _HomeworkService extends MobilePortalService {
  _HomeworkService({this.crossGrade = false});

  final bool crossGrade;
  Map<String, dynamic>? saved;
  final List<Map<String, dynamic>> saves = <Map<String, dynamic>>[];
  int? publishedId;
  int publishAttempts = 0;
  bool failFirstPublish = false;

  @override
  Future<List<Map<String, dynamic>>> teacherClasses() async =>
      <Map<String, dynamic>>[
        <String, dynamic>{
          'classId': 17,
          'className': '七年级（1）班',
          'gradeId': 7,
          'gradeName': '七年级',
          'subjectId': 8,
          'subjectName': '数学',
        },
        if (crossGrade)
          <String, dynamic>{
            'classId': 19,
            'className': '八年级（1）班',
            'gradeId': 8,
            'gradeName': '八年级',
            'subjectId': 8,
            'subjectName': '数学',
          },
        <String, dynamic>{
          'classId': 18,
          'className': '七年级（2）班',
          'gradeId': 7,
          'gradeName': '七年级',
          'subjectId': 9,
          'subjectName': '英语',
        },
      ];

  @override
  Future<MobilePage> teacherQuestionBanksPage(
    int classId, {
    required int subjectId,
    int pageNo = 1,
    int pageSize = 20,
  }) async => const MobilePage(
    items: <Map<String, dynamic>>[
      <String, dynamic>{'id': 31, 'name': '公共题库'},
    ],
    total: 1,
  );

  @override
  Future<MobilePage> teacherQuestionsPage(
    int classId, {
    required int subjectId,
    required int bankId,
    String? keyword,
    int pageNo = 1,
    int pageSize = 20,
  }) async => const MobilePage(
    items: <Map<String, dynamic>>[
      <String, dynamic>{
        'id': 101,
        'questionType': 1,
        'stem': '函数 y=x²+1 的顶点是？',
        'optionsJson':
            '[{"key":"A","content":"(0,1)"},{"key":"B","content":"(1,0)"}]',
        'answer': 'A',
        'analysis': '顶点为 (0,1)',
      },
    ],
    total: 1,
  );

  @override
  Future<int> saveHomework(Map<String, dynamic> body) async {
    saved = body;
    saves.add(body);
    return 71;
  }

  @override
  Future<void> publishHomework(int id) async {
    publishAttempts++;
    if (failFirstPublish && publishAttempts == 1) {
      throw StateError('临时网络错误');
    }
    publishedId = id;
  }
}

class _DraftAgentService extends AgentV2Service {
  String? prompt;

  @override
  Stream<AgentV2Event> chat({
    required String message,
    int? conversationId,
    int? selectedStudentId,
    String? requestId,
    List<int> attachmentIds = const <int>[],
  }) async* {
    prompt = message;
    yield const AgentV2Event(type: 'token', data: '完成二次函数练习，并整理错题。');
    yield const AgentV2Event(type: 'done');
  }

  @override
  Future<List<Map<String, dynamic>>> getActions(int conversationId) async =>
      const <Map<String, dynamic>>[];
}

void main() {
  testWidgets('教师作业编辑页按任课班级保存并发布', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final service = _HomeworkService();
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => ElevatedButton(
              onPressed: () => Navigator.of(context).push<void>(
                MaterialPageRoute<void>(
                  builder: (_) => TeacherHomeworkEditorScreen(service: service),
                ),
              ),
              child: const Text('打开编辑'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('打开编辑'));
    await tester.pumpAndSettle();

    expect(find.text('七年级（1）班'), findsOneWidget);
    await tester.enterText(find.byType(TextFormField).at(0), '二次函数作业');
    await tester.enterText(find.byType(TextFormField).at(1), '完成练习册第 3 页');
    await tester.tap(find.text('确认发布'));
    await tester.pumpAndSettle();

    expect(service.saved?['subjectId'], 8);
    expect(service.saved?['classIds'], <int>[17]);
    expect(service.saved?['title'], '二次函数作业');
    expect(service.publishedId, 71);
  });

  testWidgets('发布失败重试时复用已保存草稿，不生成第二份作业', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final service = _HomeworkService()..failFirstPublish = true;
    await tester.pumpWidget(
      MaterialApp(home: TeacherHomeworkEditorScreen(service: service)),
    );
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextFormField).at(0), '数学练习');
    await tester.enterText(find.byType(TextFormField).at(1), '完成练习');
    await tester.tap(find.text('确认发布'));
    await tester.pumpAndSettle();
    expect(service.publishAttempts, 1);

    await tester.tap(find.text('确认发布'));
    await tester.pumpAndSettle();
    expect(service.saves.length, 2);
    expect(service.saves.first.containsKey('id'), isFalse);
    expect(service.saves.last['id'], 71);
    expect(service.publishedId, 71);
  });

  testWidgets('切换任教学科后只提交该学科的班级', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final service = _HomeworkService();
    await tester.pumpWidget(
      MaterialApp(home: TeacherHomeworkEditorScreen(service: service)),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byType(DropdownButtonFormField<int>));
    await tester.pumpAndSettle();
    await tester.tap(find.text('英语').last);
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField).at(0), '英语阅读');
    await tester.enterText(find.byType(TextFormField).at(1), '阅读短文并回答问题');
    await tester.tap(find.text('保存草稿'));
    await tester.pumpAndSettle();

    expect(service.saved?['subjectId'], 9);
    expect(service.saved?['classIds'], <int>[18]);
  });

  testWidgets('AI 草稿生成后直接填入作业内容', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final agent = _DraftAgentService();
    final session = AgentV2SessionState(agent);
    addTearDown(session.dispose);
    await tester.pumpWidget(
      MaterialApp(
        home: TeacherHomeworkEditorScreen(
          service: _HomeworkService(),
          draftSession: session,
        ),
      ),
    );
    await tester.pumpAndSettle();

    await tester.enterText(find.byType(TextFormField).at(0), '二次函数');
    final button = find.widgetWithText(FilledButton, 'AI 生成草稿').first;
    await tester.drag(find.byType(ListView), const Offset(0, -620));
    await tester.pumpAndSettle();
    await tester.tap(button);
    await tester.pumpAndSettle();
    expect(agent.prompt, contains('二次函数'));
    // 生成完成即写入作业内容，不需要再点「替换内容」。
    expect(
      tester
          .widget<TextFormField>(find.byType(TextFormField).at(1))
          .controller
          ?.text,
      '完成二次函数练习，并整理错题。',
    );
    expect(find.text('替换内容'), findsNothing);
    expect(find.text('追加到内容'), findsNothing);
  });

  testWidgets('教师从题库加入题干选项，但作业正文不包含答案解析', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final service = _HomeworkService();
    await tester.pumpWidget(
      MaterialApp(home: TeacherHomeworkEditorScreen(service: service)),
    );
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('选择题库题目'));
    await tester.tap(find.text('选择题库题目'));
    await tester.pumpAndSettle();
    await tester.tap(find.byType(CheckboxListTile));
    await tester.pumpAndSettle();
    await tester.tap(find.text('加入作业（1 题）'));
    await tester.pumpAndSettle();

    final content = tester
        .widget<TextFormField>(find.byType(TextFormField).at(1))
        .controller!
        .text;
    expect(content, contains('函数 y=x²+1 的顶点是？'));
    expect(content, contains('A. (0,1)'));
    expect(content, isNot(contains('顶点为 (0,1)')));
    expect(content, isNot(contains('答案：A')));
  });

  testWidgets('同一作业选中不同年级班级时禁止从单一年级题库选题', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(
      MaterialApp(
        home: TeacherHomeworkEditorScreen(
          service: _HomeworkService(crossGrade: true),
        ),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text('八年级（1）班'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('选择题库题目'));
    await tester.tap(find.text('选择题库题目'));
    await tester.pump();
    expect(find.textContaining('跨年级作业请分开布置'), findsOneWidget);
    expect(find.text('从题库选题'), findsOneWidget);
  });
}
