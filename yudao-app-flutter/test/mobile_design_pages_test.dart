import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/features/exams/screens/exam_schedule_screen.dart';
import 'package:yudao_smart_education_app/features/portal/screens/mobile_timetable_screen.dart';

void main() {
  testWidgets('周课表按星期切换并展示课程详情', (tester) async {
    final service = _DesignPageService();
    await tester.pumpWidget(
      MaterialApp(home: MobileTimetableScreen(service: service)),
    );
    await tester.pumpAndSettle();

    expect(find.text('本周课表'), findsOneWidget);
    await tester.tap(find.text('周一'));
    await tester.pumpAndSettle();
    expect(find.text('数学'), findsOneWidget);
    expect(find.textContaining('北A101'), findsOneWidget);

    await tester.tap(find.text('数学'));
    await tester.pumpAndSettle();
    expect(find.text('课程详情'), findsNothing);
    expect(find.text('任课教师'), findsOneWidget);
    expect(find.text('王老师'), findsOneWidget);
  });

  testWidgets('考试安排支持状态筛选并打开考场详情', (tester) async {
    final service = _DesignPageService();
    await tester.pumpWidget(
      MaterialApp(home: ExamScheduleScreen(service: service)),
    );
    await tester.pumpAndSettle();

    expect(find.text('全部 2'), findsOneWidget);
    expect(find.text('待参加 1'), findsOneWidget);
    await tester.tap(find.text('待参加 1'));
    await tester.pumpAndSettle();
    expect(find.text('未来数学月考'), findsOneWidget);
    expect(find.text('历史语文月考'), findsNothing);

    await tester.tap(find.text('未来数学月考'));
    await tester.pumpAndSettle();
    expect(find.text('考场位置'), findsOneWidget);
    expect(find.text('北校区教学楼 · A301'), findsOneWidget);
    expect(find.text('18 号座位'), findsOneWidget);
  });
}

class _DesignPageService extends MobilePortalService {
  @override
  Future<List<Map<String, dynamic>>> timetable({int? childId}) async =>
      <Map<String, dynamic>>[
        <String, dynamic>{
          'weekDay': 1,
          'lessonNo': 1,
          'subjectName': '数学',
          'teacherName': '王老师',
          'timeSlotName': '第一节',
          'startTime': '08:00',
          'endTime': '08:45',
          'classroom': '北A101',
        },
      ];

  @override
  Future<List<Map<String, dynamic>>> exams({int? childId}) async =>
      <Map<String, dynamic>>[
        <String, dynamic>{
          'id': 1,
          'name': '未来数学月考',
          'subjectName': '数学',
          'startDate': '2099-09-20',
          'endDate': '2099-09-20',
          'building': '北校区教学楼',
          'roomName': 'A301',
          'seatNo': 18,
        },
        <String, dynamic>{
          'id': 2,
          'name': '历史语文月考',
          'subjectName': '语文',
          'startDate': '2020-09-20',
          'endDate': '2020-09-20',
        },
      ];
}
