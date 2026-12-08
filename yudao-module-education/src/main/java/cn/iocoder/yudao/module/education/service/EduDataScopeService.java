package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.util.cache.CacheUtils;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.enums.EduDataScopeTypeEnum;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.SCHOOL_SCOPE_REQUIRED;

/** 合并明确管理授权、本人任教及门户关系；三种来源不能反向扩展彼此。 */
@Service
public class EduDataScopeService {

    private static final String[] SCHOOL_ADMIN_ROLES = {"super_admin", "tenant_admin", "edu_school_admin"};
    private static final Duration SCOPE_CACHE_TTL = Duration.ofSeconds(30);

    /**
     * 同一账号的数据范围在短时间内复用。
     * 数据范围解析包含角色、管理范围、任课关系和学生关系等多轮查询，
     * 每个请求都重新执行会让教育接口产生固定秒级延迟。
     */
    private final LoadingCache<ScopeCacheKey, EduDataScope> scopeCache =
            CacheUtils.buildCache(SCOPE_CACHE_TTL, CacheLoader.from(this::loadScope));

    @Resource private PermissionApi permissionApi;
    @Resource private EduRoleDataScopeMapper roleDataScopeMapper;
    @Resource private EduSchoolMapper schoolMapper;
    @Resource private EduCampusMapper campusMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduTeachingAssignmentMapper assignmentMapper;
    @Resource private EduTeachingGrantResolver teachingGrantResolver;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduStudentGuardianMapper studentGuardianMapper;

