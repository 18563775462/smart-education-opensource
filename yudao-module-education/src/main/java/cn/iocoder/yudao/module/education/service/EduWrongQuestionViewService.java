package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.MyBatisUtils;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.framework.datapermission.EduExamAccessPolicy;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception0;

/** Staff-specific view. Portal endpoints retain their own lifetime contract and identity checks. */
@Service
public class EduWrongQuestionViewService {
    public static final String SCOPED = "AUTHORIZED_EXAM_RECORDS";
    public static final String LIFETIME = "LIFETIME_AGGREGATE";
    public static final String LOSS_RECORDS = "REVIEWED_LOSS_RECORDS";
    public static final String HISTORICAL = "HISTORICAL_COUNTER";
    private static final String READ = "edu:analysis:wrong-question:query";
    private static final String ATTEMPT = "edu:analysis:wrong-question:attempt";

    @Resource private EduWrongQuestionProjectionMapper projectionMapper;
    @Resource private EduWrongQuestionMapper wrongQuestionMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;
    @Resource private EduAssessmentService assessmentService;
    @Resource private SecurityFrameworkService securityFrameworkService;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduExamPaperQuestionMapper paperQuestionMapper;
    @Resource private EduExamPaperMapper paperMapper;
    @Resource private EduExamQuestionSnapshotService snapshotService;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EduWrongQuestionViewPageRespVO getPage(EduWrongQuestionViewPageReqVO request) {
        EduDataScope scope = requireStaffScope();
        validateRequest(request);
        if (scope.isAllSchool()) return lifetime(request);
        if (request.getMasterStatus() != null) {
            throw exception0(BAD_REQUEST.getCode(), "授权考试视图不包含跨考试复练进度，请清除复练标记筛选");
        }
        var page = projectionMapper.selectPage(MyBatisUtils.buildPage(request),
                scope.getTenantId(), scope.getSchoolId(), request);
        List<EduWrongQuestionProjectionRow> records = page.getRecords();
        // Defend this narrow enrichment boundary before any row-rule bypass.
        records.forEach(row -> validateProjectionRow(scope, row));
        Map<Long, EduStudentDO> students = studentNames(scope, records);
        Set<Long> subjectIds = records.stream().map(EduWrongQuestionProjectionRow::getSubjectId).collect(Collectors.toSet());
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Map.of() : subjectMapper.selectList(
                new LambdaQueryWrapperX<EduSubjectDO>().select(EduSubjectDO::getId, EduSubjectDO::getName,
                                EduSubjectDO::getSchoolId, EduSubjectDO::getTenantId)
                        .eq(EduSubjectDO::getTenantId, scope.getTenantId()).eq(EduSubjectDO::getSchoolId, scope.getSchoolId())
                        .in(EduSubjectDO::getId, subjectIds)).stream()
                .filter(row -> sameIdentity(scope, row.getTenantId(), row.getSchoolId()))
                .collect(Collectors.toMap(EduSubjectDO::getId, Function.identity()));
        List<EduWrongQuestionViewRespVO> values = records.stream().map(row -> {
            var value = new EduWrongQuestionViewRespVO().setProjectionKey("exam-records:" + row.getStudentId()
                            + ":" + row.getSubjectId() + ":" + row.getQuestionId())
                    .setDataScope(SCOPED).setCounterBasis(LOSS_RECORDS)
                    .setStudentId(row.getStudentId()).setSubjectId(row.getSubjectId()).setQuestionId(row.getQuestionId())
                    .setGradeId(row.getGradeId()).setClassId(row.getClassId()).setWrongCount(row.getWrongCount())
                    .setLatestReviewedTime(row.getLatestReviewedTime()).setSourceExamId(row.getSourceExamId())
                    .setSourceRecordId(row.getSourceRecordId()).setSourceRecordRevision(row.getSourceRecordRevision())
                    .setSnapshotStatus(EduExamQuestionSnapshotService.LEGACY);
            EduStudentDO student = students.get(row.getStudentId());
            if (student != null) value.setStudentName(student.getName()).setStudentNo(student.getStudentNo());
            EduSubjectDO subject = subjects.get(row.getSubjectId());
            if (subject != null) value.setSubjectName(subject.getName());
            hydrateSource(scope, row, value);
            return value;
        }).toList();
        return new EduWrongQuestionViewPageRespVO(values, page.getTotal(), SCOPED, LOSS_RECORDS, false, false,
                "仅统计当前授权考试中已人工复核的有效失分记录，不是学生全历史累计；重批改不增加记录数。"
                        + "最近复核时间不是首次出错时间。历史复练未关联授权考试版本，本视图不展示或修改累计复练进度与证据。");
    }

