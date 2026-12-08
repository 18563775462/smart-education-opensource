import 'dart:typed_data';

import 'package:yudao_smart_education_app/core/network/api_client.dart';
import 'package:yudao_smart_education_app/core/network/byte_lru_cache.dart';
import 'package:yudao_smart_education_app/core/network/api_exception.dart';
import 'package:yudao_smart_education_app/core/storage/session_storage.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class MobilePage {
  const MobilePage({required this.items, required this.total});

  final List<Map<String, dynamic>> items;
  final int total;
}

class MobilePortalService {
  MobilePortalService({ApiClient? apiClient, SessionStorage? storage})
    : _api = apiClient ??
          // 未注入自定义 storage 时复用进程级共享实例，
          // 避免每个 Service 各建一个 Dio（各自一个连接池且从不 close）。
          (storage == null
              ? ApiClient.shared
              : ApiClient(storage: storage));
  final ApiClient _api;

  Future<Map<String, dynamic>> profile() async =>
      _map(await _api.get('/education/mobile/me/profile'));

  Future<void> updateContact({String? mobile, String? email, String? avatar}) =>
      _api.put(
        '/education/mobile/me/profile/contact',
        body: <String, dynamic>{
          'mobile': mobile,
          'email': email,
          'avatar': avatar,
        },
      );

  Future<void> updatePassword({
    required String oldPassword,
    required String newPassword,
  }) => _api.put(
    '/system/user/profile/update-password',
    body: <String, dynamic>{
      'oldPassword': oldPassword,
      'newPassword': newPassword,
    },
  );

  Future<List<Map<String, dynamic>>> children() async =>
      _list(await _api.get('/education/mobile/parent/children'));

  Future<List<Map<String, dynamic>>> timetable({int? childId}) async => _list(
    await _api.get(
      childId == null
          ? '/education/mobile/me/timetable'
          : '/education/mobile/parent/children/$childId/timetable',
    ),
  );

  Future<List<Map<String, dynamic>>> scores({int? childId}) async => _list(
    await _api.get(
      childId == null
          ? '/education/mobile/me/scores'
          : '/education/mobile/parent/children/$childId/scores',
    ),
  );

  Future<List<Map<String, dynamic>>> exams({int? childId}) async => _list(
    await _api.get(
      childId == null
          ? '/education/mobile/me/exams'
          : '/education/mobile/parent/children/$childId/exams',
    ),
  );

  Future<Map<String, dynamic>> analysis({int? childId}) async => _map(
    await _api.get(
      childId == null
          ? '/education/mobile/me/learning-analysis'
          : '/education/mobile/parent/children/$childId/learning-analysis',
    ),
  );

