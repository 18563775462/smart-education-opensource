import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_question_picker_screen.dart';

class _PickerService extends MobilePortalService {
  int? classId;
  int? subjectId;
  int? bankId;

  @override
  Future<MobilePage> teacherQuestionBanksPage(
    int classId, {
    required int subjectId,
    int pageNo = 1,
    int pageSize = 20,
  }) async {
    this.classId = classId;
    this.subjectId = subjectId;
    return const MobilePage(
      items: <Map<String, dynamic>>[
        <String, dynamic>{'id': 31, 'name': '七年级数学公共题库'},
      ],
      total: 1,
    );
  }

  @override
  Future<MobilePage> teacherQuestionsPage(
    int classId, {
    required int subjectId,
    required int bankId,
    String? keyword,
    int pageNo = 1,
    int pageSize = 20,
  }) async {
    this.classId = classId;
    this.subjectId = subjectId;
    this.bankId = bankId;
    return const MobilePage(
      items: <Map<String, dynamic>>[
        <String, dynamic>{
          'id': 101,
          'questionType': 1,
          'stem': '<p>函数 y=x²+1 的顶点是？</p>',
          'optionsJson':
              '[{"key":"A","content":"(0,1)"},{"key":"B","content":"(1,0)"}]',
          'answer': 'A',
          'analysis': '令 x=0 得 y=1',
          'defaultScore': 5,
        },
      ],
      total: 1,
    );
  }
}

void main() {
  test('摘录只包含题干和选项，不包含答案和解析', () {
    final text = homeworkQuestionText(<String, dynamic>{
      'questionType': 1,
      'stem': '<p>计算 1 &lt; 2 是否正确？</p>',
      'optionsJson': '[{"key":"A","content":"正确"},{"key":"B","content":"错误"}]',
      'answer': 'A',
      'analysis': '正确答案为 A',
    });
    expect(text, contains('计算 1 < 2 是否正确？'));
    expect(text, contains('A. 正确'));
    expect(text, isNot(contains('正确答案为 A')));
    expect(text, isNot(contains('答案：A')));
  });

  test('媒体题和不完整的选择题不被静默转换', () {
    expect(
      homeworkQuestionText(<String, dynamic>{
        'stem': '<img src="private.png">求面积',
        'questionType': 6,
      }),
      isNull,
    );
    expect(
      homeworkQuestionText(<String, dynamic>{
        'stem': '选择正确答案',
        'questionType': 1,
        'optionsJson': '[]',
      }),
      isNull,
    );
  });

  testWidgets('选题页按任教范围加载并返回所选题目', (tester) async {
    final service = _PickerService();
    List<Map<String, dynamic>>? selected;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => FilledButton(
              onPressed: () async {
                selected = await Navigator.of(context)
                    .push<List<Map<String, dynamic>>>(
                      MaterialPageRoute<List<Map<String, dynamic>>>(
                        builder: (_) => TeacherQuestionPickerScreen(
                          classId: 17,
                          subjectId: 8,
                          gradeName: '七年级',
                          service: service,
                        ),
                      ),
                    );
              },
              child: const Text('打开选题'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('打开选题'));
    await tester.pumpAndSettle();
    expect(service.classId, 17);
    expect(service.subjectId, 8);
    expect(service.bankId, 31);
    expect(find.textContaining('正确答案为 A'), findsNothing);
    await tester.tap(find.byType(CheckboxListTile));
    await tester.pumpAndSettle();
    await tester.tap(find.text('加入作业（1 题）'));
    await tester.pumpAndSettle();
    expect(selected?.single['id'], 101);
  });
}
