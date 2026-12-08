import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yudao_smart_education_app/features/learning/screens/exam_report_screen.dart';

void main() {
  testWidgets('考试详情展示真实总分、单科成绩及总排名', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final scores = <Map<String, dynamic>>[
      <String, dynamic>{
        'examId': 51,
        'examName': '期中考试',
        'examStartDate': '2026-04-18',
        'subjectName': '数学',
        'score': 80,
        'fullScore': 100,
        'examTotalScore': 170,
        'examTotalFullScore': 200,
        'examClassRank': 2,
        'examClassRankTotal': 35,
        'examGradeRank': 15,
        'examGradeRankTotal': 300,
      },
      <String, dynamic>{
        'examId': 51,
        'examName': '期中考试',
        'subjectName': '英语',
        'score': 90,
        'fullScore': 100,
      },
    ];
    await tester.pumpWidget(
      MaterialApp(home: ExamReportScreen(examId: 51, scores: scores)),
    );
    await tester.pumpAndSettle();

    expect(find.text('期中考试'), findsOneWidget);
    expect(find.text('170'), findsOneWidget);
    expect(find.text('80/100'), findsOneWidget);
    expect(find.text('90/100'), findsOneWidget);
    expect(find.text('2 / 35'), findsOneWidget);
    expect(find.text('15 / 300'), findsOneWidget);
  });

  testWidgets('科目成绩未录完时不显示误导性的总排名', (tester) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(
      const MaterialApp(
        home: ExamReportScreen(
          examId: 51,
          scores: <Map<String, dynamic>>[
            <String, dynamic>{
              'examId': 51,
              'examName': '期中考试',
              'subjectName': '数学',
              'score': 80,
              'fullScore': 100,
              'examComplete': false,
              'examClassRank': 1,
              'examClassRankTotal': 35,
            },
          ],
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.textContaining('部分科目成绩尚未录入'), findsOneWidget);
    expect(find.text('1 / 35'), findsNothing);
  });
}
