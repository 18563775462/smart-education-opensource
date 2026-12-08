package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/** Durable queue; background workers can produce suggestions, never commit grades. */
@Service
public class EduGradingJobService {
    @Resource private JdbcTemplate jdbcTemplate;
    @Resource private EduScanTaskService scanService;
    @Resource private EduAssessmentService assessmentService;
    @Resource private EduGradeWriteLock gradeWriteLock;
    @Resource private EduDataScopeService scopes;

    public record Rubric(@NotNull Long paperQuestionId, @Size(max=8000) String instructions,
                         @Pattern(regexp="TEACHER_REVIEW|EXACT_MATCH") String objectiveRule) {}
    public record Start(@NotNull Long scanTaskId, @Min(0) int revision,
                        @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{16,80}") String requestKey,
                        @NotBlank @Pattern(regexp="PADDLE|TENCENT") String provider,
                        @Size(max=200) List<@Valid Rubric> rubrics) {}
    public record Question(Long paperQuestionId, String questionNo, String snapshotHash,
                           Integer questionType, BigDecimal fullScore, String stem,
                           String optionsJson, String answer, String analysis, Rubric rubric) {}
    public record Input(Long studentId, String studentNo, Long selectedQuestionId, String inputText,
                        List<Question> questions, List<EduScanTaskService.FileItem> files) {}
    public record Region(Long fileId, @Min(1) int page, @DecimalMin("0") double x,
                         @DecimalMin("0") double y, @DecimalMin("0") double width,
                         @DecimalMin("0") double height, @Pattern(regexp="PIXEL|RELATIVE") String unit) {}
    public record Suggestion(@NotNull Long paperQuestionId, @Size(max=20000) String studentAnswer,
                             @DecimalMin("0") BigDecimal score, @Size(max=8000) String reason,
                             @Size(max=30) List<@Size(max=300) String> warnings,
                             @Size(max=30) List<@Valid Region> regions) {}
    public record Result(@NotBlank @Size(max=100) String provider,
                         @NotEmpty @Size(max=200) List<@Valid Suggestion> suggestions,
                         @Size(max=50) List<@Size(max=300) String> warnings,
                         @Size(max=40) List<@Size(max=100) String> agents) {}
    public record Job(Long id, Long scanTaskId, int sourceRevision, String provider, String state,
                      String stage, int attempts, int revision, Input input, Result result, String errorCode,
                      List<Review> reviews) {}
    public record Event(Long id, String stage, Timestamp time) {}
    public record Status(Long id,String state,String stage,int attempts,int revision,String errorCode) {}
    public record Review(@NotNull Long paperQuestionId, @NotNull @DecimalMin("0") @Digits(integer=6,fraction=2) BigDecimal score,
                         @Size(max=20000) String studentAnswer, @Size(max=500) String remark,
                         @NotNull @Min(0) Long expectedRecordId, @NotNull @Min(0) Long expectedRecordRevision) {}
    public record Confirm(@NotNull Long id, @Min(0) int revision,
                          @NotEmpty @Size(max=200) List<@Valid Review> reviews) {}
    public record Lease(Job job, String token, String providerState) {}
    public record WorkerOwner(Long tenantId, Long userId, Long scanTaskId) {}
    private record Row(Long id, long tenant, long user, Long taskId, int sourceRevision,
                       String provider, String state, String stage, int attempts, int revision,
                       String input, String result, String error, String leaseHash, Timestamp leaseUntil,
                       String providerState, String inputHash, String reviews) {}

