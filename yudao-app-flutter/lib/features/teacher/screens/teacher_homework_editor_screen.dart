import 'package:yudao_smart_education_app/core/widgets/mobile_feedback.dart';
import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:yudao_smart_education_app/core/platform/mobile_platform_adapter.dart';
import 'package:yudao_smart_education_app/core/services/agent_v2_session_manager.dart';
import 'package:yudao_smart_education_app/core/services/mobile_portal_service.dart';
import 'package:yudao_smart_education_app/core/widgets/mobile_dashboard_widgets.dart';
import 'package:yudao_smart_education_app/features/teacher/screens/teacher_question_picker_screen.dart';
import 'package:yudao_smart_education_app/utils/server_date_time.dart';
import 'package:yudao_smart_education_app/core/utils/error_messages.dart';
import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class TeacherHomeworkEditorScreen extends StatefulWidget {
  const TeacherHomeworkEditorScreen({
    super.key,
    this.item,
    this.service,
    this.draftSession,
  });

  final Map<String, dynamic>? item;
  final MobilePortalService? service;
  final AgentV2SessionState? draftSession;

  @override
  State<TeacherHomeworkEditorScreen> createState() =>
      _TeacherHomeworkEditorScreenState();
}

class _TeacherHomeworkEditorScreenState
    extends State<TeacherHomeworkEditorScreen> {
  final _formKey = GlobalKey<FormState>();
  late final MobilePortalService _service;
  late final Future<List<Map<String, dynamic>>> _classesFuture;
  late final TextEditingController _title;
  late final TextEditingController _content;
  late DateTime _deadline;
  late bool _allowLate;
  final Set<int> _classIds = <int>{};
  final List<Map<String, dynamic>> _attachments = <Map<String, dynamic>>[];
  int? _subjectId;
  int? _draftId;
  bool _saving = false;
  bool _uploading = false;
  AgentV2SessionState? _draftSession;
  String _generatedDraft = '';
  bool _draftGenerating = false;

  @override
  void initState() {
    super.initState();
    _service = widget.service ?? MobilePortalService();
    _classesFuture = _service.teacherClasses();
    _title = TextEditingController(
      text: widget.item?['title']?.toString() ?? '',
    );
    _content = TextEditingController(
      text: widget.item?['content']?.toString() ?? '',
    );
    _deadline =
        parseServerDateTime(widget.item?['deadline']) ??
        DateTime.now().add(const Duration(days: 2));
    _allowLate = widget.item?['allowLate'] == true;
    // initState 同步执行：类型漂移会直接红屏。
    _subjectId = jsonAsIntOrNull(widget.item?['subjectId']);
    // 注意：id 缺失会让草稿 key 变 null → 不同作业共用同一草稿（串号）。
    _draftId = jsonAsIntOrNull(widget.item?['id']);
    for (final value
        in widget.item?['classIds'] is List
            ? widget.item!['classIds'] as List
            : const <dynamic>[]) {
      if (value is num) _classIds.add(value.toInt());
    }
    for (final raw
        in widget.item?['attachments'] is List
            ? widget.item!['attachments'] as List
            : const <dynamic>[]) {
      if (raw is Map) _attachments.add(Map<String, dynamic>.from(raw));
    }
  }

  @override
  void dispose() {
    _draftSession?.removeListener(_onDraftUpdate);
    _draftSession?.streamingAnswer.removeListener(_onDraftUpdate);
    _title.dispose();
    _content.dispose();
    super.dispose();
  }

  void _onDraftUpdate() {
    final session = _draftSession;
    if (!mounted || session == null) return;
    final assistant = session.messages.where(
      (item) => item.role == 'assistant',
    );
    setState(() {
      _generatedDraft = assistant.isEmpty ? '' : assistant.last.content;
      _draftGenerating = session.sending;
    });
    if (!session.sending) _applyDraft();
  }

  Future<void> _generateDraft(List<Map<String, dynamic>> classes) async {
    if (_draftGenerating) return;
    final topic = _title.text.trim();
    if (topic.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('先填写作业标题，再生成草稿')),
      );
      return;
    }
    final subjectId = _subjectId;
    if (subjectId == null || _classIds.isEmpty) return;
    final assignment = classes.firstWhere(
      (item) => jsonAsIntOrNull(item['subjectId']) == subjectId,
    );
    final classNames = classes
        .where((item) => _classIds.contains(jsonAsIntOrNull(item['classId'])))
        .map((item) => item['className']?.toString() ?? '班级')
        .toSet()
        .join('、');
    final prompt =
        '请为${assignment['subjectName'] ?? '学科'}、$classNames生成一份“$topic”的课后作业要求草稿。'
        '只输出可直接填入作业内容的正文，包含学习目标、具体任务和提交说明；'
        '不要输出标题、Markdown 代码块，不要创建作业、调用写工具或修改任何业务数据。';
    final session =
        _draftSession ??
        widget.draftSession ??
        AgentV2SessionManager.instance.resumeOrCreate(
          contextKey:
              'teacher-homework-draft:${_draftId ?? DateTime.now().microsecondsSinceEpoch}',
        );
    if (_draftSession == null) {
      _draftSession = session;
      session.addListener(_onDraftUpdate);
      session.streamingAnswer.addListener(_onDraftUpdate);
    }
    setState(() {
      _generatedDraft = '';
      _draftGenerating = true;
    });
    try {
      await session.send(prompt);
      _onDraftUpdate();
      _applyDraft();
    } on Object catch (error) {
      if (!mounted) return;
      setState(() => _draftGenerating = false);
      MobileFeedback.failure(
        context,
        userMessage(error, action: 'AI 草稿生成'),
      );
    }
  }

  /// AI 草稿生成后直接写入作业内容，教师无需再手动确认即可发布。
  void _applyDraft() {
    final text = _generatedDraft.trim();
    if (text.isEmpty || text.startsWith('请求失败：') || text.startsWith('生成失败：')) {
      return;
    }
    setState(() => _content.text = text);
  }

  Future<void> _pickQuestions(List<Map<String, dynamic>> classes) async {
    final subjectId = _subjectId;
    if (subjectId == null || _classIds.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请先选择任教学科和班级')),
      );
      return;
    }
    final selectedClasses = classes.where(
      (item) => _classIds.contains(jsonAsIntOrNull(item['classId'])),
    );
    final gradeIds = selectedClasses
        .map((item) => jsonAsIntOrNull(item['gradeId']))
        .toSet();
    if (gradeIds.length != 1 || gradeIds.single == null) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('跨年级作业请分开布置，题目必须与所有目标班级的年级一致')),
      );
      return;
    }
    final assignment = selectedClasses.first;
    final classId = jsonAsInt(assignment['classId']);
    final picked = await Navigator.of(context).push<List<Map<String, dynamic>>>(
      MaterialPageRoute<List<Map<String, dynamic>>>(
        builder: (_) => TeacherQuestionPickerScreen(
          classId: classId,
          subjectId: subjectId,
          gradeName: assignment['gradeName']?.toString().isNotEmpty == true
              ? assignment['gradeName'].toString()
              : '当前年级',
          subjectName: assignment['subjectName']?.toString() ?? '当前学科',
          service: _service,
        ),
      ),
    );
    if (!mounted || picked == null || picked.isEmpty) return;
    final excerpt = formatHomeworkQuestions(picked);
    final existing = _content.text.trim();
    final next = existing.isEmpty ? excerpt : '$existing\n\n$excerpt';
    if (next.length > 20000) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('加入后超过作业内容 20000 字限制，请减少题目')),
      );
      return;
    }
    setState(() => _content.text = next);
    MobileFeedback.showSnackBar(
      context,
      SnackBar(content: Text('已加入 ${picked.length} 道题目；请检查正文后再保存或发布')),
    );
  }

  List<Map<String, dynamic>> _assignmentsFor(
    List<Map<String, dynamic>> classes,
    int subjectId,
  ) => classes
      .where((item) => jsonAsIntOrNull(item['subjectId']) == subjectId)
      .toList(growable: false);

  void _selectSubject(int subjectId, List<Map<String, dynamic>> classes) {
    final allowed = _assignmentsFor(classes, subjectId)
        .map((item) => jsonAsIntOrNull(item['classId']))
        .whereType<int>()
        .toSet();
    setState(() {
      _subjectId = subjectId;
      _classIds.removeWhere((id) => !allowed.contains(id));
      if (_classIds.isEmpty && allowed.isNotEmpty) _classIds.add(allowed.first);
    });
  }

  Future<void> _pickDeadline() async {
    final now = DateTime.now();
    final initial = _deadline.isAfter(now) ? _deadline : now;
    final day = await showDatePicker(
      context: context,
      firstDate: now,
      lastDate: now.add(const Duration(days: 365)),
      initialDate: initial,
    );
    if (!mounted || day == null) return;
    final time = await showTimePicker(
      context: context,
      initialTime: TimeOfDay.fromDateTime(_deadline),
    );
    if (!mounted || time == null) return;
    setState(() {
      _deadline = DateTime(
        day.year,
        day.month,
        day.day,
        time.hour,
        time.minute,
      );
    });
  }

  Future<void> _pickAttachments() async {
    if (_uploading || _attachments.length >= 5) return;
    final picked = await MobilePlatformAdapter.pickFiles();
    if (!mounted || picked.isEmpty) return;
    setState(() => _uploading = true);
    try {
      for (final file in picked.take(5 - _attachments.length)) {
        final uploaded = await _service.uploadFile(file.bytes, file.name);
        if (!mounted) return;
        setState(() {
          _attachments.add(<String, dynamic>{
            'fileId': uploaded['id'],
            'fileName': uploaded['name'] ?? file.name,
          });
        });
      }
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '附件上传'),
      );
      }
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  Future<void> _save({required bool publish}) async {
    if (_saving || _uploading) return;
    if (!(_formKey.currentState?.validate() ?? false)) return;
    if (_subjectId == null || _classIds.isEmpty) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('请选择任教学科和至少一个班级')),
      );
      return;
    }
    if (!_deadline.isAfter(DateTime.now())) {
      MobileFeedback.showSnackBar(
        context,
        const SnackBar(content: Text('截止时间必须晚于当前时间')),
      );
      return;
    }
    setState(() => _saving = true);
    try {
      final id = await _service.saveHomework(<String, dynamic>{
        if (_draftId != null) 'id': _draftId,
        'subjectId': _subjectId,
        'title': _title.text.trim(),
        'content': _content.text.trim(),
        'deadline': _deadline.millisecondsSinceEpoch,
        'allowLate': _allowLate,
        'classIds': _classIds.toList(growable: false),
        'attachments': _attachments,
      });
      _draftId = id;
      if (publish) {
        try {
          await _service.publishHomework(id);
        } on Object catch (error) {
          if (mounted) {
            MobileFeedback.success(context, '草稿已保存，但发布失败，可重试：$error');
          }
          return;
        }
      }
      if (!mounted) return;
      MobileFeedback.showSnackBar(
        context,
        SnackBar(content: Text(publish ? '作业已发布' : '草稿已保存')),
      );
      Navigator.of(context).pop(true);
    } on Object catch (error) {
      if (mounted) {
        MobileFeedback.failure(
        context,
        userMessage(error, action: '保存作业'),
      );
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    backgroundColor: MobilePalette.canvasOf(context),
    appBar: AppBar(title: Text(widget.item == null ? '新建作业' : '编辑作业草稿')),
    body: FutureBuilder<List<Map<String, dynamic>>>(
      future: _classesFuture,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Center(child: CircularProgressIndicator());
        }
        if (snapshot.hasError) {
          return Center(child: Text(userMessage(snapshot.error, action: '任课安排加载')));
        }
        final classes = snapshot.data ?? const <Map<String, dynamic>>[];
        if (classes.isEmpty) {
          return const Center(child: Text('当前没有有效任课安排，无法创建作业'));
        }
        final subjects = <int, String>{
          for (final item in classes)
            if (item['subjectId'] is num)
              jsonAsInt(item['subjectId']):
                  item['subjectName']?.toString() ?? '学科',
        };
        final subjectId = subjects.containsKey(_subjectId)
            ? _subjectId!
            : subjects.keys.first;
        if (_subjectId != subjectId) {
          _subjectId = subjectId;
          _classIds.clear();
        }
        final assignments = _assignmentsFor(classes, subjectId);
        final availableClassIds = assignments
            .map((item) => jsonAsIntOrNull(item['classId']))
            .whereType<int>()
            .toSet();
        _classIds.removeWhere((id) => !availableClassIds.contains(id));
        if (_classIds.isEmpty && availableClassIds.isNotEmpty) {
          _classIds.add(availableClassIds.first);
        }
        return Form(
          key: _formKey,
          child: ListView(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 120),
            children: <Widget>[
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const MobileSectionTitle(title: '科目与班级'),
                    const SizedBox(height: 10),
                    DropdownButtonFormField<int>(
                      initialValue: subjectId,
                      decoration: const InputDecoration(labelText: '任教学科'),
                      items: <DropdownMenuItem<int>>[
                        for (final entry in subjects.entries)
                          DropdownMenuItem(
                            value: entry.key,
                            child: Text(entry.value),
                          ),
                      ],
                      onChanged: _saving
                          ? null
                          : (value) {
                              if (value != null) _selectSubject(value, classes);
                            },
                    ),
                    const SizedBox(height: 10),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: <Widget>[
                        for (final assignment in assignments)
                          FilterChip(
                            label: Text(
                              assignment['className']?.toString() ?? '班级',
                            ),
                            selected: _classIds.contains(
                              jsonAsInt(assignment['classId']),
                            ),
                            selectedColor: MobilePalette.sky,
                            checkmarkColor: MobilePalette.blue,
                            labelStyle: const TextStyle(
                              color: MobilePalette.ink,
                              fontWeight: FontWeight.w600,
                            ),
                            side: const BorderSide(color: MobilePalette.border),
                            onSelected: _saving
                                ? null
                                : (selected) {
                                    final classId =
                                        jsonAsInt(assignment['classId']);
                                    setState(() {
                                      if (selected) {
                                        _classIds.add(classId);
                                      } else {
                                        _classIds.remove(classId);
                                      }
                                    });
                                  },
                          ),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const MobileSectionTitle(title: '从题库选题'),
                    const SizedBox(height: 8),
                    const Text(
                      '按任教学科和年级选择题目，只加入题干与选项，不公开正确答案或解析。',
                      style: TextStyle(color: MobilePalette.muted, height: 1.5),
                    ),
                    const SizedBox(height: 8),
                    OutlinedButton.icon(
                      onPressed: _saving ? null : () => _pickQuestions(classes),
                      icon: const Icon(Icons.library_books_outlined),
                      label: const Text('选择题库题目'),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const MobileSectionTitle(title: '作业内容'),
                    const SizedBox(height: 8),
                    TextFormField(
                      controller: _title,
                      maxLength: 200,
                      decoration: const InputDecoration(labelText: '作业标题'),
                      validator: (value) =>
                          (value?.trim().isEmpty ?? true) ? '请输入作业标题' : null,
                    ),
                    const SizedBox(height: 8),
                    TextFormField(
                      controller: _content,
                      minLines: 6,
                      maxLines: 8,
                      maxLength: 20000,
                      decoration: const InputDecoration(
                        labelText: '作业要求',
                        alignLabelWithHint: true,
                        hintText: '说明完成内容、提交方式和注意事项',
                      ),
                      validator: (value) =>
                          (value?.trim().isEmpty ?? true) ? '请输入作业要求' : null,
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const MobileSectionTitle(title: 'AI 生成草稿'),
                    const SizedBox(height: 8),
                    Row(
                      children: <Widget>[
                        FilledButton.icon(
                          onPressed: _draftGenerating || _saving
                              ? null
                              : () => _generateDraft(classes),
                          icon: const Icon(Icons.auto_awesome_rounded),
                          label: Text(_draftGenerating ? '正在生成…' : 'AI 生成草稿'),
                        ),
                        if (_draftGenerating) ...<Widget>[
                          const SizedBox(width: 8),
                          TextButton(
                            onPressed: () => _draftSession?.stop(),
                            child: const Text('停止'),
                          ),
                        ],
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              MobileSectionCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const MobileSectionTitle(title: '截止与附件'),
                    const SizedBox(height: 8),
                    ListTile(
                      contentPadding: EdgeInsets.zero,
                      leading: const Icon(
                        Icons.event_rounded,
                        color: MobilePalette.blue,
                      ),
                      title: const Text('截止时间'),
                      subtitle: Text(
                        DateFormat('yyyy-MM-dd HH:mm').format(_deadline),
                      ),
                      trailing: const Icon(Icons.chevron_right_rounded),
                      onTap: _saving ? null : _pickDeadline,
                    ),
                    SwitchListTile.adaptive(
                      contentPadding: EdgeInsets.zero,
                      title: const Text('允许截止后提交'),
                      value: _allowLate,
                      onChanged: _saving
                          ? null
                          : (value) => setState(() => _allowLate = value),
                    ),
                    OutlinedButton.icon(
                      onPressed:
                          _saving || _uploading || _attachments.length >= 5
                          ? null
                          : _pickAttachments,
                      icon: const Icon(Icons.attach_file_rounded),
                      label: Text(_uploading ? '上传中…' : '添加附件（最多 5 个）'),
                    ),
                    for (final attachment in _attachments)
                      ListTile(
                        contentPadding: EdgeInsets.zero,
                        leading: const Icon(Icons.insert_drive_file_outlined),
                        title: Text(attachment['fileName']?.toString() ?? '附件'),
                        trailing: IconButton(
                          tooltip: '移除附件',
                          onPressed: _saving
                              ? null
                              : () => setState(
                                  () => _attachments.remove(attachment),
                                ),
                          icon: const Icon(Icons.close_rounded),
                        ),
                      ),
                  ],
                ),
              ),
            ],
          ),
        );
      },
    ),
    bottomNavigationBar: SafeArea(
      top: false,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 10, 16, 12),
        child: Row(
          children: <Widget>[
            Expanded(
              child: OutlinedButton(
                onPressed: _saving || _uploading
                    ? null
                    : () => _save(publish: false),
                child: const Text('保存草稿'),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: FilledButton(
                onPressed: _saving || _uploading
                    ? null
                    : () => _save(publish: true),
                child: Text(_saving ? '处理中…' : '确认发布'),
              ),
            ),
          ],
        ),
      ),
    ),
  );
}
