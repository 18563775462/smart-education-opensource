package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.EduAcademicYearDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGradeDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeacherDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduAcademicYearMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduGradeMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTeacherMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTeachingAssignmentMapper;
import cn.iocoder.yudao.module.education.util.EduGradeLevelUtils;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Agent 任教上下文解析。
 *
 * <p>只读取当前登录账号自己的有效任课关系与班主任关系，用于让 Agent 自动带入
 * 学科/年级/班级，不作为任何数据权限的替代；业务工具仍按各自权限逐项校验。</p>
 *
 * <p>跟班制：班级的年级不写死为建档时的年级，而是按当前学年与年级入学年份推算。
 * 例如 2026 级七年级班在 2027—2028 学年自动解析为八年级，无需修改班级记录。</p>
 */
@Service
public class EducationAgentTeachingContextService {

    public static final String ROLE_HEAD_TEACHER = "HEAD_TEACHER";
    public static final String ROLE_SUBJECT_TEACHER = "SUBJECT_TEACHER";

    private static final int MAX_CONTEXTS = 12;

    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduTeachingAssignmentMapper assignmentMapper;
    @Resource private EduAcademicYearMapper academicYearMapper;

    /**
     * 当前账号的任教上下文。没有教师档案、档案停用或没有有效任课/班主任关系时返回空列表。
     */
    public List<TeachingContext> resolveCurrent(Long userId) {
        if (userId == null) {
            return List.of();
        }
        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        if (teacher == null || !enabled(teacher.getStatus()) || teacher.getId() == null) {
            return List.of();
        }
        Long schoolId = teacher.getSchoolId();
        if (schoolId == null) {
            return List.of();
        }

        LocalDate today = LocalDate.now();
        List<EduClassDO> headClasses = safeList(classMapper.selectListByHeadTeacherId(teacher.getId()));
        List<EduTeachingAssignmentDO> assignments = safeList(
                assignmentMapper.selectActiveListByTeacherId(teacher.getId(), today));

        Set<Long> classIds = new LinkedHashSet<>();
        headClasses.forEach(item -> addIfNotNull(classIds, item.getId()));
        assignments.forEach(item -> addIfNotNull(classIds, item.getClassId()));
        if (classIds.isEmpty()) {
            return List.of();
        }

        Map<Long, EduClassDO> classes = loadClasses(classIds, schoolId);
        Set<Long> gradeIds = classes.values().stream()
                .map(EduClassDO::getGradeId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, EduGradeDO> grades = loadGrades(gradeIds, schoolId);
        Set<Long> subjectIds = assignments.stream()
                .map(EduTeachingAssignmentDO::getSubjectId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, EduSubjectDO> subjects = loadSubjects(subjectIds, schoolId);
        List<EduGradeDO> allGrades = loadAllGrades(schoolId);
        EduAcademicYearDO currentYear = resolveCurrentYear(schoolId, today);

        Map<String, TeachingContext> contexts = new LinkedHashMap<>();
        // 班主任上下文优先：用户说“我班/本班”时默认落到班主任班级。
        for (EduClassDO clazz : headClasses) {
            EduClassDO validClass = classes.get(clazz.getId());
            if (validClass == null) {
                continue;
            }
            EduGradeDO grade = currentGrade(validClass, grades.get(validClass.getGradeId()), currentYear, allGrades);
            putContext(contexts, new TeachingContext(null, null, gradeId(grade), name(grade),
                    validClass.getId(), validClass.getName(), ROLE_HEAD_TEACHER));
        }
        for (EduTeachingAssignmentDO assignment : assignments) {
            if (assignment.getClassId() == null || assignment.getSubjectId() == null) {
                continue;
            }
            EduClassDO clazz = classes.get(assignment.getClassId());
            EduSubjectDO subject = subjects.get(assignment.getSubjectId());
            if (clazz == null || subject == null) {
                continue;
            }
            EduGradeDO grade = currentGrade(clazz, grades.get(clazz.getGradeId()), currentYear, allGrades);
            putContext(contexts, new TeachingContext(subject.getId(), subject.getName(), gradeId(grade),
                    name(grade), clazz.getId(), clazz.getName(), ROLE_SUBJECT_TEACHER));
        }
        return contexts.values().stream().limit(MAX_CONTEXTS).toList();
    }

    private EduGradeDO currentGrade(EduClassDO clazz, EduGradeDO storedGrade,
                                    EduAcademicYearDO currentYear, List<EduGradeDO> allGrades) {
        if (clazz == null || storedGrade == null || currentYear == null
                || currentYear.getStartDate() == null) {
            return storedGrade;
        }
        // 优先使用班级自己的入学年份；旧数据没有时回退到当前年级的入学年份。
        // 升年级后班级 grade_id 会变化，但 entry_year 不变，因此不会二次升级。
        Integer cohortYear = clazz.getEntryYear();
        if (cohortYear == null || cohortYear <= 0) {
            cohortYear = storedGrade.getEntryYear();
        }
        if (cohortYear == null || cohortYear <= 0) {
            return storedGrade;
        }
        List<EduGradeDO> cohort = EduGradeLevelUtils.sortByLevel(allGrades.stream()
                .filter(item -> Objects.equals(item.getCampusId(), clazz.getCampusId()))
                .filter(item -> Objects.equals(item.getStage(), storedGrade.getStage()))
                .toList());
        if (cohort.isEmpty()) {
            return storedGrade;
        }
        int targetIndex = currentYear.getStartDate().getYear() - cohortYear;
        if (targetIndex < 0 || targetIndex >= cohort.size()) {
            return storedGrade;
        }
        return cohort.get(targetIndex);
    }

    private EduAcademicYearDO resolveCurrentYear(Long schoolId, LocalDate today) {
        List<EduAcademicYearDO> years = safeList(DataPermissionUtils.executeIgnore(() -> academicYearMapper.selectList()))
                .stream()
                .filter(item -> Objects.equals(item.getSchoolId(), schoolId) && enabled(item.getStatus()))
                .filter(item -> item.getStartDate() != null && item.getEndDate() != null)
                .toList();
        return years.stream()
                .filter(item -> !today.isBefore(item.getStartDate()) && !today.isAfter(item.getEndDate()))
                .max(Comparator.comparing(EduAcademicYearDO::getStartDate))
                .orElseGet(() -> years.stream()
                        .filter(item -> Boolean.TRUE.equals(item.getCurrentFlag()))
                        .max(Comparator.comparing(EduAcademicYearDO::getStartDate))
                        .orElseGet(() -> years.stream()
                                .max(Comparator.comparing(EduAcademicYearDO::getStartDate))
                                .orElse(null)));
    }

    private Map<Long, EduClassDO> loadClasses(Set<Long> ids, Long schoolId) {
        return DataPermissionUtils.executeIgnore(() -> classMapper.selectBatchIds(ids)).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), schoolId) && enabled(item.getStatus()))
                .collect(Collectors.toMap(EduClassDO::getId, Function.identity(), (left, right) -> left));
    }

    private Map<Long, EduGradeDO> loadGrades(Set<Long> ids, Long schoolId) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return DataPermissionUtils.executeIgnore(() -> gradeMapper.selectBatchIds(ids)).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), schoolId) && enabled(item.getStatus()))
                .collect(Collectors.toMap(EduGradeDO::getId, Function.identity(), (left, right) -> left));
    }

    private Map<Long, EduSubjectDO> loadSubjects(Set<Long> ids, Long schoolId) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return DataPermissionUtils.executeIgnore(() -> subjectMapper.selectBatchIds(ids)).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), schoolId) && enabled(item.getStatus()))
                .collect(Collectors.toMap(EduSubjectDO::getId, Function.identity(), (left, right) -> left));
    }

    private List<EduGradeDO> loadAllGrades(Long schoolId) {
        return DataPermissionUtils.executeIgnore(() -> gradeMapper.selectList()).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), schoolId) && enabled(item.getStatus()))
                .toList();
    }

    private static void putContext(Map<String, TeachingContext> contexts, TeachingContext context) {
        if (context.classId() == null) {
            return;
        }
        String key = context.classId() + ":" + context.subjectId() + ":" + context.roleType();
        contexts.putIfAbsent(key, context);
    }

    private static void addIfNotNull(Set<Long> values, Long value) {
        if (value != null) {
            values.add(value);
        }
    }

    private static boolean enabled(Integer status) {
        return Objects.equals(status, 0);
    }

    private static Long gradeId(EduGradeDO grade) {
        return grade == null ? null : grade.getId();
    }

    private static String name(EduGradeDO grade) {
        return grade == null ? null : grade.getName();
    }

    private static <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    public record TeachingContext(Long subjectId, String subjectName, Long gradeId, String gradeName,
                                  Long classId, String className, String roleType) { }
}
