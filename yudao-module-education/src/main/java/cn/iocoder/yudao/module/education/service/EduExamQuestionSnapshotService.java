package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamPaperQuestionDO.Knowledge;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.EXAM_PAPER_INVALID;

/** 组卷时固定内容与知识点，不把题库当前版本冒充历史原卷。 */
@Service
public class EduExamQuestionSnapshotService {
    public static final String CAPTURED = "CAPTURED";
    public static final String LEGACY = "LEGACY_UNVERIFIED";
    public static final String CORRUPT = "CORRUPT";
    private static final int VERSION = 1;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;

    public record Attachment(String name, String url, String type, Long size) { }
    public record Snapshot(int version, Long paperId, Long schoolId, Long questionId, Long subjectId, Long gradeId,
                           Integer questionType, Integer difficultyLevel, String stem, String optionsJson,
                           String answer, String analysis, String sourceName, String sourceUpdatedAt,
                           List<Knowledge> knowledgePoints, List<Attachment> attachments) { }

    /** question必须来自现有题库业务服务的已授权、已审核查询，不能来自请求正文。 */
    public void capture(EduExamPaperQuestionDO item, EduQuestionDO question) {
        capture(item, question, null);
    }

    public void capture(EduExamPaperQuestionDO item, EduQuestionDO question, String expectedFingerprint) {
        if (item.getSnapshotJson() != null || item.getSnapshotVersion() != null || item.getSnapshotHash() != null
                || item.getSnapshotCapturedAt() != null) throw exception(EXAM_PAPER_INVALID, "已有题目快照不能覆盖");
        if (question == null || !Objects.equals(question.getId(), item.getQuestionId())
                || !Objects.equals(question.getSchoolId(), item.getSchoolId())) {
            throw exception(EXAM_PAPER_INVALID, "快照来源题目或学校不匹配");
        }
        if (item.getPaperId() == null) {
            throw exception(EXAM_PAPER_INVALID, "试卷上下文不完整，不能留存快照");
        }
        Snapshot content = buildSnapshot(question, loadKnowledgePoints(List.of(question)));
        if (expectedFingerprint != null && !expectedFingerprint.equals(hash(JsonUtils.toJsonString(content)))) {
            throw exception(EXAM_PAPER_INVALID, "第 " + item.getQuestionNo() + " 题在预览后发生变化，请重新生成并确认试卷");
        }
        var snapshot = new Snapshot(content.version(), item.getPaperId(), content.schoolId(), content.questionId(),
                content.subjectId(), content.gradeId(), content.questionType(), content.difficultyLevel(),
                content.stem(), content.optionsJson(), content.answer(), content.analysis(), content.sourceName(),
                content.sourceUpdatedAt(), content.knowledgePoints(), content.attachments());
        String json = JsonUtils.toJsonString(snapshot);
        if (json.length() > 2_000_000) throw exception(EXAM_PAPER_INVALID, "题目快照过大");
        item.setSnapshotVersion(VERSION).setSnapshotJson(json).setSnapshotHash(hash(json)).setSnapshotCapturedAt(LocalDateTime.now());
        hydrate(item);
    }

    /** 使用与正式快照相同的内容，预览时批量读取关联知识点。 */
    public Map<Long, String> fingerprints(Collection<EduQuestionDO> questions) {
        Map<Long, EduKnowledgePointDO> points = loadKnowledgePoints(questions);
        Map<Long, String> result = new HashMap<>();
        for (EduQuestionDO question : questions) {
            result.put(question.getId(), hash(JsonUtils.toJsonString(buildSnapshot(question, points))));
        }
        return result;
    }