    /**
     * 服务端全量聚合：授权投影与全校累计分别复用各自明细口径，避免用当前页推断全量。
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EduWrongQuestionGroupSummaryRespVO getGroupSummary(EduWrongQuestionGroupSummaryReqVO request) {
        EduDataScope scope = requireStaffScope();
        if (request != null && request.getDimension() != null) {
            request.setDimension(request.getDimension().trim().toUpperCase(Locale.ROOT));
        }
        validateGroupRequest(request);
        if (scope.isAllSchool()) return lifetimeGroups(scope, request);
        if (request.getMasterStatus() != null) {
            throw exception0(BAD_REQUEST.getCode(), "授权考试视图不包含跨考试复练进度，请清除复练标记筛选");
        }
        List<EduWrongQuestionGroupRow> rows = projectionMapper.selectGroupSummary(
                scope.getTenantId(), scope.getSchoolId(), request.getDimension(), request);
        return new EduWrongQuestionGroupSummaryRespVO(enrichGroups(scope, request, rows, false), SCOPED, LOSS_RECORDS,
                false, "仅统计当前授权考试中已人工复核的有效失分记录，按学生、班级或学科聚合；"
                        + "最近复核时间不是首次出错时间。聚合结果不提供累计复练进度与写入入口。");
    }

    private EduWrongQuestionGroupSummaryRespVO lifetimeGroups(EduDataScope scope, EduWrongQuestionGroupSummaryReqVO request) {
        if (request.getSemesterId() != null || request.getExamId() != null) {
            throw exception0(BAD_REQUEST.getCode(), "全校累计视图不能按单场考试或学期拆分，请清除对应筛选");
        }
        List<EduWrongQuestionGroupRow> rows = wrongQuestionMapper.selectGroupSummary(
                scope.getTenantId(), scope.getSchoolId(), request.getDimension(), request);
        return new EduWrongQuestionGroupSummaryRespVO(enrichGroups(scope, request, rows, true), LIFETIME, HISTORICAL,
                true, "全校管理范围的历史累计记录，按学生、班级或学科聚合；最近出错时间来自原始累计记录，"
                        + "复练标记不是掌握结论。");
    }

    private List<EduWrongQuestionGroupRespVO> enrichGroups(EduDataScope scope, EduWrongQuestionGroupSummaryReqVO request,
            List<EduWrongQuestionGroupRow> rows, boolean lifetime) {
        if (rows.isEmpty()) return List.of();
        Set<Long> groupIds = rows.stream().map(EduWrongQuestionGroupRow::getGroupId)
                .filter(EduWrongQuestionViewService::positive).collect(Collectors.toSet());
        Map<Long, String> names = groupNames(scope, request.getDimension(), groupIds);
        List<EduWrongQuestionGroupRespVO> values = new ArrayList<>();
        for (EduWrongQuestionGroupRow row : rows) {
            if (row == null || !positive(row.getGroupId())) continue;
            values.add(new EduWrongQuestionGroupRespVO()
                    .setDimension(request.getDimension())
                    .setGroupId(row.getGroupId())
                    .setGroupName(names.getOrDefault(row.getGroupId(),
                            defaultGroupName(request.getDimension(), row.getGroupId())))
                    .setWrongCount(row.getWrongCount() == null ? 0L : row.getWrongCount())
                    .setStudentCount(toInt(row.getStudentCount()))
                    .setQuestionCount(toInt(row.getQuestionCount()))
                    .setPendingCount(lifetime && row.getPendingCount() != null ? toInt(row.getPendingCount()) : null)
                    .setLatestTime(row.getLatestTime()));
        }
        return values;
    }

    /**
     * 只读取聚合结果中已观察到的学生、班级、学科名称，不扩展这些主体的联系方式或整棵树。
     */
    private Map<Long, String> groupNames(EduDataScope scope, String dimension, Set<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        if ("CLASS".equals(dimension)) {
            Map<Long, EduClassDO> classes = DataPermissionUtils.executeIgnore(() -> classMapper.selectBatchIds(ids)).stream()
                    .filter(row -> sameIdentity(scope, row.getTenantId(), row.getSchoolId()))
                    .collect(Collectors.toMap(EduClassDO::getId, Function.identity()));
            Set<Long> gradeIds = classes.values().stream().map(EduClassDO::getGradeId)
                    .filter(EduWrongQuestionViewService::positive).collect(Collectors.toSet());
            Map<Long, EduGradeDO> grades = gradeIds.isEmpty() ? Map.of()
                    : DataPermissionUtils.executeIgnore(() -> gradeMapper.selectBatchIds(gradeIds)).stream()
                    .filter(row -> sameIdentity(scope, row.getTenantId(), row.getSchoolId()))
                    .collect(Collectors.toMap(EduGradeDO::getId, Function.identity()));
            return classes.values().stream().collect(Collectors.toMap(EduClassDO::getId, row -> {
                EduGradeDO grade = grades.get(row.getGradeId());
                return (grade == null || grade.getName() == null ? "" : grade.getName() + " · ") + row.getName();
            }));
        }
        if ("SUBJECT".equals(dimension)) {
            return DataPermissionUtils.executeIgnore(() -> subjectMapper.selectBatchIds(ids)).stream()
                    .filter(row -> sameIdentity(scope, row.getTenantId(), row.getSchoolId()))
                    .collect(Collectors.toMap(EduSubjectDO::getId, EduSubjectDO::getName));
        }
        Map<Long, EduStudentDO> students = DataPermissionUtils.executeIgnore(() -> studentMapper.selectBatchIds(ids)).stream()
                .filter(row -> sameIdentity(scope, row.getTenantId(), row.getSchoolId()))
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
        return students.values().stream().collect(Collectors.toMap(EduStudentDO::getId, row ->
                row.getName() + (row.getStudentNo() == null || row.getStudentNo().isBlank() ? "" : " · " + row.getStudentNo())));
    }