    @Transactional(rollbackFor=Exception.class)
    public Job start(Start request) {
        var task = scanService.get(request.scanTaskId());
        if (!"DRAFT".equals(task.state()) || task.revision()!=request.revision()) conflict();
        if (task.draft().studentId()==null || task.files().isEmpty())
            throw new ServiceException(400,"请先选择学生并上传原卷");
        var paper = assessmentService.getExamPaper(task.examId());
        Map<Long,Rubric> rubrics = new HashMap<>();
        for (Rubric rubric: request.rubrics()==null?List.<Rubric>of():request.rubrics()) {
            if (rubrics.put(rubric.paperQuestionId(),rubric)!=null) throw new ServiceException(400,"评分细则题号重复");
        }
        var selected = task.draft().paperQuestionId();
        var questions = paper==null?List.<Question>of():paper.getQuestions().stream()
                .filter(q->selected==null || Objects.equals(selected,q.getId())).map(q->{
                    if (!EduExamQuestionSnapshotService.CAPTURED.equals(q.getSnapshotStatus()))
                        throw new ServiceException(409,"题目缺少有效冻结快照，请先核对试卷");
                    return new Question(q.getId(),q.getQuestionNo(),q.getSnapshotHash(),q.getQuestionType(),
                            q.getScore(),q.getStem(),q.getOptionsJson(),q.getAnswer(),q.getAnalysis(),rubrics.get(q.getId()));
                }).toList();
        if (questions.isEmpty() || questions.size()>200 || !questions.stream().map(Question::paperQuestionId).toList().containsAll(rubrics.keySet()))
            throw new ServiceException(400,"试卷题目或评分细则范围无效");
        var student=assessmentService.getScoreEntryStudents(task.examId()).stream()
                .filter(s->Objects.equals(s.getId(),task.draft().studentId())).findFirst()
                .orElseThrow(()->new ServiceException(403,"学生不在本次考试授权范围"));
        var input = new Input(task.draft().studentId(),student.getStudentNo(),selected,task.draft().inputText(),questions,task.files());
        String json=JsonUtils.toJsonString(input), fingerprint=hash(json+request.provider()+task.revision());
        long tenant=TenantContextHolder.getRequiredTenantId(), user=SecurityFrameworkUtils.getLoginUserId();
        var previous=jdbcTemplate.queryForList("SELECT id,input_hash FROM edu_grading_job WHERE tenant_id=? AND owner_user_id=? AND request_key=?",
                tenant,user,request.requestKey());
        if (!previous.isEmpty()) {
            if (!fingerprint.equals(previous.getFirst().get("input_hash"))) conflict();
            return get(((Number)previous.getFirst().get("id")).longValue());
        }
        Integer active=jdbcTemplate.queryForObject("SELECT COUNT(*) FROM edu_grading_job WHERE tenant_id=? AND owner_user_id=? AND state IN ('QUEUED','RUNNING','RETRY')",Integer.class,tenant,user);
        if (active!=null && active>=20) throw new ServiceException(429,"后台任务较多，请等待现有任务完成");
        jdbcTemplate.update("INSERT INTO edu_grading_job (tenant_id,school_id,owner_user_id,scan_task_id,source_revision,request_key,input_hash,provider,input_json,next_attempt_at) VALUES (?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
                tenant,paper.getSchoolId(),user,task.id(),task.revision(),request.requestKey(),fingerprint,request.provider(),json,Timestamp.from(Instant.now().minusSeconds(1)));
        Long id=jdbcTemplate.queryForObject("SELECT id FROM edu_grading_job WHERE tenant_id=? AND owner_user_id=? AND request_key=?",Long.class,tenant,user,request.requestKey());
        Row row=owned(id,false);
        if (!fingerprint.equals(row.inputHash)) conflict();
        event(row,"QUEUED");
        return view(row);
    }

    public Job get(Long id) { return view(owned(id,false)); }
    public Status status(Long id) {
        Row row=owned(id,false);
        return new Status(row.id,row.state,row.stage,row.attempts,row.revision,row.error);
    }
    public List<Job> recent(Long scanTaskId) {
        scanService.get(scanTaskId);
        return jdbcTemplate.queryForList("SELECT id FROM edu_grading_job WHERE tenant_id=? AND owner_user_id=? AND scan_task_id=? ORDER BY id DESC LIMIT 20",Long.class,
                TenantContextHolder.getRequiredTenantId(),SecurityFrameworkUtils.getLoginUserId(),scanTaskId).stream().map(this::get).toList();
    }
    public List<Event> events(Long id, long after) {
        Row row=owned(id,false);
        return jdbcTemplate.query("SELECT id,stage,create_time FROM edu_grading_job_event WHERE tenant_id=? AND job_id=? AND id>? ORDER BY id LIMIT 100",
                (rs,n)->new Event(rs.getLong(1),rs.getString(2),rs.getTimestamp(3)),row.tenant,id,after);
    }

