import 'package:flutter/material.dart';
import 'package:yudao_smart_education_app/features/agent/screens/agent_v2_chat_screen.dart';

/// 从作业、错题等学习场景一键进入 Agent，并自动发送预置问题。
/// 身份与学生范围仍由聊天页按当前登录账号提交，调用方不能伪造。
Future<void> openScenarioAgent(
  BuildContext context, {
  required String prompt,
  String audienceLabel = '学生',
  int? studentId,
  String? studentName,
}) => Navigator.of(context).push<void>(
  MaterialPageRoute<void>(
    builder: (_) => AgentV2ChatScreen(
      audienceLabel: audienceLabel,
      selectedStudentId: studentId,
      selectedStudentName: studentName,
      initialPrompt: prompt,
      autoSendInitialPrompt: true,
    ),
  ),
);