    private static String defaultGroupName(String dimension, Long id) {
        if ("STUDENT".equals(dimension)) return "学生 " + id;
        if ("CLASS".equals(dimension)) return "班级 " + id;
        return "学科 " + id;
    }

    private static Integer toInt(Long value) {
        return value == null ? 0 : value.intValue();
    }

    private static void validateGroupRequest(EduWrongQuestionGroupSummaryReqVO request) {
        if (request == null || !Set.of("STUDENT", "CLASS", "SUBJECT").contains(request.getDimension())) {
            throw exception0(BAD_REQUEST.getCode(), "聚合维度仅支持 STUDENT、CLASS、SUBJECT");
        }
        for (Long id : Arrays.asList(request.getStudentId(), request.getSubjectId(), request.getGradeId(),
                request.getClassId(), request.getSemesterId(), request.getExamId())) {
            if (id != null && !positive(id)) {
                throw exception0(BAD_REQUEST.getCode(), "筛选编号必须为正数");
            }
        }
        if (request.getMasterStatus() != null && !Set.of(0, 1).contains(request.getMasterStatus())) {
            throw exception0(BAD_REQUEST.getCode(), "复练标记筛选仅支持 0 或 1");
        }
    }

    private EduWrongQuestionViewPageRespVO lifetime(EduWrongQuestionViewPageReqVO request) {
        if (request.getSemesterId() != null || request.getExamId() != null) {
            throw exception0(BAD_REQUEST.getCode(), "全校累计视图不能按单场考试或学期拆分，请清除对应筛选");
        }
        var query = new EduPageReqVO();
        query.setPageNo(request.getPageNo()); query.setPageSize(request.getPageSize());
        query.setStudentId(request.getStudentId()); query.setSubjectId(request.getSubjectId());
        query.setGradeId(request.getGradeId()); query.setClassId(request.getClassId());
        query.setMasterStatus(request.getMasterStatus());
        var page = assessmentService.getWrongQuestionPage(query);
        boolean canAttempt = securityFrameworkService.hasAnyPermissions(ATTEMPT);
        var rows = page.getList().stream().map(row -> new EduWrongQuestionViewRespVO()
                .setId(row.getId()).setProjectionKey("lifetime:" + row.getId()).setDataScope(LIFETIME).setCounterBasis(HISTORICAL)
                .setCanEditReview(true).setCanRecordAttempt(canAttempt)
                .setStudentId(row.getStudentId()).setQuestionId(row.getQuestionId()).setSubjectId(row.getSubjectId())
                .setGradeId(row.getGradeId()).setClassId(row.getClassId())
                .setStudentName(row.getStudentName()).setStudentNo(row.getStudentNo()).setSubjectName(row.getSubjectName())
                .setWrongCount(row.getWrongCount() == null ? null : row.getWrongCount().longValue())
                .setLastWrongTime(row.getLastWrongTime()).setMasterStatus(row.getMasterStatus()).setReviewEvidence(row.getReviewEvidence())
                .setQuestionStem(row.getQuestionStem()).setQuestionType(row.getQuestionType()).setSnapshotStatus(row.getSnapshotStatus())
                .setSourcePaperQuestionId(row.getSourcePaperQuestionId())).toList();
        return new EduWrongQuestionViewPageRespVO(rows, page.getTotal(), LIFETIME, HISTORICAL, true, canAttempt,
                "全校管理范围的历史累计记录；最近失分试题快照不代表所有历史错分均使用该版本。复练标记与人工作答不能直接证明掌握。");
    }

