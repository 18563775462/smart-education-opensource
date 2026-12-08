package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.ObjUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.cache.CacheUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.enums.EduDataScopeTypeEnum;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.framework.datapermission.EduExamAccessPolicy;
import cn.iocoder.yudao.module.education.util.EduGradeLevelUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.info.HrmEmployeeDO;
import cn.iocoder.yudao.module.hrm.service.employee.info.HrmEmployeeService;
import cn.iocoder.yudao.module.system.api.permission.RoleApi;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

@Service
@Slf4j
public class EduManagementService {

    /** 学校配置变更频率低，避免每次业务调用都查询当前学校。 */
    private final LoadingCache<Long, Long> schoolIdCache = CacheUtils.buildCache(
            Duration.ofSeconds(60), CacheLoader.from(this::loadCurrentSchoolId));

    /** 工作台进入阶段会重复读取任教范围，短时间复用可减少多次远程查询。 */
    private final LoadingCache<TeachingScopeKey, EduExamTeachingScopeRespVO> teachingScopeCache = CacheUtils.buildCache(
            Duration.ofSeconds(30), CacheLoader.from(key -> loadExamTeachingScope()));

    @Resource private EduCampusMapper campusMapper;
    @Resource private EduSchoolMapper schoolMapper;
    @Resource private EduAcademicYearMapper academicYearMapper;
    @Resource private EduSemesterMapper semesterMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduStudentGuardianMapper studentGuardianMapper;
    @Resource private EduTeachingAssignmentMapper assignmentMapper;
    @Resource private EduTimetableMapper timetableMapper;
    @Resource private EduCourseScheduleMapper courseScheduleMapper;
    @Resource private EduExamMapper examMapper;
    @Resource private EduExamSubjectMapper examSubjectMapper;
    @Resource private EduRoleDataScopeMapper roleDataScopeMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private HrmEmployeeService employeeService;
    @Resource private RoleApi roleApi;

    // ===== 组织和基础数据 =====

    public Long saveSchool(EduSchoolSaveReqVO reqVO) {
        dataScopeService.checkSchoolWide();
        requireCatalog(StrUtil.isNotBlank(reqVO.getSchoolName())
                && StrUtil.isNotBlank(reqVO.getSchoolCode()), "学校名称与编码");
        EduSchoolDO entity = BeanUtils.toBean(reqVO, EduSchoolDO.class);
        if (reqVO.getId() == null) {
            schoolMapper.insert(entity);
        } else {
            validateSchool(reqVO.getId());
            schoolMapper.updateById(entity);
        }
        schoolIdCache.invalidateAll();
        return entity.getId();
    }

    public EduSchoolDO getSchool(Long id) { return validateSchool(id); }

    public PageResult<EduSchoolDO> getSchoolPage(EduPageReqVO reqVO) {
        return schoolMapper.selectPage(reqVO);
    }

    public void deleteSchool(Long id) {
        dataScopeService.checkSchoolWide();
        validateSchool(id);
        if (Objects.equals(id, getCurrentSchoolId())) {
            throw exception(CATALOG_PARAMETER_INVALID, "当前学校不允许删除");
        }
        schoolMapper.deleteById(id);
        schoolIdCache.invalidateAll();
    }

