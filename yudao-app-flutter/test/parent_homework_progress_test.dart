import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/parent/screens/parent_homework_progress_screen.dart';

class _ParentHomeworkService extends MobilePortalService {
  int? requestedChildId;

  @override
  Future<List<Map<String, dynamic>>> homeworks({
    int? childId,
    int? status,
    bool teacher = false,
  }) async {
    requestedChildId = childId;
    return <Map<String, dynamic>>[
      <String, dynamic>{
        'id': 17,
        'title': '数学作业',
        'subjectName': '数学',
        'deadline': DateTime.now().millisecondsSinceEpoch,
        'submission': <String, dynamic>{
          'status': 2,
          'teacherComment': '思路清楚，继续保持',
        },
      },
    ];
  }
}

void main() {
  testWidgets('家长作业日历只请求当前孩子并展示批改反馈', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final service = _ParentHomeworkService();
    await tester.pumpWidget(
      MaterialApp(
        home: ParentHomeworkProgressScreen(childId: 23, service: service),
      ),
    );
    await tester.pumpAndSettle();

    expect(service.requestedChildId, 23);
    final pageScroll = find.byType(Scrollable).first;
    await tester.scrollUntilVisible(
      find.text('数学作业').first,
      180,
      scrollable: pageScroll,
    );
    expect(find.text('数学作业'), findsWidgets);
    await tester.scrollUntilVisible(
      find.text('已提交 1 / 1 份'),
      180,
      scrollable: pageScroll,
    );
    expect(find.text('已提交 1 / 1 份'), findsOneWidget);
    await tester.scrollUntilVisible(
      find.text('思路清楚，继续保持'),
      180,
      scrollable: pageScroll,
    );
    await tester.ensureVisible(find.text('思路清楚，继续保持'));
    expect(find.text('思路清楚，继续保持'), findsOneWidget);
  });
}