    private EduDataScope requireStaffScope() {
        var user = SecurityFrameworkUtils.getLoginUser();
        Long tenantId = TenantContextHolder.getTenantId();
        if (user == null || !positive(user.getId()) || !Objects.equals(user.getUserType(), UserTypeEnum.ADMIN.getValue())
                || !positive(tenantId) || !Objects.equals(user.getTenantId(), tenantId) || TenantContextHolder.isIgnore()
                || DataPermissionContextHolder.get() != null && !DataPermissionContextHolder.get().enable()
                || SecurityFrameworkUtils.skipPermissionCheck()) throw exception(FORBIDDEN);
        var scope = dataScopeService.resolveCurrent();
        if (!EduExamAccessPolicy.hasIdentity(scope) || !scope.isContentManagementAllowed()
                || !Objects.equals(scope.getUserId(), user.getId()) || !Objects.equals(scope.getTenantId(), tenantId)
                || !Objects.equals(scope.getSchoolId(), managementService.getCurrentSchoolId())
                || !scope.getSelfStudentIds().isEmpty()
                || (!EduExamAccessPolicy.hasManagement(scope) && scope.getTeacherIds().isEmpty())) throw exception(FORBIDDEN);
        boolean portal = DataPermissionUtils.executeIgnore(() -> {
            Long pupils = studentMapper.selectCount(new LambdaQueryWrapperX<EduStudentDO>()
                    .eq(EduStudentDO::getTenantId, tenantId).eq(EduStudentDO::getSchoolId, scope.getSchoolId())
                    .eq(EduStudentDO::getUserId, user.getId()));
            Long guardians = guardianMapper.selectCount(new LambdaQueryWrapperX<EduGuardianDO>()
                    .eq(EduGuardianDO::getTenantId, tenantId).eq(EduGuardianDO::getSchoolId, scope.getSchoolId())
                    .eq(EduGuardianDO::getUserId, user.getId()));
            if (pupils == null || guardians == null || pupils < 0 || guardians < 0) throw exception(FORBIDDEN);
            return pupils > 0 || guardians > 0;
        });
        if (portal || !securityFrameworkService.hasAnyPermissions(READ)) throw exception(FORBIDDEN);
        return scope;
    }

    private Map<Long, EduStudentDO> studentNames(EduDataScope scope, List<EduWrongQuestionProjectionRow> rows) {
        var ids = rows.stream().map(EduWrongQuestionProjectionRow::getStudentId).collect(Collectors.toSet());
        if (ids.isEmpty()) return Map.of();
        // An authorized historical exam can precede a transfer. Read only these
        // observed students' labels, not their current class, contact or full profile.
        return DataPermissionUtils.executeIgnore(() -> studentMapper.selectList(new LambdaQueryWrapperX<EduStudentDO>()
                        .select(EduStudentDO::getId, EduStudentDO::getName, EduStudentDO::getStudentNo,
                                EduStudentDO::getSchoolId, EduStudentDO::getTenantId)
                        .eq(EduStudentDO::getTenantId, scope.getTenantId()).eq(EduStudentDO::getSchoolId, scope.getSchoolId())
                        .in(EduStudentDO::getId, ids))).stream()
                .filter(row -> ids.contains(row.getId()) && sameIdentity(scope, row.getTenantId(), row.getSchoolId()))
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
    }

