import 'package:yudao_smart_education_app/core/utils/json_safe.dart';

class AgentV2Event {
  const AgentV2Event({required this.type, this.id, this.agent, this.data});

  final String type;
  final int? id;
  final String? agent;
  final dynamic data;
}

class AgentApprovalContinuation {
  const AgentApprovalContinuation({
    required this.status,
    this.messageId,
    this.message,
  });

  final String status;
  final int? messageId;
  final String? message;

  bool get pending =>
      const {'RUNNING', 'WAITING_SOURCE', 'RETRYABLE'}.contains(status);

  static AgentApprovalContinuation? fromJson(Object? value) {
    if (value is! Map || value['status'] is! String) return null;
    return AgentApprovalContinuation(
      status: value['status'] as String,
      messageId: (value['messageId'] as num?)?.toInt(),
      message: value['message'] as String?,
    );
  }
}

class AgentApprovalRecoveryPage {
  const AgentApprovalRecoveryPage(this.continuations, this.nextAfterMessageId);

  final Map<String, AgentApprovalContinuation> continuations;
  final int? nextAfterMessageId;
}

typedef AgentTurnReceipt = ({int conversationId, int? assistantMessageId});

class AgentConversation {
  const AgentConversation({
    required this.id,
    required this.title,
    this.selectedStudentId,
  });

  final int id;
  final String title;
  final int? selectedStudentId;

  factory AgentConversation.fromJson(Map<String, dynamic> json) =>
      AgentConversation(
        // 无守卫的硬转型：字段缺失/漂移会让整个对话列表解析失败。
        id: jsonAsInt(json['id']),
        title: json['title']?.toString() ?? '新对话',
        selectedStudentId: (json['selectedStudentId'] as num?)?.toInt(),
      );
}

class AgentMessage {
  const AgentMessage({
    required this.role,
    required this.content,
    this.id,
    this.replyId,
    this.citations = const <AgentCitation>[],
    this.feedbackRating,
  });

  final String role;
  final String content;
  final int? id;
  final int? replyId;
  final List<AgentCitation> citations;
  final int? feedbackRating;

  AgentMessage copyWith({
    String? content,
    int? id,
    List<AgentCitation>? citations,
    int? feedbackRating,
  }) => AgentMessage(
    role: role,
    content: content ?? this.content,
    id: id ?? this.id,
    replyId: replyId,
    citations: citations ?? this.citations,
    feedbackRating: feedbackRating ?? this.feedbackRating,
  );
}

class AgentCitation {
  const AgentCitation({required this.title, required this.excerpt});

  final String title;
  final String excerpt;

  factory AgentCitation.fromJson(Map<String, dynamic> json) => AgentCitation(
    title: (json['documentName'] ?? json['knowledgeName'] ?? '知识库来源')
        .toString(),
    excerpt: (json['excerpt'] ?? '').toString(),
  );
}