    @Transactional(rollbackFor=Exception.class)
    public Job retry(Long id, int revision) {
        Row row=owned(id,true);
        if (!"FAILED".equals(row.state) || row.revision!=revision) conflict();
        if ("TENCENT_SUBMIT_OUTCOME_UNKNOWN".equals(row.error) || "TENCENT_JOB_FAILED".equals(row.error))
            throw new ServiceException(409,"请先核对云端任务；该任务不能直接重提，核对后请明确创建新任务");
        verifySource(row);
        jdbcTemplate.update("UPDATE edu_grading_job SET state='QUEUED',stage='QUEUED',attempts=0,error_code=NULL,revision=revision+1,next_attempt_at=? WHERE id=?",Timestamp.from(Instant.now().minusSeconds(1)),id);
        event(row,"QUEUED");
        return get(id);
    }

    @Transactional(rollbackFor=Exception.class)
    public Job confirm(Confirm request) {
        gradeWriteLock.acquireCurrentTenant();
        Row row=owned(request.id(),true);
        if ("COMMITTED".equals(row.state)) return view(row);
        if (!"REVIEW_REQUIRED".equals(row.state) || row.revision!=request.revision()) conflict();
        verifySource(row);
        Result result=JsonUtils.parseObject(row.result,Result.class);
        if (result.warnings!=null && result.warnings.contains("STUDENT_IDENTITY_MISMATCH"))
            throw new ServiceException(409,"原卷识别学号与所选学生不一致，请核对学生后新建任务");
        Input input=JsonUtils.parseObject(row.input,Input.class);
        var scores=new ArrayList<EduExamQuestionRecordBatchSaveReqVO.ScoreItem>();
        Set<Long> seen=new HashSet<>();
        for (Review review:request.reviews()) {
            var question=input.questions.stream().filter(q->q.paperQuestionId.equals(review.paperQuestionId)).findFirst()
                    .orElseThrow(()->new ServiceException(400,"审核题目不属于本任务"));
            if (!seen.add(review.paperQuestionId) || review.score==null || review.score.signum()<0
                    || review.score.compareTo(question.fullScore)>0 || review.expectedRecordId==null || review.expectedRecordRevision==null)
                throw new ServiceException(400,"审核得分或成绩版本无效");
            var score=new EduExamQuestionRecordBatchSaveReqVO.ScoreItem();
            score.setPaperQuestionId(review.paperQuestionId); score.setScore(review.score);
            score.setStudentAnswer(review.studentAnswer); score.setRemark(review.remark);
            score.setExpectedRecordId(review.expectedRecordId); score.setExpectedRecordRevision(review.expectedRecordRevision);
            scores.add(score);
        }
        if (scores.isEmpty()) throw new ServiceException(400,"请选择已人工审核的题目");
        var student=new EduExamQuestionRecordBatchSaveReqVO.StudentItem();
        student.setStudentId(input.studentId); student.setScores(scores);
        var batch=new EduExamQuestionRecordBatchSaveReqVO();
        batch.setExamId(scanService.get(row.taskId).examId()); batch.setStudents(List.of(student));
        assessmentService.saveQuestionRecords(batch);
        scanService.completeReviewedBatch(row.taskId,row.sourceRevision);
        jdbcTemplate.update("UPDATE edu_grading_job SET state='COMMITTED',stage='COMMITTED',review_json=?,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=?",JsonUtils.toJsonString(request.reviews),row.id);
        event(row,"COMMITTED");
        return get(row.id);
    }

    /** Internal worker operations require independent service auth in the controller. */
    @Transactional(rollbackFor=Exception.class)
    public Lease claim() {
        jdbcTemplate.update("UPDATE edu_grading_job SET state='FAILED',stage='FAILED',error_code='RETRY_EXHAUSTED',revision=revision+1 WHERE attempts>=3 AND state='RUNNING' AND lease_until<CURRENT_TIMESTAMP");
        var rows=jdbcTemplate.query("SELECT * FROM edu_grading_job WHERE attempts<3 AND ((state IN ('QUEUED','RETRY') AND next_attempt_at<=CURRENT_TIMESTAMP) OR (state='RUNNING' AND lease_until<CURRENT_TIMESTAMP)) ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED",(rs,n)->read(rs));
        if (rows.isEmpty()) return null;
        Row row=rows.getFirst(); String token=UUID.randomUUID()+"-"+UUID.randomUUID();
        jdbcTemplate.update("UPDATE edu_grading_job SET state='RUNNING',stage='AUTHORIZING',attempts=attempts+1,error_code=NULL,lease_hash=?,lease_until=?,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=?",
                hash(token),Timestamp.from(Instant.now().plusSeconds(120)),row.id);
        event(row,"AUTHORIZING");
        Row claimed=raw(row.id);
        // Reauthorize before releasing any frozen exam/student evidence to a worker.
        return new Lease(new Job(claimed.id,claimed.taskId,claimed.sourceRevision,claimed.provider,claimed.state,
                claimed.stage,claimed.attempts,claimed.revision,null,null,claimed.error,List.of()),token,claimed.providerState);
    }