    private void hydrateSource(EduDataScope scope, EduWrongQuestionProjectionRow row, EduWrongQuestionViewRespVO value) {
        var question = paperQuestionMapper.selectOne(new LambdaQueryWrapperX<EduExamPaperQuestionDO>()
                .eq(EduExamPaperQuestionDO::getId, row.getSourcePaperQuestionId())
                .eq(EduExamPaperQuestionDO::getTenantId, scope.getTenantId())
                .eq(EduExamPaperQuestionDO::getSchoolId, scope.getSchoolId()).eq(EduExamPaperQuestionDO::getQuestionId, row.getQuestionId()));
        if (question == null) return;
        if (!sameIdentity(scope, question.getTenantId(), question.getSchoolId())
                || !Objects.equals(question.getId(), row.getSourcePaperQuestionId())
                || !Objects.equals(question.getQuestionId(), row.getQuestionId()) || !positive(question.getPaperId())
                || question.getScore() == null || question.getScore().compareTo(row.getSourceFullScore()) != 0) {
            value.setSnapshotStatus(EduExamQuestionSnapshotService.CORRUPT); return;
        }
        // Only the exact parent of an already SCORE-authorized observation may
        // bypass CONTENT filtering; tenant and all source linkage predicates stay.
        var paper = DataPermissionUtils.executeIgnore(() -> paperMapper.selectOne(new LambdaQueryWrapperX<EduExamPaperDO>()
                .eq(EduExamPaperDO::getId, question.getPaperId()).eq(EduExamPaperDO::getTenantId, scope.getTenantId())
                .eq(EduExamPaperDO::getSchoolId, scope.getSchoolId()).eq(EduExamPaperDO::getExamId, row.getSourceExamId())
                .eq(EduExamPaperDO::getExamSubjectId, row.getSourceExamSubjectId()).eq(EduExamPaperDO::getSubjectId, row.getSubjectId())
                .eq(EduExamPaperDO::getGradeId, row.getGradeId())));
        if (paper == null || !sameIdentity(scope, paper.getTenantId(), paper.getSchoolId())
                || !Objects.equals(paper.getId(), question.getPaperId()) || !Objects.equals(paper.getExamId(), row.getSourceExamId())
                || !Objects.equals(paper.getExamSubjectId(), row.getSourceExamSubjectId())
                || !Objects.equals(paper.getSubjectId(), row.getSubjectId()) || !Objects.equals(paper.getGradeId(), row.getGradeId())) {
            value.setSnapshotStatus(EduExamQuestionSnapshotService.CORRUPT); return;
        }
        snapshotService.hydrate(question, paper);
        value.setSnapshotStatus(question.getSnapshotStatus()).setSourcePaperQuestionId(question.getId());
        if (EduExamQuestionSnapshotService.CAPTURED.equals(question.getSnapshotStatus())) {
            value.setQuestionStem(question.getStem()).setQuestionType(question.getQuestionType());
        }
    }

    private static void validateProjectionRow(EduDataScope scope, EduWrongQuestionProjectionRow row) {
        if (row == null || !sameIdentity(scope, row.getTenantId(), row.getSchoolId())
                || !positive(row.getStudentId()) || !positive(row.getSubjectId()) || !positive(row.getQuestionId())
                || !positive(row.getSourceRecordId()) || !positive(row.getSourceExamId()) || !positive(row.getSourceExamSubjectId())
                || !positive(row.getSourcePaperQuestionId()) || !positive(row.getClassId()) || !positive(row.getGradeId())
                || row.getSourceRecordRevision() == null || row.getSourceRecordRevision() < 0
                || row.getWrongCount() == null || row.getWrongCount() <= 0 || row.getLatestReviewedTime() == null
                || row.getSourceScore() == null || row.getSourceFullScore() == null
                || row.getSourceScore().signum() < 0 || row.getSourceFullScore().signum() <= 0
                || row.getSourceScore().compareTo(row.getSourceFullScore()) >= 0) throw exception(FORBIDDEN);
    }

    private static void validateRequest(EduWrongQuestionViewPageReqVO request) {
        if (request == null || request.getPageNo() == null || request.getPageNo() < 1
                || request.getPageSize() == null || request.getPageSize() < 1 || request.getPageSize() > 200
                || request.getMasterStatus() != null && !Set.of(0, 1).contains(request.getMasterStatus())) throw exception(BAD_REQUEST);
        for (Long id : Arrays.asList(request.getStudentId(), request.getSubjectId(), request.getGradeId(),
                request.getClassId(), request.getSemesterId(), request.getExamId())) {
            if (id != null && !positive(id)) throw exception(BAD_REQUEST);
        }
    }

    private static boolean sameIdentity(EduDataScope scope, Long tenant, Long school) {
        return Objects.equals(scope.getTenantId(), tenant) && Objects.equals(scope.getSchoolId(), school);
    }
    private static boolean positive(Long value) { return value != null && value > 0; }
}