  Future<MobilePage> wrongQuestionsPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 30,
  }) => _getPage(
    childId == null
        ? '/education/mobile/me/wrong-questions'
        : '/education/mobile/parent/children/$childId/wrong-questions',
    pageNo: pageNo,
    pageSize: pageSize,
  );

  Future<List<Map<String, dynamic>>> wrongQuestions({int? childId}) async =>
      (await wrongQuestionsPage(childId: childId)).items;

  Future<List<Map<String, dynamic>>> wrongQuestionAttempts(int id) async =>
      _list(
        await _api.get('/education/mobile/me/wrong-questions/$id/attempts'),
      );

  Future<int> saveWrongQuestionAttempt({
    required int id,
    required String answerResult,
    required bool correctFlag,
    int durationSeconds = 0,
  }) async =>
      jsonAsInt(await _api.post(
                '/education/mobile/me/wrong-questions/$id/attempts',
                body: <String, dynamic>{
                  'wrongQuestionId': id,
                  'answerResult': answerResult,
                  'correctFlag': correctFlag,
                  'durationSeconds': durationSeconds,
                },
));

  Future<void> updateWrongQuestionMasterStatus({
    required int id,
    required int masterStatus,
  }) => _api.put(
    '/education/mobile/me/wrong-questions/$id/master-status',
    query: <String, dynamic>{'masterStatus': masterStatus},
  );

  Future<Map<String, dynamic>> practiceOptions() async =>
      _map(await _api.get('/education/mobile/me/practice/options'));

  Future<List<Map<String, dynamic>>> practiceRecommendations({
    int? subjectId,
  }) async => _list(
    await _api.get(
      '/education/mobile/me/practice/recommendations',
      query: <String, dynamic>{'subjectId': subjectId},
    ),
  );

  Future<MobilePage> practiceQuestions({
    required int subjectId,
    int? bankId,
    int? knowledgePointId,
    int pageNo = 1,
    int pageSize = 20,
  }) => _getPage(
    '/education/mobile/me/practice/questions',
    pageNo: pageNo,
    pageSize: pageSize,
    extraQuery: <String, dynamic>{
      'subjectId': subjectId,
      'bankId': bankId,
      'knowledgePointId': knowledgePointId,
    },
  );

  Future<Map<String, dynamic>> submitPractice({
    required int questionId,
    required String answerResult,
    int durationSeconds = 0,
  }) async => _map(
    await _api.post(
      '/education/mobile/me/practice/attempts',
      body: <String, dynamic>{
        'questionId': questionId,
        'answerResult': answerResult,
        'durationSeconds': durationSeconds,
      },
    ),
  );

  Future<Map<String, dynamic>> dailyQuizToday() async =>
      _map(await _api.get('/education/mobile/me/daily-quiz/today'));

  Future<Map<String, dynamic>> startDailyQuiz({bool online = true}) async =>
      _map(
        await _api.post(
          '/education/mobile/me/daily-quiz/start',
          body: <String, dynamic>{'online': online},
        ),
      );

  Future<Map<String, dynamic>> submitDailyQuizAnswer({
    required int quizId,
    required int itemId,
    required String answer,
    int durationSeconds = 0,
  }) async => _map(
    await _api.post(
      '/education/mobile/me/daily-quiz/answer',
      body: <String, dynamic>{
        'quizId': quizId,
        'itemId': itemId,
        'answer': answer,
        'durationSeconds': durationSeconds,
      },
    ),
  );

  Future<MobilePage> learningPlansPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 30,
  }) => _getPage(
    childId == null
        ? '/education/mobile/me/learning-plans'
        : '/education/mobile/parent/children/$childId/learning-plans',
    pageNo: pageNo,
    pageSize: pageSize,
  );

  Future<List<Map<String, dynamic>>> learningPlans({int? childId}) async =>
      (await learningPlansPage(childId: childId)).items;

  Future<int> saveLearningPlan(Map<String, dynamic> body) async =>
      (await _api.post('/education/mobile/me/learning-plans', body: body)
              as num)
          .toInt();

  Future<Map<String, dynamic>> learningPlan(int id) async =>
      _map(await _api.get('/education/mobile/me/learning-plans/$id'));

  Future<Map<String, dynamic>> draftLearningPlan({
    required String subjectName,
    String? weakPoints,
    int days = 7,
  }) async => _map(
    await _api.post(
      '/education/learning-plan/ai/mobile/draft',
      query: <String, dynamic>{
        'subjectName': subjectName,
        'weakPoints': weakPoints,
        'days': days,
      },
    ),
  );

  Future<void> updateLearningPlanProgress({
    required int itemId,
    required int completedCount,
  }) => _api.put(
    '/education/mobile/me/learning-plan/progress',
    query: <String, dynamic>{
      'itemId': itemId,
      'completedCount': completedCount,
    },
  );

  Future<MobilePage> growthPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 30,
  }) => _getPage(
    childId == null
        ? '/education/mobile/me/growth'
        : '/education/mobile/parent/children/$childId/growth',
    pageNo: pageNo,
    pageSize: pageSize,
  );

  Future<List<Map<String, dynamic>>> growth({int? childId}) async =>
      (await growthPage(childId: childId)).items;

  Future<MobilePage> qualityPage({
    int? childId,
    int pageNo = 1,
    int pageSize = 30,
  }) => _getPage(
    childId == null
        ? '/education/mobile/me/quality'
        : '/education/mobile/parent/children/$childId/quality',
    pageNo: pageNo,
    pageSize: pageSize,
  );

  Future<List<Map<String, dynamic>>> quality({int? childId}) async =>
      (await qualityPage(childId: childId)).items;

  Future<List<Map<String, dynamic>>> homeworks({
    int? childId,
    int? status,
    bool teacher = false,
  }) async => _list(
    await _api.get(
      teacher
          ? '/education/mobile/teacher/homeworks'
          : childId == null
          ? '/education/mobile/me/homeworks'
          : '/education/mobile/parent/children/$childId/homeworks',
      query: <String, dynamic>{'status': status},
    ),
  );

  /// 消息只包含作业编号；家长必须先重新读取绑定关系，再逐个走受保护的孩子作业接口。
  Future<Map<String, dynamic>?> homeworkForMessage(
    int homeworkId, {
    bool parentMode = false,
    int? preferredChildId,
  }) async {
    if (!parentMode) {
      return _findHomework(await homeworks(), homeworkId);
    }
    final boundIds = (await children())
        .map((child) => (child['id'] as num?)?.toInt())
        .whereType<int>()
        .toSet();
    final orderedIds = <int>[
      if (preferredChildId != null && boundIds.contains(preferredChildId))
        preferredChildId,
      ...boundIds.where((id) => id != preferredChildId),
    ];
    for (final childId in orderedIds) {
      final homework = _findHomework(
        await homeworks(childId: childId),
        homeworkId,
      );
      if (homework != null) return homework;
    }
    return null;
  }

  static Map<String, dynamic>? _findHomework(
    List<Map<String, dynamic>> items,
    int homeworkId,
  ) {
    for (final item in items) {
      if ((item['id'] as num?)?.toInt() == homeworkId) return item;
    }
    return null;
  }

  Future<void> submitHomework({
    required int homeworkId,
    required String content,
    List<Map<String, dynamic>> attachments = const <Map<String, dynamic>>[],
    List<Map<String, dynamic>> answers = const <Map<String, dynamic>>[],
  }) => _api.post(
    '/education/mobile/me/homework/submit',
    body: <String, dynamic>{
      'homeworkId': homeworkId,
      'content': content,
      'attachments': attachments,
      'answers': answers,
    },
  );

  Future<Map<String, dynamic>> uploadFile(
    Uint8List bytes,
    String fileName,
  ) async {
    final data = await _upload(
      '/education/mobile/file/upload',
      bytes,
      fileName,
    );
    return _map(data);
  }

  Future<String> uploadAvatar(Uint8List bytes, String fileName) async {
    final data = await _upload('/education/mobile/me/avatar', bytes, fileName);
    if (data is! String || data.isEmpty) throw const ApiException('头像上传响应错误');
    return data;
  }

  Future<dynamic> _upload(String endpoint, Uint8List bytes, String fileName) =>
      _api.upload(endpoint, bytes, fileName);

  Future<MobilePage> messagesPage({
    bool? unread,
    int pageNo = 1,
    int pageSize = 30,
  }) => _getPage(
    '/education/mobile/messages/page',
    pageNo: pageNo,
    pageSize: pageSize,
    extraQuery: <String, dynamic>{'unread': unread},
  );

  Future<List<Map<String, dynamic>>> messages({bool? unread}) async =>
      (await messagesPage(unread: unread)).items;

  Future<MobilePage> _getPage(
    String path, {
    required int pageNo,
    required int pageSize,
    Map<String, dynamic> extraQuery = const <String, dynamic>{},
  }) async {
    final data = _map(
      await _api.get(
        path,
        query: <String, dynamic>{
          'pageNo': pageNo,
          'pageSize': pageSize,
          ...extraQuery,
        },
      ),
    );
    final items = _list(data['list']);
    return MobilePage(
      items: items,
      total: (data['total'] as num?)?.toInt() ?? items.length,
    );
  }

  Future<int> unreadCount() async =>
      (await _api.get('/education/mobile/messages/unread-count') as num?)
          ?.toInt() ??
      0;

  Future<void> markRead(int id) => _api.post(
    '/education/mobile/messages/read',
    query: <String, dynamic>{'id': id},
  );

  Future<List<Map<String, dynamic>>> teacherClasses() async =>
      _list(await _api.get('/education/mobile/teacher/classes'));

  Future<MobilePage> teacherPsychWarnings({
    int? warningStatus,
    int? warningLevel,
    int pageNo = 1,
    int pageSize = 20,
  }) => _getPage(
    '/education/mobile/teacher/psych/warnings',
    pageNo: pageNo,
    pageSize: pageSize,
    extraQuery: <String, dynamic>{
      'warningStatus': warningStatus,
      'warningLevel': warningLevel,
    },
  );

  Future<Map<String, dynamic>> teacherPsychWarning(int id) async =>
      _map(await _api.get('/education/mobile/teacher/psych/warnings/$id'));

  Future<void> handleTeacherPsychWarning({
    required int id,
    required int status,
    required String remark,
  }) => _api.post(
    '/education/mobile/teacher/psych/warnings/handle',
    body: <String, dynamic>{'id': id, 'status': status, 'remark': remark},
  );

  Future<MobilePage> teacherExamsPage({
    int pageNo = 1,
    int pageSize = 20,
    int? classId,
    int? subjectId,
  }) => _getPage(
    '/education/mobile/teacher/exams',
    pageNo: pageNo,
    pageSize: pageSize,
    extraQuery: <String, dynamic>{'classId': classId, 'subjectId': subjectId},
  );

  Future<Map<String, dynamic>> teacherExamScoreEntry(int examId) async => _map(
    await _api.get('/education/mobile/teacher/exams/$examId/score-entry'),
  );

  Future<void> saveTeacherExamScores(
    int examId,
    List<Map<String, dynamic>> scores,
  ) => _api.post(
    '/education/mobile/teacher/exams/$examId/scores',
    body: <String, dynamic>{'examId': examId, 'scores': scores},
  );

  Future<List<Map<String, dynamic>>> teacherExamRanks(int examId) async =>
      _list(await _api.get('/education/mobile/teacher/exams/$examId/ranks'));

  Future<Map<String, dynamic>> preGradeHomework(int submissionId) async => _map(
    await _api.post(
      '/education/homework/ai/mobile/pre-grade',
      query: <String, dynamic>{'submissionId': submissionId},
    ),
  );

  /// 题库和题目均按当前教师的有效任课班级、学科由服务端重新鉴权。
  Future<MobilePage> teacherQuestionBanksPage(
    int classId, {
    required int subjectId,
    int pageNo = 1,
    int pageSize = 20,
  }) => _getPage(
    '/education/mobile/teacher/classes/$classId/question-banks',
    pageNo: pageNo,
    pageSize: pageSize,
    extraQuery: <String, dynamic>{'subjectId': subjectId},
  );

  Future<MobilePage> teacherQuestionsPage(
    int classId, {
    required int subjectId,
    required int bankId,
    String? keyword,
    int pageNo = 1,
    int pageSize = 20,
  }) => _getPage(
    '/education/mobile/teacher/classes/$classId/questions',
    pageNo: pageNo,
    pageSize: pageSize,
    extraQuery: <String, dynamic>{
      'subjectId': subjectId,
      'bankId': bankId,
      if (keyword != null && keyword.trim().isNotEmpty)
        'keyword': keyword.trim(),
    },
  );

  Future<List<Map<String, dynamic>>> classStudents(int classId) async => _list(
    await _api.get('/education/mobile/teacher/classes/$classId/students'),
  );

  Future<List<Map<String, dynamic>>> classScores(
    int classId, {
    int? subjectId,
  }) async => _list(
    await _api.get(
      '/education/mobile/teacher/classes/$classId/scores',
      query: <String, dynamic>{'subjectId': subjectId},
    ),
  );

  Future<List<Map<String, dynamic>>> studentClassScores(
    int classId,
    int studentId, {
    required int subjectId,
  }) async => _list(
    await _api.get(
      '/education/mobile/teacher/classes/$classId/students/$studentId/scores',
      query: <String, dynamic>{'subjectId': subjectId},
    ),
  );

  /// 教师只能在自己任教学科、任教班级的上下文中读取学生成长记录。
  Future<MobilePage> studentClassGrowthPage(
    int classId,
    int studentId, {
    required int subjectId,
    int pageNo = 1,
    int pageSize = 30,
  }) => _getPage(
    '/education/mobile/teacher/classes/$classId/students/$studentId/growth',
    pageNo: pageNo,
    pageSize: pageSize,
    extraQuery: <String, dynamic>{'subjectId': subjectId},
  );

  Future<List<Map<String, dynamic>>> studentClassGrowth(
    int classId,
    int studentId, {
    required int subjectId,
  }) async => (await studentClassGrowthPage(
    classId,
    studentId,
    subjectId: subjectId,
  )).items;

  Future<Map<String, dynamic>> classAnalysis(
    int classId, {
    int? subjectId,
  }) async => _map(
    await _api.get(
      '/education/mobile/teacher/classes/$classId/analysis',
      query: <String, dynamic>{'subjectId': subjectId},
    ),
  );

  Future<Map<String, dynamic>> teacherClassDiagnosis(
    int classId, {
    required int subjectId,
  }) async => _map(
    await _api.get(
      '/education/mobile/teacher/classes/$classId/wrong-question-diagnosis',
      query: <String, dynamic>{'subjectId': subjectId},
    ),
  );

  Future<int> saveHomework(Map<String, dynamic> body) async =>
      (await _api.post('/education/mobile/teacher/homework/save', body: body)
              as num)
          .toInt();

  Future<void> publishHomework(int id) => _api.post(
    '/education/mobile/teacher/homework/publish',
    query: <String, dynamic>{'id': id},
  );

  Future<void> closeHomework(int id) => _api.post(
    '/education/mobile/teacher/homework/close',
    query: <String, dynamic>{'id': id},
  );

  Future<List<Map<String, dynamic>>> submissions(int homeworkId) async => _list(
    await _api.get(
      '/education/mobile/teacher/homework/$homeworkId/submissions',
    ),
  );

  Future<void> grade({
    required int submissionId,
    required num score,
    String? comment,
  }) => _api.post(
    '/education/mobile/teacher/homework/grade',
    body: <String, dynamic>{
      'submissionId': submissionId,
      'score': score,
      'comment': comment,
    },
  );

  Future<List<Map<String, dynamic>>> teacherNotices() async =>
      _list(await _api.get('/education/mobile/teacher/notices'));

  Future<int> saveNotice(Map<String, dynamic> body) async =>
      (await _api.post('/education/mobile/teacher/notice/save', body: body)
              as num)
          .toInt();

  Future<void> publishNotice(int id) => _api.post(
    '/education/mobile/teacher/notice/publish',
    query: <String, dynamic>{'id': id},
  );

  Future<Map<String, dynamic>> notice(int id) async =>
      _map(await _api.get('/education/mobile/notices/$id'));

  Future<Uint8List> downloadNoticeAttachmentBytes({
    required int noticeId,
    required int fileId,
  }) async {
    final key = protectedMediaKey('notice:$noticeId:$fileId');
    final cached = protectedMediaCache.get(key);
    if (cached != null) return cached;
    final bytes = await _api.downloadBytes(
      '/education/mobile/notices/$noticeId/attachments/$fileId/download',
    );
    protectedMediaCache.put(key, bytes);
    return bytes;
  }

  /// 作业附件始终通过受保护的移动端下载接口读取，不能拼接公开文件 URL。
  Future<Uint8List> downloadHomeworkAttachmentBytes(int fileId) async {
    final key = protectedMediaKey('homework:$fileId');
    final cached = protectedMediaCache.get(key);
    if (cached != null) return cached;
    final bytes = await _api.downloadBytes(
      '/education/mobile/file/$fileId/download',
    );
    protectedMediaCache.put(key, bytes);
    return bytes;
  }

  static Map<String, dynamic> _map(dynamic value) =>
      value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};

  static List<Map<String, dynamic>> _list(dynamic value) => value is List
      ? value
            .whereType<Map>()
            .map((item) => Map<String, dynamic>.from(item))
            .toList(growable: false)
      : const <Map<String, dynamic>>[];
}