    public WorkerOwner workerOwner(Long id,String token) {
        Row row=lease(id,token);
        return new WorkerOwner(row.tenant,row.user,row.taskId);
    }
    public Job workerAuthorized(Long id,String token) {
        Row row=lease(id,token); owned(id,false); verifySource(row); return view(row);
    }
    public EduScanTaskService.Download workerFile(Long id,String token,Long fileId) {
        workerAuthorized(id,token);
        Row row=lease(id,token);
        if (JsonUtils.parseObject(row.input,Input.class).files.stream().noneMatch(f->f.id().equals(fileId)))
            throw new ServiceException(403,"原卷不属于本任务");
        return scanService.download(row.taskId,fileId);
    }
    @Transactional(rollbackFor=Exception.class)
    public void heartbeat(Long id,String token,String stage,String providerState) {
        Row row=lease(id,token);
        if (!Set.of("OCR","MATCHING","SCORING","VERIFYING","WAITING_PROVIDER").contains(stage)) throw new ServiceException(400,"任务阶段无效");
        if (providerState!=null && providerState.length()>20000) throw new ServiceException(400,"供应商状态过长");
        int changed=jdbcTemplate.update("UPDATE edu_grading_job SET stage=?,lease_until=?,provider_state_json=COALESCE(?,provider_state_json),update_time=CURRENT_TIMESTAMP WHERE id=? AND lease_hash=? AND state='RUNNING'",
                stage,Timestamp.from(Instant.now().plusSeconds(120)),providerState,id,hash(token));
        if (changed!=1) conflict();
        if (!stage.equals(row.stage)) event(row,stage);
    }
    @Transactional(rollbackFor=Exception.class)
    public void complete(Long id,String token,Result result) {
        Row row=lease(id,token); owned(id,false); verifySource(row);
        Input input=JsonUtils.parseObject(row.input,Input.class); Set<Long> seen=new HashSet<>();
        if (result==null || !row.provider.equals(result.provider) || result.suggestions==null || result.suggestions.isEmpty() || result.suggestions.size()>200)
            throw new ServiceException(400,"批改结果为空或过大");
        for (Suggestion item:result.suggestions) {
            var q=input.questions.stream().filter(question->Objects.equals(question.paperQuestionId,item.paperQuestionId)).findFirst()
                    .orElseThrow(()->new ServiceException(400,"供应商返回了未知题目"));
            if (!seen.add(item.paperQuestionId) || item.score!=null && (item.score.signum()<0 || item.score.compareTo(q.fullScore)>0))
                throw new ServiceException(400,"批改结果分数或题号无效");
            for (Region region:item.regions==null?List.<Region>of():item.regions) {
                if (input.files.stream().noneMatch(f->f.id().equals(region.fileId)) || region.page<1
                        || !Double.isFinite(region.x+region.y+region.width+region.height) || region.x<0 || region.y<0 || region.width<0 || region.height<0
                        || !Set.of("PIXEL","RELATIVE").contains(region.unit)
                        || "RELATIVE".equals(region.unit) && (region.x+region.width>1 || region.y+region.height>1))
                    throw new ServiceException(400,"原卷坐标无效");
            }
        }
        String json=JsonUtils.toJsonString(result);
        if (json.length()>400000) throw new ServiceException(400,"批改结果过长");
        int changed=jdbcTemplate.update("UPDATE edu_grading_job SET state='REVIEW_REQUIRED',stage='REVIEW_REQUIRED',result_json=?,lease_hash=NULL,lease_until=NULL,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=? AND lease_hash=? AND state='RUNNING'",json,id,hash(token));
        if (changed!=1) conflict();
        event(row,"REVIEW_REQUIRED");
    }
    @Transactional(rollbackFor=Exception.class)
    public void fail(Long id,String token,String code,boolean retryable) {
        Row row=lease(id,token);
        String safe=code!=null && code.matches("[A-Z0-9_]{1,80}")?code:"PROCESSING_FAILED";
        String state=retryable && row.attempts<3?"RETRY":"FAILED";
        int changed=jdbcTemplate.update("UPDATE edu_grading_job SET state=?,stage=?,error_code=?,lease_hash=NULL,lease_until=NULL,next_attempt_at=?,revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=? AND lease_hash=? AND state='RUNNING'",
                state,state,safe,Timestamp.from(Instant.now().plusSeconds(30L*row.attempts)),id,hash(token));
        if (changed!=1) conflict();
        event(row,state);
    }

