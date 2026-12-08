package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileGrowthSimpleRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduAcademicYearDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSemesterDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentGrowthRecordDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentQualityEvaluationDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduAcademicYearMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSemesterMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentGrowthRecordMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentQualityEvaluationMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/** 学生成长档案与综合素质评价。所有读取和写入都在服务层重复校验 student_id 范围。 */
@Service
public class EduStudentDevelopmentService {

    public static final Set<Integer> GROWTH_TYPES = Set.of(1, 4, 5, 6);
    public static final Set<Integer> HONOR_TYPES = Set.of(2);
    public static final Set<Integer> ACTIVITY_TYPES = Set.of(3);
    public static final Set<Integer> ALL_GROWTH_TYPES = Set.of(1, 2, 3, 4, 5, 6);
    private static final Set<String> QUALITY_DIMENSIONS = Set.of(
            "morality", "academics", "fitness", "aesthetics", "labor");

    @Resource private EduStudentGrowthRecordMapper growthRecordMapper;
    @Resource private EduStudentQualityEvaluationMapper qualityEvaluationMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduAcademicYearMapper academicYearMapper;
    @Resource private EduSemesterMapper semesterMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;

    public PageResult<EduStudentGrowthRespVO> getGrowthPage(EduStudentGrowthPageReqVO reqVO,
                                                             Set<Integer> allowedTypes) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        Long userId = currentUserId();
        boolean guardianView = guardianMapper.selectByUserId(userId) != null;
        PageResult<EduStudentGrowthRecordDO> page = growthRecordMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), allowedTypes, scope.isAllSchool(),
                visibleStudentIds(scope), scope.isContentManagementAllowed(), guardianView, userId);
        return new PageResult<>(mapGrowth(page.getList()), page.getTotal());
    }

    /**
     * 教师移动端查看学生成长档案时的公开视图。
     *
     * 调用方必须先在门户服务完成“班级 + 任教学科 + 学生归属”的校验；本方法则固定为
     * 已审核、对学校成员可见的记录，避免教师通过移动端看到尚在审核的个人成长材料。
     */
    public PageResult<EduMobileGrowthSimpleRespVO> getTeacherVisibleGrowthPage(Long studentId, PageParam pageParam) {
        EduStudentGrowthPageReqVO req = new EduStudentGrowthPageReqVO();
        req.setPageNo(pageParam.getPageNo());
        req.setPageSize(pageParam.getPageSize());
        req.setStudentId(studentId);
        PageResult<EduStudentGrowthRecordDO> page = growthRecordMapper.selectPage(req,
                managementService.getCurrentSchoolId(), ALL_GROWTH_TYPES, true, Set.of(studentId),
                false, true, currentUserId());
        List<EduMobileGrowthSimpleRespVO> records = page.getList().stream().map(source -> {
            EduMobileGrowthSimpleRespVO target = new EduMobileGrowthSimpleRespVO();
            target.setId(source.getId());
            target.setRecordType(source.getRecordType());
            target.setRecordTitle(source.getRecordTitle());
            target.setRecordContent(source.getRecordContent());
            target.setRecordDate(source.getRecordDate());
            target.setOrganizationName(source.getOrganizationName());
            return target;
        }).toList();
        return new PageResult<>(records, page.getTotal());
    }

    public EduStudentGrowthRespVO getGrowth(Long id, Set<Integer> allowedTypes) {
        return toGrowth(validateGrowthReadable(id, allowedTypes), null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveGrowth(EduStudentGrowthSaveReqVO reqVO, Set<Integer> allowedTypes, Integer forcedType) {
        int recordType = forcedType == null ? reqVO.getRecordType() : forcedType;
        if (!allowedTypes.contains(recordType)) throw exception(STUDENT_GROWTH_RECORD_INVALID, "记录类型与页面不匹配");
        EduStudentDO student = validateStudentWritable(reqVO.getStudentId());
        validateCycle(reqVO.getSchoolYearId(), reqVO.getSemesterId());
        EduStudentGrowthRecordDO target;
        if (reqVO.getId() == null) {
            target = new EduStudentGrowthRecordDO();
            target.setSchoolId(managementService.getCurrentSchoolId());
            target.setReviewStatus(0);
            target.setReviewerUserId(0L);
            target.setReviewRemark("");
            target.setSourceType(1);
        } else {
            EduStudentGrowthRecordDO current = validateGrowthWritable(reqVO.getId(), allowedTypes);
            if (!Objects.equals(current.getReviewStatus(), 0) && !Objects.equals(current.getReviewStatus(), 3)) {
                throw exception(STUDENT_GROWTH_RECORD_STATE_INVALID, "只有草稿或驳回记录可以修改");
            }
            target = new EduStudentGrowthRecordDO();
            target.setId(current.getId());
            target.setReviewStatus(0);
            target.setReviewerUserId(0L);
            target.setReviewTime(null);
            target.setReviewRemark("");
            target.setSourceType(current.getSourceType());
            target.setSourceId(current.getSourceId());
        }
        copyGrowth(reqVO, target, student, recordType);
        if (target.getId() == null) growthRecordMapper.insert(target); else growthRecordMapper.updateById(target);
        return target.getId();
    }

    /** Agent V2 只能为当前学生本人创建待确认的成长草稿，不能指定其他 student_id。 */
    @Transactional(rollbackFor = Exception.class)
    public Long createSelfGrowthFromAgentV2(Integer recordType, String title, String content,
                                             java.time.LocalDate recordDate, Integer visibilityScope,
                                             Long sourceId) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (scope.getSelfStudentIds().size() != 1 || !Set.of(3, 4, 6).contains(recordType)) {
            throw exception(STUDENT_GROWTH_RECORD_INVALID, "Agent V2 仅允许已绑定学生本人提交活动、志愿服务或成长反思草稿");
        }
        EduStudentDO student = validateStudentWritable(scope.getSelfStudentIds().iterator().next());
        EduStudentGrowthRecordDO target = new EduStudentGrowthRecordDO();
        target.setSchoolId(managementService.getCurrentSchoolId());
        target.setStudentId(student.getId());
        target.setGradeId(student.getGradeId());
        target.setClassId(student.getClassId());
        target.setRecordType(recordType);
        target.setRecordTitle(title.trim());
        target.setRecordContent(content.trim());
        target.setRecordDate(recordDate);
        target.setOrganizationName(""); target.setRoleName(""); target.setCertificateNo("");
        target.setEvidenceJson("[]"); target.setVisibilityScope(visibilityScope == null ? 1 : visibilityScope);
        target.setReviewStatus(0); target.setReviewerUserId(0L); target.setReviewRemark("");
        target.setSourceType(3); target.setSourceId(sourceId);
        growthRecordMapper.insert(target);
        return target.getId();
    }

    public void submitGrowth(Long id, Set<Integer> allowedTypes) {
        EduStudentGrowthRecordDO current = validateGrowthWritable(id, allowedTypes);
        if (!Objects.equals(current.getReviewStatus(), 0) && !Objects.equals(current.getReviewStatus(), 3)) {
            throw exception(STUDENT_GROWTH_RECORD_STATE_INVALID, "只有草稿或驳回记录可以提交审核");
        }
        EduStudentGrowthRecordDO update = new EduStudentGrowthRecordDO();
        update.setId(id); update.setReviewStatus(1); update.setReviewRemark("");
        growthRecordMapper.updateById(update);
    }

    public void reviewGrowth(EduStudentGrowthReviewReqVO reqVO, Set<Integer> allowedTypes) {
        EduStudentGrowthRecordDO current = validateGrowthReadable(reqVO.getId(), allowedTypes);
        if (!Objects.equals(current.getReviewStatus(), 1)) {
            throw exception(STUDENT_GROWTH_RECORD_STATE_INVALID, "只有待审核记录可以审核");
        }
        EduStudentGrowthRecordDO update = new EduStudentGrowthRecordDO();
        update.setId(current.getId()); update.setReviewStatus(reqVO.getResult());
        update.setReviewerUserId(currentUserId()); update.setReviewTime(LocalDateTime.now());
        update.setReviewRemark(reqVO.getRemark().trim());
        growthRecordMapper.updateById(update);
    }

    public void deleteGrowth(Long id, Set<Integer> allowedTypes) {
        EduStudentGrowthRecordDO current = validateGrowthWritable(id, allowedTypes);
        if (!Objects.equals(current.getReviewStatus(), 0) && !Objects.equals(current.getReviewStatus(), 3)) {
            throw exception(STUDENT_GROWTH_RECORD_STATE_INVALID, "只有草稿或驳回记录可以删除");
        }
        growthRecordMapper.deleteById(id);
    }

    public PageResult<EduStudentQualityRespVO> getQualityPage(EduStudentQualityPageReqVO reqVO) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        Long userId = currentUserId();
        boolean guardianView = guardianMapper.selectByUserId(userId) != null;
        PageResult<EduStudentQualityEvaluationDO> page = qualityEvaluationMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), scope.isAllSchool(), visibleStudentIds(scope),
                scope.isContentManagementAllowed(), guardianView, userId);
        return new PageResult<>(mapQuality(page.getList()), page.getTotal());
    }

    public EduStudentQualityRespVO getQuality(Long id) {
        return toQuality(validateQualityReadable(id), null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveQuality(EduStudentQualitySaveReqVO reqVO) {
        EduStudentDO student = validateStudentWritable(reqVO.getStudentId());
        validateCycle(reqVO.getSchoolYearId(), reqVO.getSemesterId());
        Map<String, BigDecimal> scores = validateDimensions(reqVO.getDimensionScores());
        BigDecimal total = scores.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(5), 2, RoundingMode.HALF_UP);
        EduStudentQualityEvaluationDO target;
        if (reqVO.getId() == null) {
            target = new EduStudentQualityEvaluationDO();
            target.setSchoolId(managementService.getCurrentSchoolId());
            target.setEvaluatorUserId(currentUserId());
            target.setStatus(0); target.setReviewerUserId(0L); target.setReviewRemark("");
        } else {
            EduStudentQualityEvaluationDO current = validateQualityWritable(reqVO.getId());
            if (!Objects.equals(current.getStatus(), 0) && !Objects.equals(current.getStatus(), 3)) {
                throw exception(STUDENT_QUALITY_EVALUATION_STATE_INVALID, "只有草稿或驳回评价可以修改");
            }
            target = new EduStudentQualityEvaluationDO();
            target.setId(current.getId()); target.setEvaluatorUserId(current.getEvaluatorUserId());
            target.setStatus(0); target.setReviewerUserId(0L); target.setReviewTime(null); target.setReviewRemark("");
        }
        target.setStudentId(student.getId()); target.setSchoolYearId(reqVO.getSchoolYearId());
        target.setSemesterId(reqVO.getSemesterId()); target.setGradeId(student.getGradeId());
        target.setClassId(student.getClassId()); target.setEvaluationName(reqVO.getEvaluationName().trim());
        target.setEvaluationType(reqVO.getEvaluationType()); target.setDimensionScoresJson(JsonUtils.toJsonString(scores));
        target.setTotalScore(total); target.setEvaluationLevel(levelOf(total));
        target.setStrengths(StrUtil.blankToDefault(reqVO.getStrengths(), "").trim());
        target.setImprovementAdvice(StrUtil.blankToDefault(reqVO.getImprovementAdvice(), "").trim());
        if (target.getId() == null) qualityEvaluationMapper.insert(target); else qualityEvaluationMapper.updateById(target);
        return target.getId();
    }

    public void submitQuality(Long id) {
        EduStudentQualityEvaluationDO current = validateQualityWritable(id);
        if (!Objects.equals(current.getStatus(), 0) && !Objects.equals(current.getStatus(), 3)) {
            throw exception(STUDENT_QUALITY_EVALUATION_STATE_INVALID, "只有草稿或驳回评价可以提交审核");
        }
        EduStudentQualityEvaluationDO update = new EduStudentQualityEvaluationDO();
        update.setId(id); update.setStatus(1); update.setReviewRemark("");
        qualityEvaluationMapper.updateById(update);
    }

    public void reviewQuality(EduStudentQualityReviewReqVO reqVO) {
        EduStudentQualityEvaluationDO current = validateQualityReadable(reqVO.getId());
        if (!Objects.equals(current.getStatus(), 1)) {
            throw exception(STUDENT_QUALITY_EVALUATION_STATE_INVALID, "只有待审核评价可以审核");
        }
        EduStudentQualityEvaluationDO update = new EduStudentQualityEvaluationDO();
        update.setId(current.getId()); update.setStatus(reqVO.getResult());
        update.setReviewerUserId(currentUserId()); update.setReviewTime(LocalDateTime.now());
        update.setReviewRemark(reqVO.getRemark().trim());
        qualityEvaluationMapper.updateById(update);
    }

    public void deleteQuality(Long id) {
        EduStudentQualityEvaluationDO current = validateQualityWritable(id);
        if (!Objects.equals(current.getStatus(), 0) && !Objects.equals(current.getStatus(), 3)) {
            throw exception(STUDENT_QUALITY_EVALUATION_STATE_INVALID, "只有草稿或驳回评价可以删除");
        }
        qualityEvaluationMapper.deleteById(id);
    }

    private EduStudentDO validateStudentWritable(Long studentId) {
        EduStudentDO student = studentId == null ? null : studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(STUDENT_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !visibleStudentIds(scope).contains(studentId)) throw exception(DATA_SCOPE_DENIED);
        return student;
    }

    private EduStudentGrowthRecordDO validateGrowthReadable(Long id, Set<Integer> allowedTypes) {
        EduStudentGrowthRecordDO record = id == null ? null : growthRecordMapper.selectById(id);
        if (record == null || !allowedTypes.contains(record.getRecordType())
                || !Objects.equals(record.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(STUDENT_GROWTH_RECORD_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !visibleStudentIds(scope).contains(record.getStudentId())) {
            throw exception(STUDENT_GROWTH_RECORD_NOT_EXISTS);
        }
        if (!scope.isContentManagementAllowed()) {
            boolean guardian = guardianMapper.selectByUserId(currentUserId()) != null;
            boolean publicToActor = Objects.equals(record.getReviewStatus(), 2)
                    && (!guardian || record.getVisibilityScope() >= 1);
            if (!publicToActor && !( !guardian && Objects.equals(record.getCreator(), String.valueOf(currentUserId())))) {
                throw exception(STUDENT_GROWTH_RECORD_NOT_EXISTS);
            }
        }
        return record;
    }

    private EduStudentGrowthRecordDO validateGrowthWritable(Long id, Set<Integer> allowedTypes) {
        EduStudentGrowthRecordDO record = validateGrowthReadable(id, allowedTypes);
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !Objects.equals(record.getCreator(), String.valueOf(currentUserId()))) {
            throw exception(STUDENT_GROWTH_RECORD_STATE_INVALID, "只能修改自己创建的记录");
        }
        return record;
    }

    private EduStudentQualityEvaluationDO validateQualityReadable(Long id) {
        EduStudentQualityEvaluationDO evaluation = id == null ? null : qualityEvaluationMapper.selectById(id);
        if (evaluation == null || !Objects.equals(evaluation.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(STUDENT_QUALITY_EVALUATION_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !visibleStudentIds(scope).contains(evaluation.getStudentId())) {
            throw exception(STUDENT_QUALITY_EVALUATION_NOT_EXISTS);
        }
        if (!scope.isContentManagementAllowed() && !Objects.equals(evaluation.getStatus(), 2)
                && !Objects.equals(evaluation.getEvaluatorUserId(), currentUserId())) {
            throw exception(STUDENT_QUALITY_EVALUATION_NOT_EXISTS);
        }
        return evaluation;
    }

    private EduStudentQualityEvaluationDO validateQualityWritable(Long id) {
        EduStudentQualityEvaluationDO evaluation = validateQualityReadable(id);
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !Objects.equals(evaluation.getEvaluatorUserId(), currentUserId())) {
            throw exception(STUDENT_QUALITY_EVALUATION_STATE_INVALID, "只能修改自己创建的评价");
        }
        return evaluation;
    }

    private void validateCycle(Long schoolYearId, Long semesterId) {
        if (schoolYearId == null) return;
        EduAcademicYearDO year = academicYearMapper.selectById(schoolYearId);
        if (year == null || !Objects.equals(year.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(STUDENT_GROWTH_RECORD_INVALID, "学年不存在");
        }
        if (semesterId != null) {
            EduSemesterDO semester = semesterMapper.selectById(semesterId);
            if (semester == null || !Objects.equals(semester.getSchoolYearId(), schoolYearId)
                    || !Objects.equals(semester.getSchoolId(), managementService.getCurrentSchoolId())) {
                throw exception(STUDENT_GROWTH_RECORD_INVALID, "学期不属于所选学年");
            }
        }
    }

    private Map<String, BigDecimal> validateDimensions(Map<String, BigDecimal> source) {
        if (source == null || !Objects.equals(new HashSet<>(source.keySet()), QUALITY_DIMENSIONS)) {
            throw exception(STUDENT_QUALITY_EVALUATION_INVALID, "必须完整填写德、智、体、美、劳五个维度");
        }
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        for (String key : List.of("morality", "academics", "fitness", "aesthetics", "labor")) {
            BigDecimal value = source.get(key);
            if (value == null || value.compareTo(BigDecimal.ZERO) < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw exception(STUDENT_QUALITY_EVALUATION_INVALID, "维度分数必须在 0 到 100 之间");
            }
            result.put(key, value.setScale(2, RoundingMode.HALF_UP));
        }
        return result;
    }

    private void copyGrowth(EduStudentGrowthSaveReqVO source, EduStudentGrowthRecordDO target,
                            EduStudentDO student, int recordType) {
        target.setStudentId(student.getId()); target.setSchoolYearId(source.getSchoolYearId());
        target.setSemesterId(source.getSemesterId()); target.setGradeId(student.getGradeId());
        target.setClassId(student.getClassId()); target.setRecordType(recordType);
        target.setRecordTitle(source.getRecordTitle().trim()); target.setRecordContent(source.getRecordContent().trim());
        target.setRecordDate(source.getRecordDate());
        target.setOrganizationName(StrUtil.blankToDefault(source.getOrganizationName(), "").trim());
        target.setRoleName(StrUtil.blankToDefault(source.getRoleName(), "").trim());
        target.setDurationHours(source.getDurationHours()); target.setScoreValue(source.getScoreValue());
        target.setCertificateNo(StrUtil.blankToDefault(source.getCertificateNo(), "").trim());
        target.setEvidenceJson(JsonUtils.toJsonString(source.getEvidenceFileIds() == null ? List.of() : source.getEvidenceFileIds()));
        target.setVisibilityScope(source.getVisibilityScope());
    }

    private List<EduStudentGrowthRespVO> mapGrowth(List<EduStudentGrowthRecordDO> records) {
        Map<Long, EduStudentDO> students = studentMap(records.stream().map(EduStudentGrowthRecordDO::getStudentId).toList());
        return records.stream().map(item -> toGrowth(item, students.get(item.getStudentId()))).toList();
    }

    private List<EduStudentQualityRespVO> mapQuality(List<EduStudentQualityEvaluationDO> records) {
        Map<Long, EduStudentDO> students = studentMap(records.stream().map(EduStudentQualityEvaluationDO::getStudentId).toList());
        return records.stream().map(item -> toQuality(item, students.get(item.getStudentId()))).toList();
    }

    private Map<Long, EduStudentDO> studentMap(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return studentMapper.selectBatchIds(new HashSet<>(ids)).stream()
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
    }

    private EduStudentGrowthRespVO toGrowth(EduStudentGrowthRecordDO source, EduStudentDO student) {
        if (student == null) student = studentMapper.selectById(source.getStudentId());
        EduStudentGrowthRespVO target = new EduStudentGrowthRespVO();
        target.setId(source.getId()); target.setStudentId(source.getStudentId());
        target.setStudentName(student == null ? "已删除学生" : student.getName());
        target.setStudentNo(student == null ? "" : student.getStudentNo());
        target.setSchoolYearId(source.getSchoolYearId()); target.setSemesterId(source.getSemesterId());
        target.setGradeId(source.getGradeId()); target.setClassId(source.getClassId());
        target.setRecordType(source.getRecordType()); target.setRecordTitle(source.getRecordTitle());
        target.setRecordContent(source.getRecordContent()); target.setRecordDate(source.getRecordDate());
        target.setOrganizationName(source.getOrganizationName()); target.setRoleName(source.getRoleName());
        target.setDurationHours(source.getDurationHours()); target.setScoreValue(source.getScoreValue());
        target.setCertificateNo(source.getCertificateNo());
        target.setEvidenceFileIds(StrUtil.isBlank(source.getEvidenceJson()) ? List.of()
                : JsonUtils.parseArray(source.getEvidenceJson(), Long.class));
        target.setVisibilityScope(source.getVisibilityScope()); target.setReviewStatus(source.getReviewStatus());
        target.setReviewerUserId(source.getReviewerUserId()); target.setReviewTime(source.getReviewTime());
        target.setReviewRemark(source.getReviewRemark()); target.setSourceType(source.getSourceType());
        target.setSourceId(source.getSourceId()); target.setCreator(source.getCreator());
        target.setCreateTime(source.getCreateTime());
        return target;
    }

    @SuppressWarnings("unchecked")
    private EduStudentQualityRespVO toQuality(EduStudentQualityEvaluationDO source, EduStudentDO student) {
        if (student == null) student = studentMapper.selectById(source.getStudentId());
        EduStudentQualityRespVO target = new EduStudentQualityRespVO();
        target.setId(source.getId()); target.setStudentId(source.getStudentId());
        target.setStudentName(student == null ? "已删除学生" : student.getName());
        target.setStudentNo(student == null ? "" : student.getStudentNo());
        target.setSchoolYearId(source.getSchoolYearId()); target.setSemesterId(source.getSemesterId());
        target.setGradeId(source.getGradeId()); target.setClassId(source.getClassId());
        target.setEvaluationName(source.getEvaluationName()); target.setEvaluationType(source.getEvaluationType());
        target.setEvaluatorUserId(source.getEvaluatorUserId());
        Map<String, Object> raw = JsonUtils.parseObject(source.getDimensionScoresJson(), Map.class);
        Map<String, BigDecimal> scores = new LinkedHashMap<>();
        if (raw != null) raw.forEach((key, value) -> scores.put(key, new BigDecimal(String.valueOf(value))));
        target.setDimensionScores(scores); target.setTotalScore(source.getTotalScore());
        target.setEvaluationLevel(source.getEvaluationLevel()); target.setStrengths(source.getStrengths());
        target.setImprovementAdvice(source.getImprovementAdvice()); target.setStatus(source.getStatus());
        target.setReviewerUserId(source.getReviewerUserId()); target.setReviewTime(source.getReviewTime());
        target.setReviewRemark(source.getReviewRemark()); target.setCreator(source.getCreator());
        target.setCreateTime(source.getCreateTime());
        return target;
    }

    private Set<Long> visibleStudentIds(EduDataScope scope) {
        Set<Long> ids = new HashSet<>(scope.getStudentIds()); ids.addAll(scope.getSelfStudentIds()); return ids;
    }

    private String levelOf(BigDecimal total) {
        if (total.compareTo(BigDecimal.valueOf(90)) >= 0) return "优秀";
        if (total.compareTo(BigDecimal.valueOf(80)) >= 0) return "良好";
        if (total.compareTo(BigDecimal.valueOf(70)) >= 0) return "中等";
        if (total.compareTo(BigDecimal.valueOf(60)) >= 0) return "合格";
        return "待提升";
    }

    private Long currentUserId() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        return userId == null ? 0L : userId;
    }
}