    public EduDataScope resolveCurrent() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        return userId == null ? new EduDataScope() : resolve(userId);
    }

    public EduDataScope resolve(Long userId) {
        Long tenantId = TenantContextHolder.getTenantId();
        if (userId == null || tenantId == null) return new EduDataScope();
        try {
            return scopeCache.get(new ScopeCacheKey(tenantId, userId));
        } catch (Exception ex) {
            // 缓存异常不能改变原有权限语义，回退到逐次解析。
            return DataPermissionUtils.executeIgnore(() -> doResolve(userId));
        }
    }

    private EduDataScope loadScope(ScopeCacheKey key) {
        return DataPermissionUtils.executeIgnore(() -> doResolve(key.userId()));
    }

    private record ScopeCacheKey(Long tenantId, Long userId) {}

    private EduDataScope doResolve(Long userId) {
        EduDataScope result = new EduDataScope().setUserId(userId);
        Long tenantId = TenantContextHolder.getTenantId();
        if (userId == null || tenantId == null) return result;
        EduSchoolDO school = schoolMapper.selectCurrentSchool();
        if (school == null || school.getId() == null || Boolean.TRUE.equals(school.getDeleted())
                || !Objects.equals(school.getTenantId(), tenantId)) return result;
        result.setTenantId(tenantId).setSchoolId(school.getId());
        // 精确门户绑定优先于任何 STAFF 角色；禁用档案也不能被混合管理角色绕过。
        EduStudentDO selfStudent = studentMapper.selectByUserId(userId);
        EduGuardianDO selfGuardian = guardianMapper.selectByUserId(userId);
        boolean portalBound = selfStudent != null && Objects.equals(selfStudent.getUserId(), userId)
                || selfGuardian != null && Objects.equals(selfGuardian.getUserId(), userId);
        if (portalBound) {
            addPortalRelations(result, userId, selfStudent, selfGuardian);
            return result;
        }
        if (permissionApi.hasAnyRoles(userId, SCHOOL_ADMIN_ROLES)) {
            return result.setAllSchool(true).setContentManagementAllowed(true);
        }
        Set<Long> roleIds = permissionApi.getRoleIdsByUserId(userId);
        List<EduRoleDataScopeDO> roleScopes = CollUtil.isEmpty(roleIds)
                ? Collections.emptyList() : roleDataScopeMapper.selectListByRoleIds(roleIds);
        boolean relatedScope = CollUtil.isEmpty(roleScopes);
        boolean selfScope = relatedScope;
        for (EduRoleDataScopeDO item : safeList(roleScopes)) {
            EduDataScopeTypeEnum type = roleScopeType(item, roleIds, result);
            if (type == null) continue;
            switch (type) {
                case SCHOOL -> { return result.setAllSchool(true).setContentManagementAllowed(true); }
                case RELATED -> { relatedScope = true; selfScope = true; }
                case SELF -> selfScope = true;
                case CAMPUS -> {
                    EduCampusDO campus = campusMapper.selectById(item.getCampusId());
                    if (validCampus(campus, item.getCampusId(), result)) {
                        result.getManagedCampusIds().add(campus.getId());
                        result.getCampusIds().add(campus.getId());
                    }
                }
                case GRADE -> {
                    EduGradeDO grade = gradeMapper.selectById(item.getGradeId());
                    if (validGrade(grade, item.getGradeId(), result)) addManagedGrade(result, grade);
                }
                case CLASS -> {
                    EduClassDO clazz = classMapper.selectById(item.getClassId());
                    if (clazz != null && Objects.equals(clazz.getId(), item.getClassId())) addManagedClass(result, clazz);
                }
                case SUBJECT -> {
                    EduSubjectDO subject = subjectMapper.selectById(item.getSubjectId());
                    if (subject != null && Objects.equals(subject.getId(), item.getSubjectId())
                            && sameScope(subject, subject.getSchoolId(), result) && Objects.equals(subject.getStatus(), 0)) {
                        result.getManagedSubjectIds().add(subject.getId());
                    }
                }
            }
        }
        expandManagedLocations(result);
        result.setBroadTeachingContent(!result.getManagedCampusIds().isEmpty()
                || !result.getManagedGradeIds().isEmpty() || !result.getManagedClassIds().isEmpty());

        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        boolean enabledTeacher = teacher != null && teacher.getId() != null
                && Objects.equals(teacher.getUserId(), userId) && Objects.equals(teacher.getStatus(), 0)
                && sameScope(teacher, teacher.getSchoolId(), result);
        if (enabledTeacher) {
            result.setContentManagementAllowed(true);
            if (selfScope || relatedScope) {
                // 本人 ID 保留用于档案及未绑定学期任课的修复读取，不代表教学数据授权。
                result.getTeacherIds().add(teacher.getId());
                if (teacher.getCampusId() != null
                        && validCampus(campusMapper.selectById(teacher.getCampusId()), teacher.getCampusId(), result)) {
                    result.getReferenceCampusIds().add(teacher.getCampusId());
                }
            }
            if (relatedScope) {
                for (EduClassDO clazz : safeList(classMapper.selectListByHeadTeacherId(teacher.getId()))) {
                    if (clazz != null && Objects.equals(clazz.getHeadTeacherId(), teacher.getId())) addRelatedClass(result, clazz);
                }
                LocalDate date = LocalDate.now();
                for (EduTeachingAssignmentDO assignment : safeList(assignmentMapper.selectActiveListByTeacherId(teacher.getId()))) {
                    teachingGrantResolver.resolve(assignment, teacher.getId(), result.getSchoolId(), result.getTenantId(), date)
                            .ifPresent(grant -> addOwnTeachingGrant(result, grant));
                }
            }
        }

        // 其他任课教师只供人员展示，不能成为当前账号自己的 teacherId 或教学 pairs。
        if (!result.getManagedClassIds().isEmpty()) {
            for (EduTeachingAssignmentDO assignment : safeList(assignmentMapper.selectListByClassIds(result.getManagedClassIds()))) {
                if (assignment == null || !sameScope(assignment, assignment.getSchoolId(), result)
                        || !result.getManagedClassIds().contains(assignment.getClassId()) || assignment.getTeacherId() == null) continue;
                EduTeacherDO referenced = teacherMapper.selectById(assignment.getTeacherId());
                if (referenced != null && Objects.equals(referenced.getId(), assignment.getTeacherId())
                        && sameScope(referenced, referenced.getSchoolId(), result)) result.getReferenceTeacherIds().add(referenced.getId());
            }
        }
        addStudents(result, EduStudentDO::getCampusId, result.getManagedCampusIds(), true);
        addStudents(result, EduStudentDO::getGradeId, result.getManagedGradeIds(), true);
        addStudents(result, EduStudentDO::getClassId, result.getManagedClassIds(), true);
        Set<Long> relatedClasses = new HashSet<>(result.getClassIds());
        relatedClasses.removeAll(result.getManagedClassIds());
        addStudents(result, EduStudentDO::getClassId, relatedClasses, false);
        if (!result.getStudentIds().isEmpty()) {
            for (EduStudentGuardianDO relation : safeList(studentGuardianMapper.selectListByStudentIds(result.getStudentIds()))) {
                if (!activeRelation(relation, result) || !result.getStudentIds().contains(relation.getStudentId())) continue;
                EduGuardianDO guardian = guardianMapper.selectById(relation.getGuardianId());
                if (guardian != null && Objects.equals(guardian.getId(), relation.getGuardianId())
                        && sameScope(guardian, guardian.getSchoolId(), result)) result.getGuardianIds().add(guardian.getId());
            }
        }
        if (result.isBroadTeachingContent() || !result.getManagedSubjectIds().isEmpty()) result.setContentManagementAllowed(true);
        return result;
    }

    /** 不相信历史脏配置；RELATED/SELF 的多余位置字段不能被解释成管理授权。 */
    private EduDataScopeTypeEnum roleScopeType(EduRoleDataScopeDO item, Set<Long> roleIds, EduDataScope result) {
        if (item == null || item.getScopeType() == null || Boolean.TRUE.equals(item.getDeleted())
                || !Objects.equals(item.getTenantId(), result.getTenantId())
                || roleIds == null || !roleIds.contains(item.getRoleId())) return null;
        EduDataScopeTypeEnum type = Arrays.stream(EduDataScopeTypeEnum.values())
                .filter(value -> value.getType().equals(item.getScopeType())).findFirst().orElse(null);
        if (type == null) return null;
        int count = (item.getCampusId() == null ? 0 : 1) + (item.getGradeId() == null ? 0 : 1)
                + (item.getClassId() == null ? 0 : 1) + (item.getSubjectId() == null ? 0 : 1);
        boolean valid = switch (type) {
            case SCHOOL, RELATED, SELF -> count == 0;
            case CAMPUS -> count == 1 && item.getCampusId() != null;
            case GRADE -> count == 1 && item.getGradeId() != null;
            case CLASS -> count == 1 && item.getClassId() != null;
            case SUBJECT -> count == 1 && item.getSubjectId() != null;
        };
        return valid ? type : null;
    }

    private void expandManagedLocations(EduDataScope result) {
        if (!result.getManagedCampusIds().isEmpty()) {
            for (EduGradeDO grade : safeList(gradeMapper.selectList(EduGradeDO::getCampusId, result.getManagedCampusIds()))) {
                if (grade != null && result.getManagedCampusIds().contains(grade.getCampusId())
                        && validGrade(grade, grade.getId(), result)) addManagedGrade(result, grade);
            }
            for (EduClassDO clazz : safeList(classMapper.selectList(EduClassDO::getCampusId, result.getManagedCampusIds()))) {
                if (clazz != null && result.getManagedCampusIds().contains(clazz.getCampusId())) addManagedClass(result, clazz);
            }
        }
        if (!result.getManagedGradeIds().isEmpty()) {
            for (EduClassDO clazz : safeList(classMapper.selectList(EduClassDO::getGradeId, result.getManagedGradeIds()))) {
                if (clazz != null && result.getManagedGradeIds().contains(clazz.getGradeId())) addManagedClass(result, clazz);
            }
        }
    }

    private void addManagedGrade(EduDataScope result, EduGradeDO grade) {
        result.getManagedGradeIds().add(grade.getId());
        result.getGradeIds().add(grade.getId());
        result.getReferenceCampusIds().add(grade.getCampusId());
    }

    private void addManagedClass(EduDataScope result, EduClassDO clazz) {
        EduDataScope.ManagedClassLocation location = validLocation(clazz, result);
        if (location == null) return;
        result.getManagedClassIds().add(clazz.getId());
        result.getManagedClassLocations().add(location);
        addRelatedClassLocation(result, location);
    }

    private void addRelatedClass(EduDataScope result, EduClassDO clazz) {
        EduDataScope.ManagedClassLocation location = validLocation(clazz, result);
        if (location != null) addRelatedClassLocation(result, location);
    }

    private void addRelatedClassLocation(EduDataScope result, EduDataScope.ManagedClassLocation location) {
        result.getClassIds().add(location.classId());
        result.getReferenceGradeIds().add(location.gradeId());
        result.getReferenceCampusIds().add(location.campusId());
    }

    private EduDataScope.ManagedClassLocation validLocation(EduClassDO clazz, EduDataScope result) {
        if (clazz == null || clazz.getId() == null || !Objects.equals(clazz.getStatus(), 0)
                || !sameScope(clazz, clazz.getSchoolId(), result) || clazz.getGradeId() == null || clazz.getCampusId() == null) return null;
        EduGradeDO grade = gradeMapper.selectById(clazz.getGradeId());
        if (!validGrade(grade, clazz.getGradeId(), result) || !Objects.equals(grade.getCampusId(), clazz.getCampusId())) return null;
        return new EduDataScope.ManagedClassLocation(clazz.getCampusId(), clazz.getGradeId(), clazz.getId());
    }

    private boolean validGrade(EduGradeDO grade, Long id, EduDataScope result) {
        return grade != null && id != null && Objects.equals(grade.getId(), id) && Objects.equals(grade.getStatus(), 0)
                && sameScope(grade, grade.getSchoolId(), result) && grade.getCampusId() != null
                && validCampus(campusMapper.selectById(grade.getCampusId()), grade.getCampusId(), result);
    }

    private boolean validCampus(EduCampusDO campus, Long id, EduDataScope result) {
        return campus != null && id != null && Objects.equals(campus.getId(), id) && Objects.equals(campus.getStatus(), 0)
                && sameScope(campus, campus.getSchoolId(), result);
    }

    private void addOwnTeachingGrant(EduDataScope result, EduDataScope.TeachingExamGrant grant) {
        result.getTeachingExamGrants().add(grant);
        result.getClassIds().add(grant.classId());
        result.getSubjectIds().add(grant.subjectId());
        result.getReferenceGradeIds().add(grant.gradeId());
        result.getReferenceCampusIds().add(grant.campusId());
        result.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(grant.subjectId(), grant.gradeId()));
        result.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(grant.subjectId(), grant.classId()));
    }

    private void addSelfStudent(EduDataScope result, EduStudentDO student) {
        if (student.getId() == null) return;
        result.getStudentIds().add(student.getId());
        result.getSelfStudentIds().add(student.getId());
        if (student.getCampusId() != null) result.getReferenceCampusIds().add(student.getCampusId());
        if (student.getGradeId() != null) result.getReferenceGradeIds().add(student.getGradeId());
        if (student.getClassId() != null) result.getReferenceClassIds().add(student.getClassId());
    }

    private void addPortalRelations(EduDataScope result, Long userId, EduStudentDO selfStudent, EduGuardianDO selfGuardian) {
        if (selfStudent != null && Objects.equals(selfStudent.getUserId(), userId)
                && sameScope(selfStudent, selfStudent.getSchoolId(), result)) addSelfStudent(result, selfStudent);
        if (selfGuardian == null || selfGuardian.getId() == null || !Objects.equals(selfGuardian.getUserId(), userId)
                || !sameScope(selfGuardian, selfGuardian.getSchoolId(), result)) return;
        result.getGuardianIds().add(selfGuardian.getId());
        for (EduStudentGuardianDO relation : safeList(studentGuardianMapper.selectListByGuardianId(selfGuardian.getId()))) {
            if (!activeRelation(relation, result) || !Objects.equals(relation.getGuardianId(), selfGuardian.getId())) continue;
            EduStudentDO child = studentMapper.selectById(relation.getStudentId());
            if (child != null && Objects.equals(child.getId(), relation.getStudentId())
                    && sameScope(child, child.getSchoolId(), result)) addSelfStudent(result, child);
        }
    }

    private <T> void addStudents(EduDataScope scope,
            com.baomidou.mybatisplus.core.toolkit.support.SFunction<EduStudentDO, T> column, Set<T> values, boolean managed) {
        if (values.isEmpty()) return;
        for (EduStudentDO student : safeList(studentMapper.selectList(column, values))) {
            if (student == null || student.getId() == null || !sameScope(student, student.getSchoolId(), scope)
                    || !values.contains(column.apply(student))) continue;
            scope.getStudentIds().add(student.getId());
            if (managed) scope.getManagedStudentIds().add(student.getId());
        }
    }

    private boolean activeRelation(EduStudentGuardianDO relation, EduDataScope result) {
        return relation != null && Objects.equals(relation.getBindStatus(), 1) && relation.getStudentId() != null
                && relation.getGuardianId() != null && sameScope(relation, relation.getSchoolId(), result);
    }

    private boolean sameScope(TenantBaseDO value, Long schoolId, EduDataScope result) {
        return value != null && !Boolean.TRUE.equals(value.getDeleted()) && schoolId != null
                && result.getSchoolId() != null && result.getTenantId() != null
                && Objects.equals(schoolId, result.getSchoolId()) && Objects.equals(value.getTenantId(), result.getTenantId());
    }

    private static <T> List<T> safeList(List<T> value) {
        return value == null ? Collections.emptyList() : value;
    }

    public void checkLocation(Long campusId, Long gradeId, Long classId) {
        if (!resolveCurrent().permits(campusId, gradeId, classId)) throw exception(DATA_SCOPE_DENIED);
    }

    public void checkSchoolWide() {
        if (!resolveCurrent().isAllSchool()) throw exception(SCHOOL_SCOPE_REQUIRED);
    }

    public void checkTeachingContent(Long subjectId, Long gradeId) {
        EduDataScope scope = resolveCurrent();
        if (!scope.isContentManagementAllowed() || !scope.permitsTeachingContent(subjectId, gradeId)) throw exception(DATA_SCOPE_DENIED);
    }

    public void checkContentManagementAccess() {
        if (!resolveCurrent().isContentManagementAllowed()) throw exception(DATA_SCOPE_DENIED);
    }
}