    public Long saveSemester(EduSemesterSaveReqVO reqVO) {
        dataScopeService.checkSchoolWide();
        EduAcademicYearDO year = validateAcademicYear(reqVO.getSchoolYearId());
        requireCatalog(year.getStartDate() != null && year.getEndDate() != null, "学年日期");
        requireCatalog(reqVO.getSemesterNo() != null
                && (reqVO.getSemesterNo() == 1 || reqVO.getSemesterNo() == 2), "学期序号");
        requireCatalog(reqVO.getStartDate() != null && reqVO.getEndDate() != null
                && !reqVO.getStartDate().isAfter(reqVO.getEndDate())
                && !reqVO.getStartDate().isBefore(year.getStartDate())
                && !reqVO.getEndDate().isAfter(year.getEndDate()), "学期日期");
        EduSemesterDO duplicate = semesterMapper.selectBySchoolYearAndNo(
                reqVO.getSchoolYearId(), reqVO.getSemesterNo());
        if (duplicate != null && !Objects.equals(duplicate.getId(), reqVO.getId())) {
            throw exception(CATALOG_PARAMETER_INVALID, "同一学年已存在该学期");
        }
        EduSemesterDO entity = BeanUtils.toBean(reqVO, EduSemesterDO.class);
        entity.setSchoolId(getCurrentSchoolId());
        entity.setCurrentFlag(Boolean.TRUE.equals(reqVO.getCurrentFlag()));
        if (Boolean.TRUE.equals(entity.getCurrentFlag())) {
            semesterMapper.clearCurrent(entity.getSchoolId(), entity.getId());
        }
        if (reqVO.getId() == null) semesterMapper.insert(entity); else {
            validateSemester(reqVO.getId());
            semesterMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduSemesterDO getSemester(Long id) { return validateSemester(id); }

    public PageResult<EduSemesterDO> getSemesterPage(EduPageReqVO reqVO) {
        return semesterMapper.selectPage(currentSchool(reqVO));
    }

    public void deleteSemester(Long id) {
        dataScopeService.checkSchoolWide();
        validateSemester(id);
        semesterMapper.deleteById(id);
    }

    public Long saveCampus(EduCatalogSaveReqVO reqVO) {
        dataScopeService.checkSchoolWide();
        requireCatalog(StrUtil.isNotBlank(reqVO.getCode()), "校区编码");
        if (reqVO.getPrincipalEmployeeId() != null) {
            requireCatalog(employeeService.getEmployee(reqVO.getPrincipalEmployeeId()) != null, "校区负责人");
        }
        EduCampusDO entity = BeanUtils.toBean(reqVO, EduCampusDO.class);
        entity.setSchoolId(getCurrentSchoolId());
        if (reqVO.getId() == null) campusMapper.insert(entity); else {
            validateCampus(reqVO.getId());
            campusMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduCampusDO getCampus(Long id) { return validateCampus(id); }
    public PageResult<EduCampusDO> getCampusPage(EduPageReqVO reqVO) { return campusMapper.selectPage(currentSchool(reqVO)); }
    public void deleteCampus(Long id) { dataScopeService.checkSchoolWide(); validateCampus(id); campusMapper.deleteById(id); }

    @Transactional(rollbackFor = Exception.class)
    public Long saveAcademicYear(EduCatalogSaveReqVO reqVO) {
        dataScopeService.checkSchoolWide();
        requireCatalog(reqVO.getStartDate() != null && reqVO.getEndDate() != null
                && !reqVO.getStartDate().isAfter(reqVO.getEndDate()), "学年日期");
        EduAcademicYearDO entity = BeanUtils.toBean(reqVO, EduAcademicYearDO.class);
        entity.setSchoolId(getCurrentSchoolId());
        entity.setCurrentFlag(Boolean.TRUE.equals(reqVO.getCurrent()));
        if (Boolean.TRUE.equals(entity.getCurrentFlag())) {
            academicYearMapper.clearCurrent(entity.getSchoolId(), entity.getId());
        }
        if (reqVO.getId() == null) academicYearMapper.insert(entity); else {
            validateAcademicYear(reqVO.getId());
            academicYearMapper.updateById(entity);
        }
        syncSemesters(entity);
        return entity.getId();
    }

    /**
     * 学年升年级预览。管理员在管理端复核每个班级的当前年级、目标年级和学生数后，
     * 再调用 {@link #applyClassPromotion(Long)} 执行，不会在学年保存时自动升级。
     */
    public EduClassPromotionPreviewRespVO previewClassPromotion(Long academicYearId) {
        dataScopeService.checkSchoolWide();
        EduAcademicYearDO year = validateAcademicYear(academicYearId);
        List<PromotionPlanItem> plan = buildPromotionPlan(year);
        EduClassPromotionPreviewRespVO preview = new EduClassPromotionPreviewRespVO();
        preview.setAcademicYearId(year.getId());
        preview.setAcademicYearName(year.getName());
        preview.setTargetYear(year.getStartDate() == null ? null : year.getStartDate().getYear());
        int promoteCount = 0;
        long studentCount = 0L;
        List<EduClassPromotionPreviewRespVO.Item> items = new ArrayList<>(plan.size());
        for (PromotionPlanItem planItem : plan) {
            EduClassPromotionPreviewRespVO.Item item = new EduClassPromotionPreviewRespVO.Item();
            item.setClassId(planItem.classId());
            item.setClassName(planItem.className());
            item.setCampusId(planItem.campusId());
            item.setCurrentGradeId(planItem.currentGradeId());
            item.setCurrentGradeName(planItem.currentGradeName());
            item.setTargetGradeId(planItem.targetGradeId());
            item.setTargetGradeName(planItem.targetGradeName());
            item.setEntryYear(planItem.entryYear());
            item.setStudentCount(planItem.studentCount());
            item.setAction(planItem.action());
            item.setReason(planItem.reason());
            items.add(item);
            if ("PROMOTE".equals(planItem.action())) {
                promoteCount++;
                studentCount += planItem.studentCount() == null ? 0 : planItem.studentCount();
            }
        }
        preview.setPromoteCount(promoteCount);
        preview.setSkipCount(plan.size() - promoteCount);
        preview.setStudentCount(studentCount);
        preview.setItems(items);
        return preview;
    }

    @Transactional(rollbackFor = Exception.class)
    public PromotionResult applyClassPromotion(Long academicYearId) {
        dataScopeService.checkSchoolWide();
        EduAcademicYearDO year = validateAcademicYear(academicYearId);
        List<PromotionPlanItem> plan = buildPromotionPlan(year);
        int promotedClasses = 0;
        int promotedStudents = 0;
        for (PromotionPlanItem planItem : plan) {
            if (!"PROMOTE".equals(planItem.action())) {
                continue;
            }
            classMapper.updateById(new EduClassDO().setId(planItem.classId())
                    .setGradeId(planItem.targetGradeId()).setEntryYear(planItem.entryYear()));
            promotedStudents += studentMapper.update(null, new LambdaUpdateWrapper<EduStudentDO>()
                    .set(EduStudentDO::getGradeId, planItem.targetGradeId())
                    .set(EduStudentDO::getAcademicYearId, year.getId())
                    .eq(EduStudentDO::getSchoolId, year.getSchoolId())
                    .eq(EduStudentDO::getClassId, planItem.classId())
                    .eq(EduStudentDO::getGradeId, planItem.currentGradeId()));
            promotedClasses++;
        }
        log.info("[applyClassPromotion][year({}) promotedClasses={} promotedStudents={} skipped={}]",
                year.getId(), promotedClasses, promotedStudents, plan.size() - promotedClasses);
        return new PromotionResult(promotedClasses, promotedStudents, plan.size() - promotedClasses);
    }

    private List<PromotionPlanItem> buildPromotionPlan(EduAcademicYearDO year) {
        if (year == null || year.getStartDate() == null) {
            return List.of();
        }
        Long schoolId = getCurrentSchoolId();
        int targetYear = year.getStartDate().getYear();
        List<EduClassDO> classes = classMapper.selectList(EduClassDO::getSchoolId, List.of(schoolId)).stream()
                .filter(item -> Objects.equals(item.getStatus(), 0)).toList();
        if (classes.isEmpty()) {
            return List.of();
        }
        List<EduGradeDO> grades = gradeMapper.selectList(EduGradeDO::getSchoolId, List.of(schoolId)).stream()
                .filter(item -> Objects.equals(item.getStatus(), 0))
                .filter(item -> item.getCampusId() != null && item.getStage() != null)
                .toList();
        Map<String, List<EduGradeDO>> cohorts = grades.stream().collect(Collectors.groupingBy(
                item -> item.getCampusId() + ":" + item.getStage(),
                Collectors.collectingAndThen(Collectors.toList(), EduGradeLevelUtils::sortByLevel)));

        List<PromotionPlanItem> plan = new ArrayList<>();
        for (EduClassDO clazz : classes) {
            EduGradeDO currentGrade = gradeMapper.selectById(clazz.getGradeId());
            Long studentCount = studentMapper.selectCount(new LambdaQueryWrapper<EduStudentDO>()
                    .eq(EduStudentDO::getSchoolId, schoolId)
                    .eq(EduStudentDO::getClassId, clazz.getId())
                    .eq(EduStudentDO::getGradeId, clazz.getGradeId()));
            if (currentGrade == null) {
                plan.add(skipped(clazz, null, null, studentCount, "年级不存在"));
                continue;
            }
            Integer cohortYear = clazz.getEntryYear();
            if (cohortYear == null || cohortYear <= 0) {
                cohortYear = currentGrade.getEntryYear();
            }
            if (cohortYear == null || cohortYear <= 0) {
                plan.add(skipped(clazz, currentGrade, currentGrade, studentCount, "缺少入学年份"));
                continue;
            }
            List<EduGradeDO> cohort = cohorts.get(clazz.getCampusId() + ":" + currentGrade.getStage());
            if (CollUtil.isEmpty(cohort)) {
                plan.add(skipped(clazz, currentGrade, currentGrade, studentCount, "年级字典不完整"));
                continue;
            }
            int currentIndex = indexOfGrade(cohort, clazz.getGradeId());
            if (currentIndex < 0) {
                plan.add(skipped(clazz, currentGrade, currentGrade, studentCount, "当前年级不在年级序列中"));
                continue;
            }
            int targetIndex = targetYear - cohortYear;
            if (targetIndex <= currentIndex) {
                String reason = targetIndex == currentIndex ? "已是对应年级，无需升级"
                        : "目标学年早于当前年级，不降级";
                plan.add(skipped(clazz, currentGrade, currentGrade, studentCount, reason));
                continue;
            }
            if (targetIndex >= cohort.size()) {
                plan.add(skipped(clazz, currentGrade, currentGrade, studentCount, "已到最高年级，不再升级"));
                continue;
            }
            EduGradeDO targetGrade = cohort.get(targetIndex);
            plan.add(new PromotionPlanItem(clazz.getId(), clazz.getName(), clazz.getCampusId(),
                    currentGrade.getId(), currentGrade.getName(), targetGrade.getId(), targetGrade.getName(),
                    cohortYear, studentCount, "PROMOTE", "升级"));
        }
        plan.sort(Comparator.comparing(PromotionPlanItem::campusId,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(PromotionPlanItem::classId, Comparator.nullsLast(Comparator.naturalOrder())));
        return plan;
    }

    private static PromotionPlanItem skipped(EduClassDO clazz, EduGradeDO currentGrade,
                                             EduGradeDO targetGrade, Long studentCount, String reason) {
        return new PromotionPlanItem(clazz.getId(), clazz.getName(), clazz.getCampusId(),
                currentGrade == null ? null : currentGrade.getId(),
                currentGrade == null ? null : currentGrade.getName(),
                targetGrade == null ? null : targetGrade.getId(),
                targetGrade == null ? null : targetGrade.getName(),
                clazz.getEntryYear(), studentCount, "SKIP", reason);
    }

    private static int indexOfGrade(List<EduGradeDO> cohort, Long gradeId) {
        for (int index = 0; index < cohort.size(); index++) {
            if (Objects.equals(cohort.get(index).getId(), gradeId)) {
                return index;
            }
        }
        return -1;
    }

    private record PromotionPlanItem(Long classId, String className, Long campusId,
                                     Long currentGradeId, String currentGradeName,
                                     Long targetGradeId, String targetGradeName,
                                     Integer entryYear, Long studentCount, String action, String reason) { }

    public record PromotionResult(int classes, int students, int skipped) { }

    public EduAcademicYearDO getAcademicYear(Long id) { return validateAcademicYear(id); }
    public PageResult<EduAcademicYearDO> getAcademicYearPage(EduPageReqVO reqVO) { return academicYearMapper.selectPage(currentSchool(reqVO)); }
    public void deleteAcademicYear(Long id) { dataScopeService.checkSchoolWide(); validateAcademicYear(id); academicYearMapper.deleteById(id); }

    public Long saveGrade(EduCatalogSaveReqVO reqVO) {
        requireCatalog(reqVO.getCampusId() != null && reqVO.getAcademicYearId() != null, "年级归属");
        validateCampus(reqVO.getCampusId());
        validateAcademicYear(reqVO.getAcademicYearId());
        dataScopeService.checkLocation(reqVO.getCampusId(), reqVO.getId(), null);
        EduGradeDO entity = BeanUtils.toBean(reqVO, EduGradeDO.class);
        EduAcademicYearDO schoolYear = validateAcademicYear(reqVO.getAcademicYearId());
        entity.setSchoolId(getCurrentSchoolId());
        entity.setCode(StrUtil.blankToDefault(reqVO.getCode(), String.valueOf(reqVO.getAcademicYearId()) + "-" + reqVO.getName()));
        entity.setEntryYear(schoolYear.getStartDate().getYear());
        entity.setGraduateYear(schoolYear.getEndDate().getYear());
        if (reqVO.getId() == null) gradeMapper.insert(entity); else {
            validateGrade(reqVO.getId());
            gradeMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduGradeDO getGrade(Long id) { return validateGrade(id); }
    public PageResult<EduGradeDO> getGradePage(EduPageReqVO reqVO) { return gradeMapper.selectPage(currentSchool(reqVO)); }
    public void deleteGrade(Long id) { EduGradeDO item = validateGrade(id); dataScopeService.checkLocation(item.getCampusId(), item.getId(), null); gradeMapper.deleteById(id); }

    public Long saveClass(EduCatalogSaveReqVO reqVO) {
        requireCatalog(reqVO.getCampusId() != null && reqVO.getAcademicYearId() != null
                && reqVO.getGradeId() != null && StrUtil.isNotBlank(reqVO.getCode()), "班级归属与编码");
        EduGradeDO grade = validateGrade(reqVO.getGradeId());
        EduAcademicYearDO schoolYear = validateAcademicYear(reqVO.getAcademicYearId());
        // 年级表的 academicYearId 是派生字段，不落库；只校验年级与校区归属。
        if (!Objects.equals(grade.getCampusId(), reqVO.getCampusId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        dataScopeService.checkLocation(reqVO.getCampusId(), reqVO.getGradeId(), reqVO.getId());
        if (reqVO.getHeadTeacherId() != null) {
            EduTeacherDO headTeacher = validateTeacher(reqVO.getHeadTeacherId());
            if (!Objects.equals(headTeacher.getCampusId(), reqVO.getCampusId())) {
                throw exception(DATA_SCOPE_DENIED);
            }
        }
        EduClassDO entity = BeanUtils.toBean(reqVO, EduClassDO.class);
        entity.setSchoolId(getCurrentSchoolId());
        entity.setClassNo(reqVO.getSort() == null ? 1 : reqVO.getSort());
        if (entity.getHeadTeacherId() == null) entity.setHeadTeacherId(0L);
        Integer entryYear = reqVO.getEntryYear();
        if (reqVO.getId() != null && (entryYear == null || entryYear <= 0)) {
            entryYear = validateClass(reqVO.getId()).getEntryYear();
        }
        if (entryYear == null || entryYear <= 0) {
            entryYear = grade.getEntryYear();
        }
        if (entryYear == null || entryYear <= 0) {
            entryYear = schoolYear.getStartDate() == null ? null : schoolYear.getStartDate().getYear();
        }
        if (entryYear == null || entryYear <= 0) {
            throw exception(CATALOG_PARAMETER_INVALID, "班级入学年份");
        }
        entity.setEntryYear(entryYear);
        if (reqVO.getId() == null) classMapper.insert(entity); else {
            classMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduClassDO getClass(Long id) { return validateClass(id); }
    public PageResult<EduClassDO> getClassPage(EduPageReqVO reqVO) { return classMapper.selectPage(currentSchool(reqVO)); }
    public void deleteClass(Long id) { EduClassDO item = validateClass(id); dataScopeService.checkLocation(item.getCampusId(), item.getGradeId(), item.getId()); classMapper.deleteById(id); }

    public Long saveSubject(EduCatalogSaveReqVO reqVO) {
        dataScopeService.checkSchoolWide();
        requireCatalog(StrUtil.isNotBlank(reqVO.getCode()), "学科编码");
        EduSubjectDO entity = BeanUtils.toBean(reqVO, EduSubjectDO.class);
        entity.setSchoolId(getCurrentSchoolId());
        if (reqVO.getId() == null) subjectMapper.insert(entity); else {
            validateSubject(reqVO.getId());
            subjectMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduSubjectDO getSubject(Long id) { return validateSubject(id); }
    public PageResult<EduSubjectDO> getSubjectPage(EduPageReqVO reqVO) { return subjectMapper.selectPage(currentSchool(reqVO)); }
    public void deleteSubject(Long id) { dataScopeService.checkSchoolWide(); validateSubject(id); subjectMapper.deleteById(id); }

    // ===== 人员 =====

    public Long saveTeacher(EduTeacherSaveReqVO reqVO) {
        if (reqVO.getId() == null) {
            EduTeacherDO entity = validateTeacherDraft(reqVO);
            teacherMapper.insert(entity);
            return entity.getId();
        }
        validateCampus(reqVO.getCampusId());
        dataScopeService.checkLocation(reqVO.getCampusId(), null, null);
        HrmEmployeeDO employee = employeeService.getEmployee(reqVO.getEmployeeId());
        if (employee == null || reqVO.getUserId() != null && !Objects.equals(reqVO.getUserId(), employee.getUserId())) {
            throw exception(TEACHER_EMPLOYEE_MISMATCH);
        }
        validateTeacher(reqVO.getId());
        EduTeacherDO entity = BeanUtils.toBean(reqVO, EduTeacherDO.class)
                .setSchoolId(getCurrentSchoolId()).setUserId(employee.getUserId())
                .setName(employee.getName()).setProfessionalTitle(reqVO.getProfessionalTitle());
        teacherMapper.updateById(entity);
        return entity.getId();
    }

    /** 校验教师档案创建草案，不写入正式教师表。 */
    public EduTeacherDO validateTeacherDraft(EduTeacherSaveReqVO reqVO) {
        if (reqVO.getId() != null) {
            throw new IllegalArgumentException("Agent 目前只支持创建教师档案，不支持修改已有档案");
        }
        validateCampus(reqVO.getCampusId());
        dataScopeService.checkLocation(reqVO.getCampusId(), null, null);
        HrmEmployeeDO employee = employeeService.getEmployee(reqVO.getEmployeeId());
        if (employee == null || reqVO.getUserId() != null && !Objects.equals(reqVO.getUserId(), employee.getUserId())) {
            throw exception(TEACHER_EMPLOYEE_MISMATCH);
        }
        EduTeacherDO entity = BeanUtils.toBean(reqVO, EduTeacherDO.class)
                .setSchoolId(getCurrentSchoolId())
                .setUserId(employee.getUserId())
                .setName(employee.getName())
                .setProfessionalTitle(reqVO.getProfessionalTitle());
        if (teacherMapper.selectByEmployeeId(employee.getId()) != null
                || employee.getUserId() != null && teacherMapper.selectByUserId(employee.getUserId()) != null) {
            throw exception(RELATION_DUPLICATE);
        }
        return entity;
    }

    public EduTeacherDO getTeacher(Long id) { return validateTeacher(id); }
    public PageResult<EduTeacherDO> getTeacherPage(EduPageReqVO reqVO) {
        PageResult<EduTeacherDO> page = teacherMapper.selectPage(currentSchool(reqVO));
        for (EduTeacherDO teacher : page.getList()) enrichTeacher(teacher);
        return page;
    }
    public void deleteTeacher(Long id) { EduTeacherDO item = validateTeacher(id); dataScopeService.checkLocation(item.getCampusId(), null, null); teacherMapper.deleteById(id); }

    public Long saveStudent(EduStudentSaveReqVO reqVO) {
        validateStudentLocation(reqVO.getCampusId(), reqVO.getAcademicYearId(), reqVO.getGradeId(), reqVO.getClassId());
        dataScopeService.checkLocation(reqVO.getCampusId(), reqVO.getGradeId(), reqVO.getClassId());
        EduStudentDO entity = BeanUtils.toBean(reqVO, EduStudentDO.class);
        entity.setSchoolId(getCurrentSchoolId());
        entity.setEnrollmentStatus(reqVO.getStatus());
        if (reqVO.getId() == null) studentMapper.insert(entity); else {
            validateStudent(reqVO.getId());
            studentMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduStudentDO getStudent(Long id) { return validateStudent(id); }
    public PageResult<EduStudentDO> getStudentPage(EduPageReqVO reqVO) { return studentMapper.selectPage(currentSchool(reqVO)); }
    public List<EduStudentDO> getStudentList(EduPageReqVO reqVO) { return studentMapper.selectList(currentSchool(reqVO)); }
    public void deleteStudent(Long id) { EduStudentDO item = validateStudent(id); dataScopeService.checkLocation(item.getCampusId(), item.getGradeId(), item.getClassId()); studentMapper.deleteById(id); }

    public Long saveGuardian(EduGuardianSaveReqVO reqVO) {
        // 无归属关系的家长无法判定班级边界，只有全校管理员可单独维护。
        dataScopeService.checkSchoolWide();
        EduGuardianDO entity = BeanUtils.toBean(reqVO, EduGuardianDO.class);
        entity.setSchoolId(getCurrentSchoolId());
        if (entity.getRelationType() == null) entity.setRelationType(1);
        if (reqVO.getId() == null) guardianMapper.insert(entity); else {
            validateGuardian(reqVO.getId());
            guardianMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduGuardianDO getGuardian(Long id) { return validateGuardian(id); }
    public PageResult<EduGuardianDO> getGuardianPage(EduPageReqVO reqVO) { return guardianMapper.selectPage(currentSchool(reqVO)); }
    public void deleteGuardian(Long id) { dataScopeService.checkSchoolWide(); validateGuardian(id); guardianMapper.deleteById(id); }

    @Transactional(rollbackFor = Exception.class)
    public Long bindStudentGuardian(EduStudentGuardianSaveReqVO reqVO) {
        EduStudentDO student = validateStudent(reqVO.getStudentId());
        dataScopeService.checkLocation(student.getCampusId(), student.getGradeId(), student.getClassId());
        validateGuardian(reqVO.getGuardianId());
        if (studentGuardianMapper.selectByStudentIdAndGuardianId(reqVO.getStudentId(), reqVO.getGuardianId()) != null) {
            throw exception(RELATION_DUPLICATE);
        }
        EduStudentGuardianDO relation = BeanUtils.toBean(reqVO, EduStudentGuardianDO.class);
        relation.setSchoolId(getCurrentSchoolId());
        relation.setBindStatus(1);
        studentGuardianMapper.insert(relation);
        return relation.getId();
    }

    public List<EduStudentGuardianDO> getStudentGuardians(Long studentId) {
        validateStudent(studentId);
        return studentGuardianMapper.selectListByStudentId(studentId);
    }

    public void unbindStudentGuardian(Long id) {
        EduStudentGuardianDO relation = studentGuardianMapper.selectById(id);
        if (relation == null) throw exception(GUARDIAN_NOT_EXISTS);
        validateStudent(relation.getStudentId());
        studentGuardianMapper.deleteById(id);
    }

    // ===== 任课关系 =====

    @Transactional(rollbackFor = Exception.class)
    public Long saveAssignment(EduTeachingAssignmentSaveReqVO reqVO) {
        validateStudentLocation(reqVO.getCampusId(), reqVO.getAcademicYearId(), reqVO.getGradeId(), reqVO.getClassId());
        dataScopeService.checkLocation(reqVO.getCampusId(), reqVO.getGradeId(), reqVO.getClassId());
        EduTeacherDO teacher = validateTeacher(reqVO.getTeacherId());
        validateSubject(reqVO.getSubjectId());
        if (!Objects.equals(teacher.getCampusId(), reqVO.getCampusId())) throw exception(DATA_SCOPE_DENIED);
        EduAcademicYearDO year = validateAcademicYear(reqVO.getAcademicYearId());
        EduSemesterDO term = reqVO.getSemester() == null ? null
                : semesterMapper.selectBySchoolYearAndNo(year.getId(), reqVO.getSemester());
        if (!isUsableAssignmentTerm(term, year, getCurrentSchoolId())
                || !Objects.equals(term.getSemesterNo(), reqVO.getSemester())
                || reqVO.getSemesterId() != null && !Objects.equals(reqVO.getSemesterId(), term.getId())) {
            throw exception(ASSIGNMENT_TERM_INVALID);
        }
        EduTeachingAssignmentDO entity = BeanUtils.toBean(reqVO, EduTeachingAssignmentDO.class)
                .setSchoolId(getCurrentSchoolId())
                .setSemesterId(term.getId())
                .setTeacherUserId(teacher.getUserId())
                .setRoleType(1)
                .setMainFlag(false)
                .setStartDate(term.getStartDate())
                .setEndDate(term.getEndDate());
        if (reqVO.getId() == null) assignmentMapper.insert(entity); else {
            validateAssignment(reqVO.getId());
            assignmentMapper.updateById(entity);
        }
        return entity.getId();
    }

    public EduTeachingAssignmentDO getAssignment(Long id) { return validateAssignment(id); }
    public PageResult<EduTeachingAssignmentDO> getAssignmentPage(EduPageReqVO reqVO) {
        PageResult<EduTeachingAssignmentDO> page = assignmentMapper.selectPage(currentSchool(reqVO));
        page.getList().forEach(this::enrichAssignment);
        return page;
    }
    public void deleteAssignment(Long id) {
        EduTeachingAssignmentDO item = validateAssignment(id);
        dataScopeService.checkLocation(item.getCampusId(), item.getGradeId(), item.getClassId());
        assignmentMapper.deleteById(id);
    }

    // ===== 教师排课 =====

    @Transactional(rollbackFor = Exception.class)
    public Long saveCourseSchedule(EduCourseScheduleSaveReqVO reqVO) {
        EduCourseScheduleDO entity = validateCourseScheduleDraft(reqVO);
        if (reqVO.getId() == null) {
            courseScheduleMapper.insert(entity);
        } else {
            validateCourseSchedule(reqVO.getId());
            courseScheduleMapper.updateById(entity);
        }
        return entity.getId();
    }

    /**
     * 校验排课草案并返回补全任课关系后的课表实体，不写入数据库。
     * Agent 生成草案时调用，确认执行时 {@link #saveCourseSchedule} 会再次执行同一套校验。
     */
    public EduCourseScheduleDO validateCourseScheduleDraft(EduCourseScheduleSaveReqVO reqVO) {
        EduTeachingAssignmentDO assignment = validateAssignment(reqVO.getAssignmentId());
        dataScopeService.checkLocation(assignment.getCampusId(), assignment.getGradeId(), assignment.getClassId());
        if (reqVO.getStartTime() == null || reqVO.getEndTime() == null
                || !reqVO.getStartTime().isBefore(reqVO.getEndTime())
                || reqVO.getStartWeek() == null || reqVO.getEndWeek() == null
                || reqVO.getStartWeek() > reqVO.getEndWeek()) {
            throw exception(SCHEDULE_TIME_INVALID);
        }
        EduSemesterDO semester = requireSemester(assignment.getAcademicYearId(), assignment.getSemester());
        EduTimetableDO timetable = timetableMapper.selectCurrent(semester.getId(), assignment.getClassId());
        if (timetable == null) {
            timetable = new EduTimetableDO()
                    .setSchoolId(getCurrentSchoolId())
                    .setSemesterId(semester.getId())
                    .setGradeId(assignment.getGradeId())
                    .setClassId(assignment.getClassId())
                    .setVersionNo(1)
                    .setEffectiveDate(semester.getStartDate())
                    .setStatus(reqVO.getStatus())
                    .setPublishedFlag(false);
            timetableMapper.insert(timetable);
        }
        EduCourseScheduleDO entity = BeanUtils.toBean(reqVO, EduCourseScheduleDO.class)
                .setSchoolId(getCurrentSchoolId())
                .setTimetableId(timetable.getId())
                .setAcademicYearId(assignment.getAcademicYearId())
                .setSemester(assignment.getSemester())
                .setCampusId(assignment.getCampusId())
                .setGradeId(assignment.getGradeId())
                .setClassId(assignment.getClassId())
                .setSubjectId(assignment.getSubjectId())
                .setTeacherId(assignment.getTeacherId())
                .setTeacherUserId(assignment.getTeacherUserId());
        validateScheduleConflict(entity);
        return entity;
    }

    public EduCourseScheduleDO getCourseSchedule(Long id) {
        return validateCourseSchedule(id);
    }

    public List<EduCourseScheduleDO> getCourseScheduleList(EduCourseScheduleListReqVO reqVO) {
        EduSemesterDO semester = requireSemester(reqVO.getAcademicYearId(), reqVO.getSemester());
        List<EduTimetableDO> timetables = timetableMapper.selectList(semester.getId(), reqVO.getClassId());
        if (timetables.isEmpty()) return Collections.emptyList();
        Map<Long, EduTimetableDO> timetableMap = new HashMap<>();
        for (EduTimetableDO timetable : timetables) timetableMap.put(timetable.getId(), timetable);
        List<EduCourseScheduleDO> items = courseScheduleMapper.selectListByTimetableIds(timetableMap.keySet(), reqVO.getTeacherId());
        for (EduCourseScheduleDO item : items) enrichCourseSchedule(item, timetableMap.get(item.getTimetableId()), semester);
        return items;
    }

    public void deleteCourseSchedule(Long id) {
        EduCourseScheduleDO item = validateCourseSchedule(id);
        dataScopeService.checkLocation(item.getCampusId(), item.getGradeId(), item.getClassId());
        courseScheduleMapper.deleteById(id);
    }

    private void validateScheduleConflict(EduCourseScheduleDO entity) {
        for (EduCourseScheduleDO existing : courseScheduleMapper.selectCandidates(entity)) {
            if (Objects.equals(entity.getTeacherId(), existing.getTeacherId())) {
                throw exception(SCHEDULE_TEACHER_CONFLICT);
            }
            if (Objects.equals(entity.getClassId(), existing.getClassId())) {
                throw exception(SCHEDULE_CLASS_CONFLICT);
            }
        }
    }

    // ===== 考试管理 =====

    @Transactional(rollbackFor = Exception.class)
    public Long saveExam(EduExamSaveReqVO reqVO) {
        validateStudentLocation(reqVO.getCampusId(), reqVO.getAcademicYearId(), reqVO.getGradeId(), reqVO.getClassId());
        validateSubject(reqVO.getSubjectId());
        if (reqVO.getStartTime() == null || reqVO.getEndTime() == null
                || !reqVO.getStartTime().isBefore(reqVO.getEndTime())) {
            throw exception(EXAM_TIME_INVALID);
        }
        EduExamDO sameCode = examMapper.selectByNameAndClassId(reqVO.getName(), reqVO.getClassId());
        if (sameCode != null && !Objects.equals(sameCode.getId(), reqVO.getId())) {
            throw exception(EXAM_CODE_DUPLICATE);
        }
        EduSemesterDO semester = requireSemester(reqVO.getAcademicYearId(), reqVO.getSemester());
        EduAcademicYearDO examYear = validateAcademicYear(reqVO.getAcademicYearId());
        if (!isUsableAssignmentTerm(semester, examYear, getCurrentSchoolId())
                || reqVO.getStartTime().toLocalDate().isBefore(semester.getStartDate())
                || reqVO.getEndTime().toLocalDate().isAfter(semester.getEndDate())) throw exception(EXAM_TIME_INVALID);
        EduExamDO entity = BeanUtils.toBean(reqVO, EduExamDO.class)
                .setSchoolId(getCurrentSchoolId())
                .setSemesterId(semester.getId())
                .setStartDate(reqVO.getStartTime().toLocalDate())
                .setEndDate(reqVO.getEndTime().toLocalDate())
                .setArchiveStatus(0);
        entity.setTenantId(TenantContextHolder.getTenantId());
        checkExamTeachingAccess(entity);
        if (reqVO.getId() == null) {
            examMapper.insert(entity);
        } else {
            checkExamTeachingAccess(validateExam(reqVO.getId()));
            examMapper.updateById(entity);
        }
        EduExamSubjectDO examSubject = examSubjectMapper.selectByExamAndSubject(entity.getId(), reqVO.getSubjectId());
        if (examSubject == null) {
            examSubjectMapper.insert(new EduExamSubjectDO()
                    .setSchoolId(entity.getSchoolId())
                    .setExamId(entity.getId())
                    .setSubjectId(reqVO.getSubjectId())
                    .setFullScore(new java.math.BigDecimal("100"))
                    .setPassScore(new java.math.BigDecimal("60"))
                    .setWeight(java.math.BigDecimal.ONE)
                    .setSort(1));
        }
        examSubjectMapper.deleteOtherSubjects(entity.getId(), reqVO.getSubjectId());
        return entity.getId();
    }

    public EduExamDO getExam(Long id) {
        EduExamDO exam = validateExam(id);
        checkExamTeachingAccess(exam);
        enrichExamFullScores(Collections.singletonList(exam));
        return exam;
    }

    public PageResult<EduExamDO> getExamPage(EduPageReqVO reqVO) {
        currentSchool(reqVO);
        // The same row predicate guards count/list/selectById and direct score aggregates.
        PageResult<EduExamDO> page = examMapper.selectPage(reqVO);
        enrichExams(page.getList());
        enrichExamFullScores(page.getList());
        return page;
    }

    private void enrichExamFullScores(List<EduExamDO> exams) {
        Set<Long> examIds = new HashSet<>();
        Set<Long> subjectIds = new HashSet<>();
        exams.forEach(exam -> {
            if (exam.getId() != null && exam.getSubjectId() != null) {
                examIds.add(exam.getId());
                subjectIds.add(exam.getSubjectId());
            }
        });
        if (examIds.isEmpty()) return;
        record ExamSubject(Long examId, Long subjectId) { }
        Map<ExamSubject, EduExamSubjectDO> scores = new HashMap<>();
        for (var row : examSubjectMapper.selectListByExamIdsAndSubjectIds(examIds, subjectIds)) {
            scores.put(new ExamSubject(row.getExamId(), row.getSubjectId()), row);
        }
        exams.forEach(exam -> {
            var score = scores.get(new ExamSubject(exam.getId(), exam.getSubjectId()));
            if (score != null && Objects.equals(score.getSchoolId(), exam.getSchoolId())) exam.setFullScore(score.getFullScore());
        });
    }

    public EduExamTeachingScopeRespVO getExamTeachingScope() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        Long tenantId = TenantContextHolder.getTenantId();
        if (userId == null || tenantId == null) return loadExamTeachingScope();
        try {
            return teachingScopeCache.get(new TeachingScopeKey(tenantId, userId));
        } catch (Exception ex) {
            return loadExamTeachingScope();
        }
    }

    private EduExamTeachingScopeRespVO loadExamTeachingScope() {
        List<EduTeachingAssignmentDO> assignments = getCurrentExamAssignments();
        return new EduExamTeachingScopeRespVO(assignments == null, assignments == null
                ? Collections.emptyList() : assignments);
    }

    private record TeachingScopeKey(Long tenantId, Long userId) {}

    /** 明确管理范围与本人任教是独立授权路径，管理范围未命中不能以 null 回退放行。 */
    public void checkExamTeachingAccess(EduExamDO exam) {
        if (!EduExamAccessPolicy.permitsExam(dataScopeService.resolveCurrent(), exam)) throw exception(DATA_SCOPE_DENIED);
    }

    private List<EduTeachingAssignmentDO> getCurrentExamAssignments() {
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (EduExamAccessPolicy.hasManagement(scope)) return null;
        return getOwnExamAssignments();
    }

    /** 只取本人启用教师档案；不把列表查询中的管理范围 null 标记当作对象授权。 */
    private List<EduTeachingAssignmentDO> getOwnExamAssignments() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (userId == null) return Collections.emptyList();
        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        if (teacher == null || !Objects.equals(teacher.getStatus(), 0)) return Collections.emptyList();
        List<EduTeachingAssignmentDO> assignments = assignmentMapper.selectActiveListByTeacherId(teacher.getId());
        assignments.forEach(this::enrichAssignment);
        EduDataScope scope = dataScopeService.resolveCurrent();
        return assignments.stream().filter(assignment -> scope.getTeachingExamGrants().stream().anyMatch(grant ->
                EduExamAccessPolicy.validGrant(scope, grant) && Objects.equals(grant.semesterId(), assignment.getSemesterId())
                        && Objects.equals(grant.classId(), assignment.getClassId())
                        && Objects.equals(grant.subjectId(), assignment.getSubjectId())
                        && Objects.equals(grant.gradeId(), assignment.getGradeId())
                        && Objects.equals(grant.campusId(), assignment.getCampusId()))).toList();
    }

    private void enrichExams(List<EduExamDO> exams) {
        if (CollUtil.isEmpty(exams)) return;
        // 批量装载引用字典，避免每一行都对学年、年级、班级、校区、学科做多次单条查询。
        Set<Long> semesterIds = exams.stream().map(EduExamDO::getSemesterId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Map<Long, EduSemesterDO> semesters = semesterIds.isEmpty() ? Collections.emptyMap()
                : semesterMapper.selectBatchIds(semesterIds).stream()
                .collect(java.util.stream.Collectors.toMap(EduSemesterDO::getId, item -> item));
        Set<Long> yearIds = semesters.values().stream().map(EduSemesterDO::getSchoolYearId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Map<Long, EduAcademicYearDO> years = yearIds.isEmpty() ? Collections.emptyMap()
                : academicYearMapper.selectBatchIds(yearIds).stream()
                .collect(java.util.stream.Collectors.toMap(EduAcademicYearDO::getId, item -> item));
        Set<Long> gradeIds = exams.stream().map(EduExamDO::getGradeId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Map<Long, EduGradeDO> grades = gradeIds.isEmpty() ? Collections.emptyMap()
                : gradeMapper.selectBatchIds(gradeIds).stream()
                .collect(java.util.stream.Collectors.toMap(EduGradeDO::getId, item -> item));
        Set<Long> classIds = exams.stream().map(EduExamDO::getClassId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Map<Long, EduClassDO> classes = classIds.isEmpty() ? Collections.emptyMap()
                : classMapper.selectBatchIds(classIds).stream()
                .collect(java.util.stream.Collectors.toMap(EduClassDO::getId, item -> item));
        Set<Long> subjectIds = exams.stream().map(EduExamDO::getSubjectId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Collections.emptyMap()
                : subjectMapper.selectBatchIds(subjectIds).stream()
                .collect(java.util.stream.Collectors.toMap(EduSubjectDO::getId, item -> item));
        Set<Long> campusIds = new HashSet<>();
        classes.values().forEach(clazz -> { if (clazz.getCampusId() != null) campusIds.add(clazz.getCampusId()); });
        grades.values().forEach(grade -> { if (grade.getCampusId() != null) campusIds.add(grade.getCampusId()); });
        Map<Long, EduCampusDO> campuses = campusIds.isEmpty() ? Collections.emptyMap()
                : campusMapper.selectBatchIds(campusIds).stream()
                .collect(java.util.stream.Collectors.toMap(EduCampusDO::getId, item -> item));

        for (EduExamDO exam : exams) {
            EduSemesterDO semester = semesters.get(exam.getSemesterId());
            EduAcademicYearDO year = semester == null ? null : years.get(semester.getSchoolYearId());
            EduGradeDO grade = grades.get(exam.getGradeId());
            EduClassDO clazz = classes.get(exam.getClassId());
            Long campusId = clazz != null ? clazz.getCampusId() : grade == null ? null : grade.getCampusId();
            EduCampusDO campus = campusId == null ? null : campuses.get(campusId);
            EduSubjectDO subject = subjects.get(exam.getSubjectId());
            if (semester != null) {
                exam.setSemester(semester.getSemesterNo());
                exam.setAcademicYearId(semester.getSchoolYearId());
            }
            if (year != null) exam.setAcademicYearName(year.getName());
            if (campus != null) exam.setCampusName(campus.getName());
            if (campus != null) exam.setCampusId(campus.getId());
            if (grade != null) exam.setGradeName(grade.getName());
            if (clazz != null) exam.setClassName(clazz.getName());
            if (subject != null) exam.setSubjectName(subject.getName());
            if (exam.getStartDate() != null) exam.setStartTime(exam.getStartDate().atStartOfDay());
            if (exam.getEndDate() != null) exam.setEndTime(exam.getEndDate().atTime(23, 59, 59));
        }
    }

    public EduExamDO enrichExam(EduExamDO exam) {
        if (exam != null) enrichExams(Collections.singletonList(exam));
        return exam;
    }

    public void deleteExam(Long id) {
        EduExamDO item = validateExam(id);
        checkExamTeachingAccess(item);
        examMapper.deleteById(id);
    }

    // ===== 角色教育数据范围 =====

    @Transactional(rollbackFor = Exception.class)
    public void saveRoleDataScope(EduRoleDataScopeSaveReqVO reqVO) {
        dataScopeService.checkSchoolWide();
        roleApi.validRoleList(Collections.singleton(reqVO.getRoleId()));
        List<EduRoleDataScopeDO> entities = new ArrayList<>();
        for (EduRoleDataScopeSaveReqVO.ScopeItem item : reqVO.getScopes()) {
            validateRoleScopeItem(item);
            entities.add(BeanUtils.toBean(item, EduRoleDataScopeDO.class).setRoleId(reqVO.getRoleId()));
        }
        roleDataScopeMapper.deleteByRoleId(reqVO.getRoleId());
        if (CollUtil.isNotEmpty(entities)) roleDataScopeMapper.insertBatch(entities);
    }

    public List<EduRoleDataScopeDO> getRoleDataScope(Long roleId) {
        dataScopeService.checkSchoolWide();
        return roleDataScopeMapper.selectListByRoleId(roleId);
    }

    private void validateRoleScopeItem(EduRoleDataScopeSaveReqVO.ScopeItem item) {
        Integer type = item.getScopeType();
        boolean valid = Arrays.stream(EduDataScopeTypeEnum.values()).anyMatch(value -> value.getType().equals(type));
        if (!valid) throw exception(ROLE_SCOPE_INVALID);
        if (EduDataScopeTypeEnum.CAMPUS.getType().equals(type)) {
            validateCampusRequired(item.getCampusId());
            if (item.getGradeId() != null || item.getClassId() != null || item.getSubjectId() != null) throw exception(ROLE_SCOPE_INVALID);
        }
        if (EduDataScopeTypeEnum.GRADE.getType().equals(type)) {
            validateGradeRequired(item.getGradeId());
            if (item.getCampusId() != null || item.getClassId() != null || item.getSubjectId() != null) throw exception(ROLE_SCOPE_INVALID);
        }
        if (EduDataScopeTypeEnum.CLASS.getType().equals(type)) {
            validateClassRequired(item.getClassId());
            if (item.getCampusId() != null || item.getGradeId() != null || item.getSubjectId() != null) throw exception(ROLE_SCOPE_INVALID);
        }
        if (EduDataScopeTypeEnum.SUBJECT.getType().equals(type)) {
            EduSubjectDO subject = item.getSubjectId() == null ? null : subjectMapper.selectById(item.getSubjectId());
            if (subject == null || !Objects.equals(subject.getSchoolId(), getCurrentSchoolId())) {
                throw exception(ROLE_SCOPE_INVALID);
            }
            if (item.getCampusId() != null || item.getGradeId() != null || item.getClassId() != null) {
                throw exception(ROLE_SCOPE_INVALID);
            }
        }
        if ((EduDataScopeTypeEnum.SCHOOL.getType().equals(type)
                || EduDataScopeTypeEnum.RELATED.getType().equals(type)
                || EduDataScopeTypeEnum.SELF.getType().equals(type))
                && (item.getCampusId() != null || item.getGradeId() != null || item.getClassId() != null
                || item.getSubjectId() != null)) {
            throw exception(ROLE_SCOPE_INVALID);
        }
    }

    private void validateStudentLocation(Long campusId, Long yearId, Long gradeId, Long classId) {
        EduClassDO clazz = validateClass(classId);
        validateAcademicYear(yearId);
        if (!Objects.equals(clazz.getCampusId(), campusId)
                || !Objects.equals(clazz.getGradeId(), gradeId)) throw exception(DATA_SCOPE_DENIED);
    }

    private void validateCampusRequired(Long id) { if (id == null) throw exception(ROLE_SCOPE_INVALID); validateCampus(id); }
    private void validateGradeRequired(Long id) { if (id == null) throw exception(ROLE_SCOPE_INVALID); validateGrade(id); }
    private void validateClassRequired(Long id) { if (id == null) throw exception(ROLE_SCOPE_INVALID); validateClass(id); }

    private void requireCatalog(boolean valid, String field) {
        if (!valid) throw exception(CATALOG_PARAMETER_INVALID, field);
    }

    private EduSchoolDO validateSchool(Long id) {
        EduSchoolDO v = id == null ? null : schoolMapper.selectById(id);
        if (v == null || !Objects.equals(v.getTenantId(), TenantContextHolder.getTenantId())) {
            throw exception(CATALOG_PARAMETER_INVALID, "学校不存在");
        }
        return v;
    }
    private EduSemesterDO validateSemester(Long id) { EduSemesterDO v = id == null ? null : semesterMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(CATALOG_PARAMETER_INVALID, "学期不存在"); return v; }
    private EduCampusDO validateCampus(Long id) { EduCampusDO v = id == null ? null : campusMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(CAMPUS_NOT_EXISTS); return v; }
    private EduAcademicYearDO validateAcademicYear(Long id) { EduAcademicYearDO v = id == null ? null : academicYearMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(ACADEMIC_YEAR_NOT_EXISTS); return v; }
    private EduGradeDO validateGrade(Long id) { EduGradeDO v = id == null ? null : gradeMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(GRADE_NOT_EXISTS); return v; }
    private EduClassDO validateClass(Long id) { EduClassDO v = id == null ? null : classMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(CLASS_NOT_EXISTS); return v; }
    private EduSubjectDO validateSubject(Long id) { EduSubjectDO v = id == null ? null : subjectMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(SUBJECT_NOT_EXISTS); return v; }
    private EduTeacherDO validateTeacher(Long id) { EduTeacherDO v = id == null ? null : teacherMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(TEACHER_NOT_EXISTS); return enrichTeacher(v); }
    private EduStudentDO validateStudent(Long id) { EduStudentDO v = id == null ? null : studentMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(STUDENT_NOT_EXISTS); return v; }
    private EduGuardianDO validateGuardian(Long id) { EduGuardianDO v = id == null ? null : guardianMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(GUARDIAN_NOT_EXISTS); return v; }
    private EduTeachingAssignmentDO validateAssignment(Long id) { EduTeachingAssignmentDO v = id == null ? null : assignmentMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(ASSIGNMENT_NOT_EXISTS); return enrichAssignment(v); }
    private EduCourseScheduleDO validateCourseSchedule(Long id) {
        EduCourseScheduleDO value = id == null ? null : courseScheduleMapper.selectById(id);
        if (value == null || !isCurrentSchool(value.getSchoolId())) throw exception(SCHEDULE_NOT_EXISTS);
        EduTimetableDO timetable = timetableMapper.selectById(value.getTimetableId());
        EduSemesterDO semester = timetable == null ? null : semesterMapper.selectById(timetable.getSemesterId());
        return enrichCourseSchedule(value, timetable, semester);
    }
    private EduExamDO validateExam(Long id) { EduExamDO v = id == null ? null : examMapper.selectById(id); if (v == null || !isCurrentSchool(v.getSchoolId())) throw exception(EXAM_NOT_EXISTS); return enrichExam(v); }

    public Long getCurrentSchoolId() {
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null) {
            EduSchoolDO school = schoolMapper.selectCurrentSchool();
            if (school == null) throw exception(SCHOOL_NOT_CONFIGURED);
            return school.getId();
        }
        try {
            return schoolIdCache.get(tenantId);
        } catch (Exception ex) {
            EduSchoolDO school = schoolMapper.selectCurrentSchool();
            if (school == null) throw exception(SCHOOL_NOT_CONFIGURED);
            return school.getId();
        }
    }

    private Long loadCurrentSchoolId(Long tenantId) {
        EduSchoolDO school = schoolMapper.selectCurrentSchool();
        if (school == null || !Objects.equals(school.getTenantId(), tenantId)) {
            throw exception(SCHOOL_NOT_CONFIGURED);
        }
        return school.getId();
    }

    private EduPageReqVO currentSchool(EduPageReqVO reqVO) {
        reqVO.setSchoolId(getCurrentSchoolId());
        return reqVO;
    }

    private boolean isCurrentSchool(Long schoolId) {
        return Objects.equals(schoolId, getCurrentSchoolId());
    }

    private EduTeachingAssignmentDO enrichAssignment(EduTeachingAssignmentDO item) {
        EduClassDO clazz = classMapper.selectById(item.getClassId());
        EduTeacherDO teacher = teacherMapper.selectById(item.getTeacherId());
        if (clazz != null) {
            item.setCampusId(clazz.getCampusId());
            item.setGradeId(clazz.getGradeId());
            item.setClassName(clazz.getName());
            EduGradeDO grade = gradeMapper.selectById(clazz.getGradeId());
            item.setGradeName(grade == null ? null : grade.getName());
        }
        if (teacher != null) {
            item.setTeacherUserId(teacher.getUserId());
            item.setTeacherName(teacher.getName());
        }
        EduSubjectDO subject = item.getSubjectId() == null ? null : subjectMapper.selectById(item.getSubjectId());
        item.setSubjectName(subject == null ? null : subject.getName());
        item.setAcademicYearId(null).setSemester(null)
                .setTermBindingStatus(item.getSemesterId() == null ? "UNBOUND" : "INVALID");
        EduSemesterDO semester = item.getSemesterId() == null ? null : semesterMapper.selectById(item.getSemesterId());
        EduAcademicYearDO year = semester == null ? null : academicYearMapper.selectById(semester.getSchoolYearId());
        if (isUsableAssignmentTerm(semester, year, item.getSchoolId())) {
            item.setAcademicYearId(semester.getSchoolYearId()).setSemester(semester.getSemesterNo())
                    .setTermBindingStatus("BOUND");
        }
        return item;
    }

    private boolean isUsableAssignmentTerm(EduSemesterDO term, EduAcademicYearDO year, Long schoolId) {
        return term != null && year != null && term.getId() != null && schoolId != null
                && Objects.equals(term.getSchoolId(), schoolId) && Objects.equals(year.getSchoolId(), schoolId)
                && Objects.equals(term.getSchoolYearId(), year.getId())
                && Objects.equals(term.getStatus(), 0) && Objects.equals(year.getStatus(), 0)
                && (Objects.equals(term.getSemesterNo(), 1) || Objects.equals(term.getSemesterNo(), 2))
                && year.getStartDate() != null && year.getEndDate() != null
                && !year.getStartDate().isAfter(year.getEndDate())
                && term.getStartDate() != null && term.getEndDate() != null
                && !term.getStartDate().isAfter(term.getEndDate())
                && !term.getStartDate().isBefore(year.getStartDate())
                && !term.getEndDate().isAfter(year.getEndDate());
    }

    private EduTeacherDO enrichTeacher(EduTeacherDO teacher) {
        if (teacher.getEmployeeId() == null && teacher.getUserId() != null) {
            HrmEmployeeDO employee = employeeService.getEmployeeByUserId(teacher.getUserId());
            if (employee != null) teacher.setEmployeeId(employee.getId());
        }
        return teacher;
    }

    private EduSemesterDO requireSemester(Long schoolYearId, Integer semesterNo) {
        EduSemesterDO semester = semesterNo == null
                ? semesterMapper.selectCurrentBySchoolYear(schoolYearId)
                : semesterMapper.selectBySchoolYearAndNo(schoolYearId, semesterNo);
        if (semester == null) throw exception(SEMESTER_NOT_EXISTS);
        return semester;
    }

    private void syncSemesters(EduAcademicYearDO year) {
        java.time.LocalDate firstEnd = year.getStartDate().plusMonths(5).minusDays(1);
        if (firstEnd.isAfter(year.getEndDate())) firstEnd = year.getEndDate();
        upsertSemester(year, 1, "第一学期", year.getStartDate(), firstEnd,
                Boolean.TRUE.equals(year.getCurrentFlag()));
        java.time.LocalDate secondStart = firstEnd.plusDays(1);
        if (!secondStart.isAfter(year.getEndDate())) {
            upsertSemester(year, 2, "第二学期", secondStart, year.getEndDate(), false);
        }
    }

    private void upsertSemester(EduAcademicYearDO year, int no, String name,
            java.time.LocalDate start, java.time.LocalDate end, boolean current) {
        EduSemesterDO semester = semesterMapper.selectBySchoolYearAndNo(year.getId(), no);
        if (semester == null) semester = new EduSemesterDO();
        semester.setSchoolId(year.getSchoolId());
        semester.setSchoolYearId(year.getId());
        semester.setSemesterName(year.getName() + name);
        semester.setSemesterNo(no);
        semester.setStartDate(start);
        semester.setEndDate(end);
        semester.setCurrentFlag(current);
        semester.setStatus(year.getStatus());
        if (semester.getId() == null) semesterMapper.insert(semester); else semesterMapper.updateById(semester);
    }

    private EduCourseScheduleDO enrichCourseSchedule(EduCourseScheduleDO item, EduTimetableDO timetable,
            EduSemesterDO semester) {
        if (timetable != null) {
            item.setGradeId(timetable.getGradeId());
            item.setClassId(timetable.getClassId());
            EduClassDO clazz = classMapper.selectById(timetable.getClassId());
            if (clazz != null) item.setCampusId(clazz.getCampusId());
        }
        if (semester != null) {
            item.setAcademicYearId(semester.getSchoolYearId());
            item.setSemester(semester.getSemesterNo());
        }
        EduTeacherDO teacher = teacherMapper.selectById(item.getTeacherId());
        if (teacher != null) item.setTeacherUserId(teacher.getUserId());
        item.setStartWeek(1);
        item.setEndWeek(60);
        item.setWeekType(0);
        return item;
    }
}
