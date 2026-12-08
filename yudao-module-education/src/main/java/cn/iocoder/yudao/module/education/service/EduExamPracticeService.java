package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/** Teacher-reviewed frozen practice/retest. No automatic grading, no exam-score writes. */
@Service
public class EduExamPracticeService {
    @Resource private JdbcTemplate jdbcTemplate;
    @Resource private EduAssessmentService assessmentService;
    @Resource private EduQuestionBankService questionBankService;
    @Resource private EduMobileIdentityService identityService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduMobileMessageService messageService;
    @Resource private EduGradeWriteLock gradeWriteLock;
    @Resource private org.mybatis.spring.SqlSessionTemplate sqlSessionTemplate;
    @Resource private EduExamPracticeSnapshotReader practiceSnapshotReader;
    @Resource private cn.iocoder.yudao.module.system.api.permission.PermissionApi permissionApi;

    public record Create(@NotNull Long examId, @NotNull Long knowledgePointId,
                         @NotBlank @Size(max=160) String title, @NotNull Long deadline,
                         @NotEmpty @Size(max=200) List<@NotNull Long> studentIds,
                         @NotEmpty @Size(max=20) List<@NotNull Long> questionIds,
                         @NotBlank @Pattern(regexp="PRACTICE|RETEST") String stage, Long parentPracticeId,
                         @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{16,80}") String requestKey) {}
    public record Change(@NotNull Long id, @Min(0) int revision) {}
    public record Answer(@NotNull Long questionId, @NotBlank @Size(max=10000) String text) {}
    public record Submit(@NotNull Long id, @Min(0) int expectedRevision,
                         @NotEmpty @Size(max=20) List<@NotNull @Valid Answer> answers) {}
    public record Mark(@NotNull Long questionId, @NotNull @DecimalMin("0") @Digits(integer=6,fraction=2) BigDecimal score,
                       @NotNull @Size(max=2000) String comment) {}
    public record Review(@NotNull Long id, @NotNull Long studentId, @Min(1) int expectedRevision,
                         @NotEmpty @Size(max=20) List<@NotNull @Valid Mark> marks) {}
    public record Target(Long studentId, String studentNo, String studentName, Long classId,
                         int sourceSampleCount, BigDecimal sourceEarned, BigDecimal sourcePossible) {}
    public record Frozen(Long questionId, BigDecimal score, String json, String hash) {}
    public record ParentReview(Long studentId, int revision, BigDecimal earnedScore, BigDecimal fullScore) {}
    public record Bundle(String title, long deadline, Long subjectId, Long gradeId, Long knowledgePointId,
                         String stage, Long parentPracticeId, String sourceHash,
                         List<Target> targets, List<Frozen> questions, List<ParentReview> parentReviews) {}
    public record Question(Long questionId, Integer questionType, String stem, String optionsJson,
                           BigDecimal fullScore, String answer, String analysis) {}
    public record Submission(Long studentId, int revision, String state, List<Answer> answers,
                             List<Mark> marks, BigDecimal earnedScore, BigDecimal fullScore) {}
    public record Feedback(Long studentId, String studentName, BigDecimal sourceRate, BigDecimal practiceRate,
                           BigDecimal retestRate, Integer practiceReviewRevision, String description) {}
    public record View(Long id, Long examId, String title, long deadline, String stage, Long parentPracticeId,
                       String state, int revision, Long knowledgePointId, List<Question> questions,
                       List<Target> targets, List<Submission> submissions, List<Feedback> feedback) {}
    private record Actor(long tenant, long user, long school) {}
    private record Row(long id, long school, long owner, long exam, int revision, String state, String json, String requestHash) {}

    private Actor teacher() {
        if (!dataScopeService.resolveCurrent().isContentManagementAllowed()) throw denied();
        var teacher = identityService.requireTeacher();
        return new Actor(TenantContextHolder.getRequiredTenantId(), identityService.currentUserId(), teacher.getSchoolId());
    }
    private static ServiceException denied() { return new ServiceException(403,"练习不存在或不在当前账号的任教/本人范围内"); }
    private static ServiceException conflict(String text) { return new ServiceException(409,text); }
    private void requireTeacherWrite(Actor actor) {
        if(!permissionApi.hasAnyPermissions(actor.user,"edu:exam:score:update")) throw denied();
    }
    private List<Row> rows(String sql, Object... args) {
        return jdbcTemplate.query(sql, (rs,n) -> new Row(rs.getLong("id"),rs.getLong("school_id"),rs.getLong("owner_user_id"),
                rs.getLong("exam_id"),rs.getInt("revision"),rs.getString("state"),rs.getString("bundle_json"),rs.getString("request_hash")),args);
    }
    private Row owned(Long id, Actor actor, boolean lock) {
        var rows = rows("SELECT * FROM edu_exam_practice WHERE id=? AND tenant_id=? AND school_id=? AND owner_user_id=?" + (lock?" FOR UPDATE":""),
                id,actor.tenant,actor.school,actor.user);
        if (rows.isEmpty()) throw denied();
        var row = rows.getFirst();
        if(lock) {
            sqlSessionTemplate.clearCache();
            Actor current=teacher();
            if(current.tenant!=actor.tenant||current.user!=actor.user||current.school!=actor.school) throw denied();
            requireTeacherWrite(current);
        }
        validateTeacherTargets(bundle(row), actor); return row;
    }
    private Bundle bundle(Row row) {
        try { var value=JsonUtils.getObjectMapper().readValue(row.json,Bundle.class);
            if(value==null||value.targets==null||value.questions==null||value.questions.isEmpty()) throw conflict("练习快照不完整");
            return value;
        }
        catch(RuntimeException error) { throw conflict("练习快照无法核验，请联系管理员；不会回查当前题库替代"); }
    }
    private void validateTeacherTargets(Bundle bundle, Actor actor) {
        for (Target target : bundle.targets) {
            var student = studentMapper.selectById(target.studentId);
            if (student == null || !Objects.equals(student.getSchoolId(),actor.school) || !Objects.equals(student.getStatus(),0)
                    || !Objects.equals(student.getClassId(),target.classId)) throw denied();
            identityService.requireTeacherScope(target.classId,bundle.subjectId);
        }
    }
    private String sourceHash(Long examId, Long pointId, List<Long> studentIds) {
        var workspace = assessmentService.getExamWorkspace(examId);
        var point = workspace.knowledgeDiagnosis().knowledgePoints().stream()
                .filter(p -> Objects.equals(p.knowledgePointId(),pointId)).findFirst().orElseThrow(EduExamPracticeService::denied);
        var selected = point.students().stream().filter(s -> studentIds.contains(s.studentId()))
                .sorted(Comparator.comparing(cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO.KnowledgeStudent::studentId)).toList();
        if (selected.size()!=studentIds.size()) throw conflict("部分学生没有有效的该知识点复核证据，请刷新诊断后重新选择");
        var paper = assessmentService.getExamPaper(examId);
        var hashes = paper.getQuestions().stream().filter(q -> point.paperQuestionIds().contains(q.getId()))
                .map(q -> q.getId()+":"+q.getSnapshotHash()).sorted().toList();
        return EduExamQuestionSnapshotService.hash(JsonUtils.toJsonString(List.of(selected,hashes)));
    }

    @Transactional(rollbackFor=Exception.class,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public View create(Create request) {
        gradeWriteLock.acquireCurrentTenant();
        // All potentially blocking existing-practice locks precede the first ordinary
        // identity SELECT, so the RR snapshot is established only after waiting.
        Long tenant=TenantContextHolder.getRequiredTenantId();Long user=identityService.currentUserId();
        if(request==null) throw conflict("练习请求不能为空");
        jdbcTemplate.queryForList("SELECT id FROM edu_exam_practice WHERE tenant_id=? AND owner_user_id=? AND (request_key=? OR id=?) ORDER BY id FOR UPDATE",
                Long.class,tenant,user,request.requestKey,request.parentPracticeId);
        Actor actor=teacher();
        requireTeacherWrite(actor);
        if (request==null || request.examId==null || request.knowledgePointId==null || request.title==null||request.title.isBlank()||request.title.length()>160
                ||request.requestKey==null||!request.requestKey.matches("[A-Za-z0-9_-]{16,80}")||request.stage==null
                || request.studentIds==null || request.studentIds.isEmpty() || request.studentIds.size()>200
                || request.questionIds==null || request.questionIds.isEmpty() || request.questionIds.size()>20
                || new HashSet<>(request.studentIds).size()!=request.studentIds.size()
                || new HashSet<>(request.questionIds).size()!=request.questionIds.size()
                || request.studentIds.stream().anyMatch(Objects::isNull) || request.questionIds.stream().anyMatch(Objects::isNull)
                || request.deadline==null || request.deadline<=System.currentTimeMillis()
                || !Set.of("PRACTICE","RETEST").contains(request.stage)
                || ("RETEST".equals(request.stage))!=(request.parentPracticeId!=null)) throw conflict("练习参数、学生/题目、阶段或截止时间无效");
        String requestHash=EduExamQuestionSnapshotService.hash(JsonUtils.toJsonString(request));
        var existing=rows("SELECT * FROM edu_exam_practice WHERE tenant_id=? AND owner_user_id=? AND request_key=? FOR UPDATE",actor.tenant,actor.user,request.requestKey);
        if (!existing.isEmpty()) {
            Row row=owned(existing.getFirst().id,actor,true);
            if(!requestHash.equals(row.requestHash)) throw conflict("同一请求编号不能用于不同练习，请重新创建请求");
            return teacherView(row);
        }
        var paper=assessmentService.getExamPaper(request.examId);
        if(paper==null || !Objects.equals(paper.getSchoolId(),actor.school)) throw denied();
        String sourceHash=sourceHash(request.examId,request.knowledgePointId,request.studentIds);
        var diagnosis=assessmentService.getExamWorkspace(request.examId).knowledgeDiagnosis().knowledgePoints().stream()
                .filter(p->Objects.equals(p.knowledgePointId(),request.knowledgePointId)).findFirst().orElseThrow(EduExamPracticeService::denied);
        List<Target> targets=new ArrayList<>();
        for(Long id:request.studentIds) {
            var student=studentMapper.selectById(id);
            if(student==null || !Objects.equals(student.getSchoolId(),actor.school) || !Objects.equals(student.getStatus(),0)) throw denied();
            identityService.requireTeacherScope(student.getClassId(),paper.getSubjectId());
            var evidence=diagnosis.students().stream().filter(s->Objects.equals(s.studentId(),id)).findFirst().orElseThrow(EduExamPracticeService::denied);
            targets.add(new Target(id,student.getStudentNo(),student.getName(),student.getClassId(),evidence.sampleCount(),evidence.earnedScore(),evidence.possibleScore()));
        }
        Set<Long> excluded=new HashSet<>(paper.getQuestions().stream().map(EduExamPaperQuestionDO::getQuestionId).toList());
        List<ParentReview> parentReviews=List.of();
        if(request.parentPracticeId!=null) {
            var parent=owned(request.parentPracticeId,actor,true); var parentBundle=bundle(parent);
            if(!Objects.equals(parent.exam,request.examId) || !Objects.equals(parentBundle.knowledgePointId,request.knowledgePointId)
                    || !"PRACTICE".equals(parentBundle.stage) || "DRAFT".equals(parent.state)) throw conflict("再测必须关联同一考试知识点的已发布练习");
            var reviewed=submissions(parent.id,actor.tenant).stream().filter(s->"REVIEWED".equals(s.state)&&request.studentIds.contains(s.studentId))
                    .sorted(Comparator.comparing(Submission::studentId)).toList();
            if(reviewed.size()!=request.studentIds.size()) throw conflict("学生练习尚未复核，不能创建再测");
            parentReviews=reviewed.stream().map(s->new ParentReview(s.studentId,s.revision,s.earnedScore,s.fullScore)).toList();
            excluded.addAll(parentBundle.questions.stream().map(Frozen::questionId).toList());
        }
        List<Frozen> frozen=new ArrayList<>();
        for(Long id:request.questionIds) {
            if("RETEST".equals(request.stage) && excluded.contains(id)) throw conflict("再测不能重复使用原考试或前次练习的同一道题，请选择新的同知识点题目");
            frozen.add(practiceSnapshotReader.capture(id,actor.school,paper.getSubjectId(),paper.getGradeId(),request.knowledgePointId,paper.getId()));
        }
        var value=new Bundle(request.title.trim(),request.deadline,paper.getSubjectId(),paper.getGradeId(),request.knowledgePointId,
                request.stage,request.parentPracticeId,sourceHash,List.copyOf(targets),List.copyOf(frozen),parentReviews);
        String json=JsonUtils.toJsonString(value);
        if(json.length()>1_000_000) throw conflict("练习内容过大，请减少题目");
        jdbcTemplate.update("INSERT INTO edu_exam_practice(tenant_id,school_id,owner_user_id,exam_id,knowledge_point_id,request_key,request_hash,bundle_json) VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
                actor.tenant,actor.school,actor.user,request.examId,request.knowledgePointId,request.requestKey,requestHash,json);
        var row=rows("SELECT * FROM edu_exam_practice WHERE tenant_id=? AND owner_user_id=? AND request_key=? FOR UPDATE",actor.tenant,actor.user,request.requestKey).getFirst();
        if(!row.requestHash.equals(requestHash)) throw conflict("请求编号冲突");
        sqlSessionTemplate.clearCache();Actor current=teacher();
        if(current.tenant!=actor.tenant||current.user!=actor.user||current.school!=actor.school) throw denied();
        requireTeacherWrite(current);validateTeacherTargets(bundle(row),actor);
        for(var target:bundle(row).targets) jdbcTemplate.update("INSERT INTO edu_exam_practice_target(practice_id,tenant_id,school_id,student_id,class_id) VALUES(?,?,?,?,?) ON DUPLICATE KEY UPDATE student_id=student_id",
                row.id,actor.tenant,actor.school,target.studentId,target.classId);
        return teacherView(row);
    }

    public List<View> teacherList(Long examId) {
        Actor actor=teacher(); assessmentService.getExamPaper(examId);
        List<View> result=new ArrayList<>();
        for(var row:rows("SELECT * FROM edu_exam_practice WHERE tenant_id=? AND school_id=? AND owner_user_id=? AND exam_id=? ORDER BY id DESC LIMIT 100",actor.tenant,actor.school,actor.user,examId)) {
            try { validateTeacherTargets(bundle(row),actor);result.add(teacherView(row)); }
            catch(ServiceException unavailable) {
                if(unavailable.getCode()!=403&&unavailable.getCode()!=cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED.getCode()) throw unavailable;
            }
        }
        return result;
    }
    public View teacherGet(Long id) { Actor actor=teacher(); return teacherView(owned(id,actor,false)); }

    @Transactional(rollbackFor=Exception.class,isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public View publish(Change request) {
        gradeWriteLock.acquireCurrentTenant();
        Actor actor=teacher(); Row row=owned(request.id,actor,true); var value=bundle(row);
        if("PUBLISHED".equals(row.state) && request.revision+1==row.revision) return teacherView(row);
        if(!"DRAFT".equals(row.state) || request.revision!=row.revision) throw conflict("练习状态或版本变化，请刷新");
        if(value.deadline<=System.currentTimeMillis()) throw conflict("截止时间已过，请新建练习");
        if(!value.sourceHash.equals(sourceHash(row.exam,value.knowledgePointId,value.targets.stream().map(Target::studentId).toList())))
            throw conflict("原考试复核证据发生变化，不能发布旧诊断，请重新生成练习");
        if(value.parentPracticeId!=null) {
            var parent=owned(value.parentPracticeId,actor,true);
            var latest=submissions(parent.id,actor.tenant);
            if(value.parentReviews==null||value.parentReviews.size()!=value.targets.size()
                    ||value.parentReviews.stream().anyMatch(frozen->latest.stream().noneMatch(s->Objects.equals(s.studentId,frozen.studentId)
                    &&"REVIEWED".equals(s.state)&&s.revision==frozen.revision&&s.earnedScore.compareTo(frozen.earnedScore)==0&&s.fullScore.compareTo(frozen.fullScore)==0)))
                throw conflict("前次练习复核版本变化，不能发布旧再测草稿，请重新创建");
        }
        // Validate the retained snapshot before exposing any question to students.
        value.questions.forEach(q->{
            readFrozen(q);
            var current=questionBankService.getQuestion(q.questionId);
            if(!Objects.equals(current.getSchoolId(),actor.school)||!Objects.equals(current.getSubjectId(),value.subjectId)
                    ||!Objects.equals(current.getGradeId(),value.gradeId)||!Objects.equals(current.getStatus(),0)||!Objects.equals(current.getAuditStatus(),2)) throw denied();
        });
        jdbcTemplate.update("UPDATE edu_exam_practice SET state='PUBLISHED',revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=?",row.id,actor.tenant);
        messageService.send(value.targets.stream().map(t->studentMapper.selectById(t.studentId).getUserId()).filter(Objects::nonNull).toList(),
                "EXAM_PRACTICE_PUBLISHED","EXAM_PRACTICE",row.id,"学习任务："+value.title,"教师已发布练习，请在截止前完成。");
        return teacherView(owned(row.id,actor,false));
    }
    @Transactional(rollbackFor=Exception.class,isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public View close(Change request) {
        Actor actor=teacher(); Row row=owned(request.id,actor,true);
        if("CLOSED".equals(row.state) && request.revision+1==row.revision) return teacherView(row);
        if(!"PUBLISHED".equals(row.state)||request.revision!=row.revision) throw conflict("状态或版本变化，请刷新");
        jdbcTemplate.update("UPDATE edu_exam_practice SET state='CLOSED',revision=revision+1,update_time=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=?",row.id,actor.tenant);
        return teacherView(owned(row.id,actor,false));
    }
    private EduExamQuestionSnapshotService.Snapshot readFrozen(Frozen question) {
        if(!Objects.equals(question.hash,EduExamQuestionSnapshotService.hash(question.json))) throw conflict("练习快照校验失败");
        try { var value=JsonUtils.getObjectMapper().readValue(question.json,EduExamQuestionSnapshotService.Snapshot.class);
            if(value==null || value.version()!=1 || !Objects.equals(value.questionId(),question.questionId)
                    ||value.questionType()==null||!Set.of(1,2,3,4,5,6,7).contains(value.questionType())
                    ||value.stem()==null||value.stem().isBlank()) throw conflict("练习快照不匹配");
            return value;
        } catch(RuntimeException error) { throw conflict("练习快照无法核验"); }
    }
    private List<Submission> submissions(long id,long tenant) {
        // 写事务可能已因身份查询建立RR快照；锁后必须current read，不能用等待前旧版本做CAS。
        boolean currentRead=org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                &&!org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        return jdbcTemplate.query("SELECT * FROM edu_exam_practice_submission WHERE practice_id=? AND tenant_id=? ORDER BY student_id"+(currentRead?" FOR UPDATE":""),(rs,n)->
                new Submission(rs.getLong("student_id"),rs.getInt("revision"),rs.getString("state"),
                        jsonList(rs.getString("answers_json"),Answer[].class),rs.getString("marks_json")==null?List.of():jsonList(rs.getString("marks_json"),Mark[].class),
                        rs.getBigDecimal("earned_score"),rs.getBigDecimal("full_score")),id,tenant);
    }
    private <T> List<T> jsonList(String json,Class<T[]> type) {
        try { return List.copyOf(Arrays.asList(JsonUtils.getObjectMapper().readValue(json,type))); }
        catch(RuntimeException error) { throw conflict("练习作答或复核记录无法核验，请联系管理员"); }
    }
    private View teacherView(Row row) { return view(row,null); }
    private View view(Row row,Long studentId) {
        var value=bundle(row); long tenant=TenantContextHolder.getRequiredTenantId();
        var all=submissions(row.id,tenant);
        var selected=studentId==null?all:all.stream().filter(s->Objects.equals(s.studentId,studentId)).toList();
        boolean answersVisible=studentId==null || selected.stream().anyMatch(s->"REVIEWED".equals(s.state))
                && ("PRACTICE".equals(value.stage)||value.deadline<System.currentTimeMillis()||"CLOSED".equals(row.state));
        var questions=value.questions.stream().map(q->{var snapshot=readFrozen(q);
            if(!Objects.equals(snapshot.schoolId(),row.school)||!Objects.equals(snapshot.subjectId(),value.subjectId)||!Objects.equals(snapshot.gradeId(),value.gradeId)) throw conflict("练习快照学校或科目年级不匹配");
            return new Question(q.questionId,snapshot.questionType(),snapshot.stem(),studentId==null?snapshot.optionsJson():studentOptions(snapshot.optionsJson()),q.score,
                answersVisible?snapshot.answer():null,answersVisible?snapshot.analysis():null);}).toList();
        return new View(row.id,row.exam,value.title,value.deadline,value.stage,value.parentPracticeId,row.state,row.revision,value.knowledgePointId,questions,
                value.targets.stream().filter(t->studentId==null||Objects.equals(t.studentId,studentId)).toList(),selected,feedback(row,value,selected,studentId));
    }
    private String studentOptions(String json) {
        if(json==null||json.isBlank()) return null;
        try {
            var raw=JsonUtils.getObjectMapper().readValue(json,List.class);
            List<Map<String,String>> safe=new ArrayList<>();
            for(Object item:raw) {
                if(!(item instanceof Map<?,?> option)||!(option.get("key") instanceof String key)
                        ||!(option.get("content") instanceof String content)) throw conflict("练习选项无法核验");
                safe.add(Map.of("key",key,"content",content));
            }
            return JsonUtils.toJsonString(safe);
        } catch(RuntimeException error) { throw conflict("练习选项无法核验，请联系教师"); }
    }
    private List<Feedback> feedback(Row row,Bundle value,List<Submission> selected,Long studentId) {
        Map<Long,ParentReview> parent=new HashMap<>();
        if(value.parentReviews!=null) value.parentReviews.forEach(s->parent.put(s.studentId,s));
        return value.targets.stream().filter(t->studentId==null||Objects.equals(t.studentId,studentId)).map(t->{
            var own=selected.stream().filter(s->Objects.equals(s.studentId,t.studentId)&&"REVIEWED".equals(s.state)).findFirst().orElse(null);
            var prior=parent.get(t.studentId);
            return new Feedback(t.studentId,t.studentName,rate(t.sourceEarned,t.sourcePossible),
                    "PRACTICE".equals(value.stage)?reviewedRate(own):prior==null?null:rate(prior.earnedScore,prior.fullScore),"RETEST".equals(value.stage)?reviewedRate(own):null,
                    "PRACTICE".equals(value.stage)?own==null?null:own.revision:prior==null?null:prior.revision,
                    "仅比较人工复核后的原考试关联题、练习及再测得分率；再测使用创建时冻结的前练习复核版本，后续改分不自动改写基线。不同题目难度未校准，不代表掌握或练习的因果效果，缺证据保持空值。");
        }).toList();
    }
    private static BigDecimal reviewedRate(Submission submission) { return submission==null||!"REVIEWED".equals(submission.state)?null:rate(submission.earnedScore,submission.fullScore); }
    private static BigDecimal rate(BigDecimal earned,BigDecimal full) { return earned==null||full==null||full.signum()<=0?null:earned.multiply(BigDecimal.valueOf(100)).divide(full,2,java.math.RoundingMode.HALF_UP); }

    private Row studentRow(Long id,EduStudentDO student,boolean lock) {
        var rows=rows("SELECT p.* FROM edu_exam_practice p JOIN edu_exam_practice_target t ON t.practice_id=p.id AND t.tenant_id=p.tenant_id AND t.school_id=p.school_id WHERE p.id=? AND p.tenant_id=? AND p.school_id=? AND t.student_id=? AND t.class_id=? AND p.state<>'DRAFT'"+(lock?" FOR UPDATE":""),
                id,TenantContextHolder.getRequiredTenantId(),student.getSchoolId(),student.getId(),student.getClassId());
        if(rows.isEmpty()) throw denied();
        if(lock) {
            sqlSessionTemplate.clearCache();var current=identityService.requireStudent();
            if(!Objects.equals(current.getId(),student.getId())||!Objects.equals(current.getSchoolId(),student.getSchoolId())
                    ||!Objects.equals(current.getClassId(),student.getClassId())) throw denied();
        }
        return rows.getFirst();
    }
    public List<View> studentList() {
        var student=identityService.requireStudent();
        var ids=jdbcTemplate.queryForList("SELECT t.practice_id FROM edu_exam_practice_target t JOIN edu_exam_practice p ON p.id=t.practice_id AND p.tenant_id=t.tenant_id AND p.school_id=t.school_id WHERE t.tenant_id=? AND t.school_id=? AND t.student_id=? AND t.class_id=? AND p.state<>'DRAFT' ORDER BY t.practice_id DESC LIMIT 100",Long.class,
                TenantContextHolder.getRequiredTenantId(),student.getSchoolId(),student.getId(),student.getClassId());
        List<View> result=new ArrayList<>();
        for(Long id:ids) { var available=rows("SELECT * FROM edu_exam_practice WHERE id=? AND tenant_id=? AND school_id=? AND state<>'DRAFT'",id,TenantContextHolder.getRequiredTenantId(),student.getSchoolId());
            if(!available.isEmpty()) result.add(view(studentRow(id,student,false),student.getId())); }
        return result;
    }
    public View studentGet(Long id) { var student=identityService.requireStudent();return view(studentRow(id,student,false),student.getId()); }
    @Transactional(rollbackFor=Exception.class,isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public View submit(Submit request) {
        var student=identityService.requireStudent();var row=studentRow(request.id,student,true);var value=bundle(row);
        if(!"PUBLISHED".equals(row.state)||value.deadline<=System.currentTimeMillis()) throw conflict("练习已关闭或超过截止时间，不能提交");
        var old=submissions(row.id,TenantContextHolder.getRequiredTenantId()).stream().filter(s->Objects.equals(s.studentId,student.getId())).findFirst().orElse(null);
        int current=old==null?0:old.revision;
        if(current!=request.expectedRevision || old!=null&&"REVIEWED".equals(old.state)) throw conflict("作答版本变化或已复核，请刷新后核对；未覆盖原作答");
        var ids=value.questions.stream().map(Frozen::questionId).collect(java.util.stream.Collectors.toSet());
        if(request.answers==null || request.answers.size()!=ids.size() || request.answers.stream().anyMatch(Objects::isNull) || request.answers.stream().map(Answer::questionId).distinct().count()!=ids.size()
                || request.answers.stream().anyMatch(a->!ids.contains(a.questionId)||a.text==null||a.text.isBlank()||a.text.length()>10000)) throw conflict("请完整提交本练习的每一道题，不接受其他题目");
        if(old==null) {
            try { jdbcTemplate.update("INSERT INTO edu_exam_practice_submission(practice_id,tenant_id,school_id,student_id,revision,answers_json) VALUES(?,?,?,?,?,?)",
                    row.id,TenantContextHolder.getRequiredTenantId(),student.getSchoolId(),student.getId(),1,JsonUtils.toJsonString(request.answers)); }
            catch(org.springframework.dao.DuplicateKeyException raced) { throw conflict("作答已被其他请求创建，请刷新后核对"); }
        } else if(jdbcTemplate.update("UPDATE edu_exam_practice_submission SET revision=revision+1,answers_json=?,submit_time=CURRENT_TIMESTAMP WHERE practice_id=? AND tenant_id=? AND student_id=? AND revision=? AND state='SUBMITTED'",
                JsonUtils.toJsonString(request.answers),row.id,TenantContextHolder.getRequiredTenantId(),student.getId(),current)!=1) throw conflict("作答版本变化，未覆盖原记录");
        return view(row,student.getId());
    }
    @Transactional(rollbackFor=Exception.class,isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public View review(Review request) {
        var actor=teacher();var row=owned(request.id,actor,true);var value=bundle(row);
        if("DRAFT".equals(row.state)) throw conflict("草稿不能批改");
        var submission=submissions(row.id,actor.tenant).stream().filter(s->Objects.equals(s.studentId,request.studentId)).findFirst().orElseThrow(EduExamPracticeService::denied);
        if(submission.revision!=request.expectedRevision) throw conflict("学生作答已变化，请重新读取再批改；未覆盖原记录");
        Map<Long,BigDecimal> full=new HashMap<>();value.questions.forEach(q->full.put(q.questionId,q.score));
        if(request.marks==null||request.marks.size()!=full.size()||request.marks.stream().anyMatch(Objects::isNull)||request.marks.stream().map(Mark::questionId).distinct().count()!=full.size()
                || request.marks.stream().anyMatch(m->!full.containsKey(m.questionId)||m.score==null||m.score.signum()<0||m.score.compareTo(full.get(m.questionId))>0||m.score.scale()>2
                ||m.comment==null||m.comment.length()>2000)) throw conflict("逐题分数或评语无效，必须按冻结满分人工复核");
        BigDecimal total=request.marks.stream().map(Mark::score).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal max=full.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);
        if(jdbcTemplate.update("UPDATE edu_exam_practice_submission SET state='REVIEWED',revision=revision+1,marks_json=?,earned_score=?,full_score=?,reviewed_user_id=?,reviewed_time=CURRENT_TIMESTAMP WHERE practice_id=? AND tenant_id=? AND student_id=? AND revision=?",
                JsonUtils.toJsonString(request.marks),total,max,actor.user,row.id,actor.tenant,request.studentId,request.expectedRevision)!=1) throw conflict("复核版本变化，未覆盖原记录");
        return teacherView(row);
    }
}