    private void verifySource(Row row) {
        var task=scanService.get(row.taskId);
        if (!"DRAFT".equals(task.state()) || task.revision()!=row.sourceRevision) conflict();
        Input input=JsonUtils.parseObject(row.input,Input.class);
        if (!Objects.equals(input.studentId,task.draft().studentId())) conflict();
        var paper=assessmentService.getExamPaper(task.examId());
        for (Question question:input.questions) {
            if (paper==null || paper.getQuestions().stream().noneMatch(q->q.getId().equals(question.paperQuestionId)
                    && EduExamQuestionSnapshotService.CAPTURED.equals(q.getSnapshotStatus()) && Objects.equals(q.getSnapshotHash(),question.snapshotHash)
                    && q.getScore().compareTo(question.fullScore)==0)) conflict();
        }
    }
    private Row owned(Long id,boolean lock) {
        Row row=raw(id,lock);
        if (!Objects.equals(SecurityFrameworkUtils.getLoginUserId(),row.user) || TenantContextHolder.getRequiredTenantId()!=row.tenant
                || !scopes.resolveCurrent().isContentManagementAllowed()) throw new ServiceException(403,"无权访问批改任务");
        scanService.get(row.taskId);
        return row;
    }
    private Row lease(Long id,String token) {
        Row row=raw(id);
        if (token==null || !"RUNNING".equals(row.state) || row.leaseHash==null || row.leaseUntil==null
                || row.leaseUntil.toInstant().isBefore(Instant.now()) || !MessageDigest.isEqual(row.leaseHash.getBytes(StandardCharsets.US_ASCII),hash(token).getBytes(StandardCharsets.US_ASCII)))
            throw new ServiceException(409,"任务租约已失效");
        return row;
    }
    private Row raw(Long id) { return raw(id,false); }
    private Row raw(Long id,boolean lock) {
        var rows=jdbcTemplate.query("SELECT * FROM edu_grading_job WHERE id=?"+(lock?" FOR UPDATE":""),(rs,n)->read(rs),id);
        if (rows.size()!=1) throw new ServiceException(404,"批改任务不存在");
        return rows.getFirst();
    }
    private static Row read(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(rs.getLong("id"),rs.getLong("tenant_id"),rs.getLong("owner_user_id"),rs.getLong("scan_task_id"),
                rs.getInt("source_revision"),rs.getString("provider"),rs.getString("state"),rs.getString("stage"),rs.getInt("attempts"),rs.getInt("revision"),
                rs.getString("input_json"),rs.getString("result_json"),rs.getString("error_code"),rs.getString("lease_hash"),rs.getTimestamp("lease_until"),rs.getString("provider_state_json"),rs.getString("input_hash"),rs.getString("review_json"));
    }
    private Job view(Row row) {
        return new Job(row.id,row.taskId,row.sourceRevision,row.provider,row.state,row.stage,row.attempts,row.revision,
                JsonUtils.parseObject(row.input,Input.class),row.result==null?null:JsonUtils.parseObject(row.result,Result.class),row.error,
                row.reviews==null?List.of():JsonUtils.parseArray(row.reviews,Review.class));
    }
    private void event(Row row,String stage) { jdbcTemplate.update("INSERT INTO edu_grading_job_event (job_id,tenant_id,stage) VALUES (?,?,?)",row.id,row.tenant,stage); }
    static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static void conflict() { throw new ServiceException(409,"原卷、评分依据或任务已变化，请重新加载并新建批改任务"); }
}
