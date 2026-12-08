package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamQuestionRecordBatchSaveReqVO;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.*;

/** 原卷与草稿归创建教师私有。每次读写重新检查租户、账号和当前考试任教权限。 */
@Service
public class EduScanTaskService {
    @Resource private JdbcTemplate jdbcTemplate;
    @Resource private EduAssessmentService assessmentService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduGradeWriteLock gradeWriteLock;

    public record Draft(@Size(max = 20000) String inputText, @Size(max = 60000) String aiAnswer,
                        @Size(max = 30000) String summary, Long studentId, Long paperQuestionId,
                        @DecimalMin("0") @Digits(integer = 6, fraction = 2) BigDecimal score,
                        @Size(max = 20000) String studentAnswer, @Size(max = 500) String remark) {}
    public record Create(@NotNull Long examId, @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{16,80}") String requestKey) {}
    public record Update(@NotNull Long id, @Min(0) int revision, @NotNull @Valid Draft draft) {}
    public record Submit(@NotNull Long id, @Min(0) int revision,
                         @NotNull @Min(0) Long expectedRecordId,
                         @NotNull @Min(0) Long expectedRecordRevision) {}
    public record FileItem(Long id, String name, String mimeType, Long size) {}
    public record Task(Long id, Long examId, int revision, String state, Draft draft, List<FileItem> files) {}
    public record Download(String name, String mimeType, byte[] content) {}
    private record Row(long id, long examId, int revision, String state, String json) {}
    private record Actor(long tenant, long user) {}

    private Actor actor() {
        Long user = SecurityFrameworkUtils.getLoginUserId();
        if (user == null || !dataScopeService.resolveCurrent().isContentManagementAllowed()) throw exception(FORBIDDEN);
        return new Actor(TenantContextHolder.getRequiredTenantId(), user);
    }

    @Transactional(rollbackFor = Exception.class)
    public Task create(Create request) {
        Actor actor = actor();
        assessmentService.getExamPaper(request.examId()); // 允许尚未配卷，仍验证考试权限。
        jdbcTemplate.update("INSERT INTO edu_scan_task (tenant_id, owner_user_id, exam_id, request_key, draft_json) "
                        + "VALUES (?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
                actor.tenant, actor.user, request.examId(), request.requestKey(), "{}");
        Long id = jdbcTemplate.queryForObject("SELECT id FROM edu_scan_task WHERE tenant_id=? AND owner_user_id=? AND request_key=?",
                Long.class, actor.tenant, actor.user, request.requestKey());
        Row row = owned(id, actor, true);
        if (row.examId != request.examId()) throw exception(BAD_REQUEST);
        return view(row, actor);
    }

    public Task get(Long id) { Actor actor = actor(); return view(owned(id, actor, false), actor); }

    public record GradingContext(Long taskId, Long examId, Long paperQuestionId, String questionNo,
                                 String snapshotHash, String snapshotStatus, BigDecimal fullScore,
                                 Integer questionType, String gradingPolicy,
                                 String stem, String optionsJson, String answer, String analysis,
                                 List<cn.iocoder.yudao.module.education.dal.dataobject.EduExamPaperQuestionDO.Knowledge> knowledgePoints) { }

    /** 仅任务所有者可读当前已授权的冻结依据，不能用客户端自报答案冒充。 */
    public GradingContext gradingContext(Long id) {
        Actor actor = actor();
        Row row = owned(id, actor, false);
        requireDraft(row, row.revision);
        Draft draft = JsonUtils.parseObject(row.json, Draft.class);
        if (draft == null || draft.paperQuestionId() == null) {
            throw new cn.iocoder.yudao.framework.common.exception.ServiceException(409, "请先选择试卷题目，再使用AI判卷");
        }
        var paper = assessmentService.getExamPaper(row.examId);
        var question = paper == null ? null : paper.getQuestions().stream()
                .filter(item -> Objects.equals(item.getId(), draft.paperQuestionId())).findFirst().orElse(null);
        if (question == null || !EduExamQuestionSnapshotService.CAPTURED.equals(question.getSnapshotStatus())) {
            throw new cn.iocoder.yudao.framework.common.exception.ServiceException(409, "该题缺少有效试卷快照，不能自动判卷；请核对原卷或重新配卷，仍可人工录分");
        }
        return new GradingContext(row.id, row.examId, question.getId(), question.getQuestionNo(), question.getSnapshotHash(),
                question.getSnapshotStatus(), question.getScore(), question.getQuestionType(), "NO_RUBRIC_TEACHER_REVIEW_REQUIRED",
                question.getStem(), question.getOptionsJson(), question.getAnswer(),
                question.getAnalysis(), question.getKnowledgePoints());
    }

    public List<Task> recent() {
        Actor actor = actor();
        List<Long> ids = jdbcTemplate.queryForList("SELECT id FROM edu_scan_task WHERE tenant_id=? AND owner_user_id=? ORDER BY id DESC LIMIT 50",
                Long.class, actor.tenant, actor.user);
        List<Task> result = new ArrayList<>();
        for (Long id : ids) {
            // 已失去任教权限的历史原卷不再返回。数据库/基础设施异常不吞掉。
            try { result.add(view(owned(id, actor, false), actor)); }
            catch (cn.iocoder.yudao.framework.common.exception.ServiceException denied) { /* 不泄露不可见任务 */ }
        }
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Task update(Update request) {
        Actor actor = actor(); Row row = owned(request.id(), actor, true);
        requireDraft(row, request.revision());
        validateSelection(row.examId, request.draft());
        jdbcTemplate.update("UPDATE edu_scan_task SET draft_json=?, revision=revision+1, update_time=CURRENT_TIMESTAMP "
                        + "WHERE id=? AND tenant_id=? AND owner_user_id=?",
                JsonUtils.toJsonString(request.draft()), row.id, actor.tenant, actor.user);
        return view(owned(row.id, actor, false), actor);
    }

    @Transactional(rollbackFor = Exception.class)
    public Task submit(Submit request) {
        // Acquire before reading the task: consistent lock order and no old snapshot before waiting.
        gradeWriteLock.acquireCurrentTenant();
        Actor actor = actor(); Row row = owned(request.id(), actor, true);
        // 重试同一任务只返回回执，不重复批改/增加错题次数。重新批改须创建新任务。
        if ("SUBMITTED".equals(row.state)) return view(row, actor);
        requireDraft(row, request.revision());
        if (request.expectedRecordId() == null || request.expectedRecordRevision() == null
                || request.expectedRecordId() < 0 || request.expectedRecordRevision() < 0) throw exception(BAD_REQUEST);
        Draft draft = JsonUtils.parseObject(row.json, Draft.class);
        validateSelection(row.examId, draft);
        if (draft.studentId() == null || draft.paperQuestionId() == null || draft.score() == null) throw exception(BAD_REQUEST);
        var score = new EduExamQuestionRecordBatchSaveReqVO.ScoreItem();
        score.setPaperQuestionId(draft.paperQuestionId()); score.setScore(draft.score());
        score.setExpectedRecordId(request.expectedRecordId());
        score.setExpectedRecordRevision(request.expectedRecordRevision());
        score.setStudentAnswer(draft.studentAnswer()); score.setRemark(draft.remark());
        var student = new EduExamQuestionRecordBatchSaveReqVO.StudentItem();
        student.setStudentId(draft.studentId()); student.setScores(List.of(score));
        var batch = new EduExamQuestionRecordBatchSaveReqVO();
        batch.setExamId(row.examId); batch.setStudents(List.of(student));
        assessmentService.saveQuestionRecords(batch);
        jdbcTemplate.update("UPDATE edu_scan_task SET state='SUBMITTED', revision=revision+1, update_time=CURRENT_TIMESTAMP "
                + "WHERE id=? AND tenant_id=? AND owner_user_id=?", row.id, actor.tenant, actor.user);
        return view(owned(row.id, actor, false), actor);
    }

    @Transactional(rollbackFor = Exception.class)
    public Task upload(Long id, int revision, MultipartFile upload) throws Exception {
        Actor actor = actor(); Row row = owned(id, actor, true); requireDraft(row, revision);
        if (upload == null || upload.isEmpty() || upload.getSize() > 10L * 1024 * 1024) throw exception(BAD_REQUEST);
        byte[] content = upload.getBytes();
        String type = detectType(content);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        Integer existing = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM edu_scan_task_file WHERE task_id=? AND sha256=? AND tenant_id=? AND owner_user_id=?",
                Integer.class, row.id, hash, actor.tenant, actor.user);
        if (existing != null && existing > 0) return view(row, actor);
        if (files(row.id, actor).size() >= 5) throw exception(BAD_REQUEST);
        String name = Objects.toString(upload.getOriginalFilename(), "扫描件").replaceAll("[\\\\/\\r\\n\\x00]", "_");
        if (name.length() > 200) name = name.substring(name.length() - 200);
        jdbcTemplate.update("INSERT INTO edu_scan_task_file (task_id,tenant_id,owner_user_id,name,mime_type,size,sha256,content) VALUES (?,?,?,?,?,?,?,?)",
                row.id, actor.tenant, actor.user, name, type, content.length, hash, content);
        jdbcTemplate.update("UPDATE edu_scan_task SET revision=revision+1, update_time=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=? AND owner_user_id=?",
                row.id, actor.tenant, actor.user);
        return view(owned(row.id, actor, false), actor);
    }

    /** Called in the same transaction as reviewed batch grade writes. */
    @Transactional(rollbackFor = Exception.class)
    public void completeReviewedBatch(Long id, int revision) {
        Actor actor = actor();
        Row row = owned(id, actor, true);
        requireDraft(row, revision);
        jdbcTemplate.update("UPDATE edu_scan_task SET state='SUBMITTED',revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=? AND owner_user_id=?",
                id, actor.tenant, actor.user);
    }

    public Download download(Long taskId, Long fileId) {
        Actor actor = actor(); owned(taskId, actor, false);
        var rows = jdbcTemplate.query("SELECT name,mime_type,content FROM edu_scan_task_file WHERE id=? AND task_id=? AND tenant_id=? AND owner_user_id=?",
                (rs, n) -> new Download(rs.getString(1), rs.getString(2), rs.getBytes(3)), fileId, taskId, actor.tenant, actor.user);
        if (rows.size() != 1) throw exception(FORBIDDEN);
        return rows.getFirst();
    }

    private Row owned(Long id, Actor actor, boolean lock) {
        var rows = jdbcTemplate.query("SELECT id,exam_id,revision,state,draft_json FROM edu_scan_task WHERE id=? AND tenant_id=? AND owner_user_id=?"
                        + (lock ? " FOR UPDATE" : ""),
                (rs, n) -> new Row(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getString(4), rs.getString(5)), id, actor.tenant, actor.user);
        if (rows.size() != 1) throw exception(FORBIDDEN);
        Row row = rows.getFirst();
        assessmentService.getExamPaper(row.examId); // 历史、下载、重试也重新校验当前任教范围。
        validateSelection(row.examId, JsonUtils.parseObject(row.json, Draft.class));
        return row;
    }

    private void requireDraft(Row row, int revision) {
        if (!"DRAFT".equals(row.state) || row.revision != revision) {
            throw new cn.iocoder.yudao.framework.common.exception.ServiceException(409, "任务已更新或提交，请重新加载后核对，不能覆盖其他页面的修改");
        }
    }

    private void validateSelection(long examId, Draft draft) {
        if (draft.studentId() != null && assessmentService.getScoreEntryStudents(examId).stream()
                .noneMatch(student -> Objects.equals(student.getId(), draft.studentId()))) throw exception(FORBIDDEN);
        if (draft.paperQuestionId() != null) {
            var paper = assessmentService.getExamPaper(examId);
            var question = paper == null ? null : paper.getQuestions().stream()
                    .filter(item -> Objects.equals(item.getId(), draft.paperQuestionId())).findFirst().orElse(null);
            if (question == null) throw exception(BAD_REQUEST);
            if (draft.score() != null && (draft.score().signum() < 0 || draft.score().compareTo(question.getScore()) > 0)) throw exception(BAD_REQUEST);
        }
    }

    private Task view(Row row, Actor actor) {
        return new Task(row.id, row.examId, row.revision, row.state, JsonUtils.parseObject(row.json, Draft.class), files(row.id, actor));
    }

    private List<FileItem> files(long taskId, Actor actor) {
        return jdbcTemplate.query("SELECT id,name,mime_type,size FROM edu_scan_task_file WHERE task_id=? AND tenant_id=? AND owner_user_id=? ORDER BY id",
                (rs, n) -> new FileItem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4)), taskId, actor.tenant, actor.user);
    }

    static String detectType(byte[] bytes) {
        if (bytes.length >= 5 && new String(bytes, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) return "application/pdf";
        if (bytes.length >= 8 && Arrays.equals(Arrays.copyOf(bytes, 8), new byte[]{(byte)137,80,78,71,13,10,26,10})) return "image/png";
        if (bytes.length >= 3 && bytes[0] == (byte)255 && bytes[1] == (byte)216 && bytes[2] == (byte)255) return "image/jpeg";
        throw exception(BAD_REQUEST);
    }
}