    private Map<Long, EduKnowledgePointDO> loadKnowledgePoints(Collection<EduQuestionDO> questions) {
        Set<Long> ids = questions.stream()
                .flatMap(question -> Optional.ofNullable(question.getKnowledgeRelations()).orElse(List.of()).stream())
                .map(EduQuestionKnowledgeRelDO::getKnowledgePointId).collect(Collectors.toSet());
        return ids.isEmpty() ? Map.of() : knowledgePointMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(EduKnowledgePointDO::getId, Function.identity()));
    }

    private Snapshot buildSnapshot(EduQuestionDO question, Map<Long, EduKnowledgePointDO> points) {
        if (question.getId() == null || question.getSchoolId() == null || question.getSubjectId() == null || question.getGradeId() == null
                || question.getQuestionType() == null || !Set.of(1, 2, 3, 4, 5, 6, 7).contains(question.getQuestionType())
                || question.getStem() == null || question.getStem().isBlank()) {
            throw exception(EXAM_PAPER_INVALID, "题目内容不完整，不能留存快照");
        }
        List<EduQuestionKnowledgeRelDO> relations = Optional.ofNullable(question.getKnowledgeRelations()).orElse(List.of());
        List<Knowledge> links = new ArrayList<>();
        for (var relation : relations) {
            var point = points.get(relation.getKnowledgePointId());
            if (point == null || !Objects.equals(point.getSchoolId(), question.getSchoolId())
                    || !Objects.equals(point.getSubjectId(), question.getSubjectId())
                    || !Objects.equals(point.getGradeId(), question.getGradeId())) {
                throw exception(EXAM_PAPER_INVALID, "题目知识点不完整或不属于同一学校学科年级，请先维护题目");
            }
            links.add(new Knowledge(point.getId(), point.getName(), point.getCode(), relation.getWeight(), relation.getIsPrimary()));
        }
        links.sort(Comparator.comparing(Knowledge::id));
        List<Attachment> attachments = Optional.ofNullable(question.getAttachments()).orElse(List.of()).stream()
                .sorted(Comparator.comparing(EduQuestionAttachmentDO::getId, Comparator.nullsLast(Long::compareTo)))
                .map(row -> new Attachment(row.getName(), row.getUrl(), row.getType(), row.getSize())).toList();
        return new Snapshot(VERSION, null, question.getSchoolId(), question.getId(),
                question.getSubjectId(), question.getGradeId(), question.getQuestionType(), question.getDifficultyLevel(),
                question.getStem(), question.getOptionsJson(), question.getAnswer(), question.getAnalysis(), question.getSourceName(),
                question.getUpdateTime() == null ? null : question.getUpdateTime().toString(), List.copyOf(links), attachments);
    }

    /** 无快照时不写回；部分元数据或哈希失败一律损坏，不静默回查当前题库。 */
    public Snapshot hydrate(EduExamPaperQuestionDO item) {
        clearContent(item);
        String json = item.getSnapshotJson();
        if (json == null || json.isBlank()) {
            item.setSnapshotStatus(item.getSnapshotVersion() == null && item.getSnapshotHash() == null
                    && item.getSnapshotCapturedAt() == null ? LEGACY : CORRUPT);
            return null;
        }
        try {
            if (!Objects.equals(item.getSnapshotVersion(), VERSION) || item.getSnapshotCapturedAt() == null
                    || json.length() > 2_000_000 || !Objects.equals(item.getSnapshotHash(), hash(json))) {
                item.setSnapshotStatus(CORRUPT);
                return null;
            }
            // 通用parseObject会记录失败JSON，不能用于含答案与资料的快照。
            Snapshot snapshot = JsonUtils.getObjectMapper().readValue(json, Snapshot.class);
            if (snapshot == null || snapshot.version() != VERSION || !Objects.equals(snapshot.paperId(), item.getPaperId())
                    || !Objects.equals(snapshot.schoolId(), item.getSchoolId()) || !Objects.equals(snapshot.questionId(), item.getQuestionId())
                    || snapshot.paperId() == null || snapshot.schoolId() == null || snapshot.questionId() == null
                    || snapshot.subjectId() == null || snapshot.gradeId() == null
                    || snapshot.questionType() == null || !Set.of(1, 2, 3, 4, 5, 6, 7).contains(snapshot.questionType())
                    || snapshot.stem() == null || snapshot.stem().isBlank() || snapshot.knowledgePoints() == null
                    || snapshot.knowledgePoints().stream().anyMatch(point -> point == null || point.id() == null)) {
                item.setSnapshotStatus(CORRUPT);
                return null;
            }
            item.setSnapshotStatus(CAPTURED).setQuestionType(snapshot.questionType()).setStem(snapshot.stem())
                    .setAnswer(snapshot.answer()).setAnalysis(snapshot.analysis()).setOptionsJson(snapshot.optionsJson())
                    .setKnowledgePoints(snapshot.knowledgePoints());
            return snapshot;
        } catch (RuntimeException error) {
            item.setSnapshotStatus(CORRUPT);
            return null;
        }
    }

    /** 哈希只能校验内容一致性；仍必须核对已授权父试卷，防止错误关联到其他科目/年级。 */
    public Snapshot hydrate(EduExamPaperQuestionDO item, EduExamPaperDO paper) {
        Snapshot snapshot = hydrate(item);
        if (paper == null || !Objects.equals(item.getPaperId(), paper.getId())
                || !Objects.equals(item.getSchoolId(), paper.getSchoolId())
                || snapshot != null && (!Objects.equals(snapshot.subjectId(), paper.getSubjectId())
                || !Objects.equals(snapshot.gradeId(), paper.getGradeId()))) {
            clearContent(item);
            item.setSnapshotStatus(CORRUPT);
            return null;
        }
        return snapshot;
    }

    private void clearContent(EduExamPaperQuestionDO item) {
        item.setQuestionType(null).setStem(null).setAnswer(null).setAnalysis(null).setOptionsJson(null).setKnowledgePoints(List.of());
    }

    public void requireNotCorrupt(EduExamPaperQuestionDO item, EduExamPaperDO paper) {
        hydrate(item, paper);
        rejectCorrupt(item);
    }

    public void requireNotCorrupt(EduExamPaperQuestionDO item) {
        hydrate(item);
        rejectCorrupt(item);
    }

    private void rejectCorrupt(EduExamPaperQuestionDO item) {
        if (CORRUPT.equals(item.getSnapshotStatus())) throw exception(EXAM_PAPER_INVALID, "试卷题目快照损坏，不能用于批改，请联系管理员核查");
    }

    public static String hash(String json) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
