package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/** 移动端身份解析。所有门户接口都必须从登录账号反查业务档案，禁止信任客户端身份参数。 */
@Service
public class EduMobileIdentityService {
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduStudentGuardianMapper studentGuardianMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduTeachingAssignmentMapper assignmentMapper;

    public Long currentUserId() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (userId == null) throw exception(MOBILE_IDENTITY_REQUIRED);
        return userId;
    }

    public void requireMobileIdentity() {
        Long userId = currentUserId();
        if (studentMapper.selectByUserId(userId) == null
                && guardianMapper.selectByUserId(userId) == null
                && teacherMapper.selectByUserId(userId) == null) {
            throw exception(MOBILE_IDENTITY_REQUIRED);
        }
    }

    /**
     * 返回移动门户自身的业务身份。不能复用 AI 模块的 identity 接口，
     * 否则 AI 功能被关闭、模型不可用时会阻塞移动端的普通登录。
     */
    public Map<String, Object> getMobileIdentity() {
        Long userId = currentUserId();
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student != null && Objects.equals(student.getStatus(), 0)) {
            return Map.of("audience", "STUDENT", "studentId", student.getId());
        }
        EduGuardianDO guardian = guardianMapper.selectByUserId(userId);
        if (guardian != null && Objects.equals(guardian.getStatus(), 0)) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("audience", "PARENT");
            result.put("guardianId", guardian.getId());
            result.put("childStudentIds", getGuardianChildren().stream().map(EduStudentDO::getId).toList());
            return result;
        }
        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        if (teacher != null && Objects.equals(teacher.getStatus(), 0)) {
            return Map.of("audience", "TEACHER", "teacherId", teacher.getId());
        }
        throw exception(MOBILE_IDENTITY_REQUIRED);
    }

    public EduStudentDO requireStudent() {
        EduStudentDO value = studentMapper.selectByUserId(currentUserId());
        if (value == null || !Objects.equals(value.getStatus(), 0)) throw exception(MOBILE_IDENTITY_REQUIRED);
        return value;
    }

    public EduGuardianDO requireGuardian() {
        EduGuardianDO value = guardianMapper.selectByUserId(currentUserId());
        if (value == null || !Objects.equals(value.getStatus(), 0)) throw exception(MOBILE_IDENTITY_REQUIRED);
        return value;
    }

    public EduTeacherDO requireTeacher() {
        EduTeacherDO value = teacherMapper.selectByUserId(currentUserId());
        if (value == null || !Objects.equals(value.getStatus(), 0)) throw exception(MOBILE_IDENTITY_REQUIRED);
        return value;
    }

    public List<EduStudentDO> getGuardianChildren() {
        EduGuardianDO guardian = requireGuardian();
        List<Long> ids = studentGuardianMapper.selectListByGuardianId(guardian.getId()).stream()
                .filter(item -> item.getBindStatus() == null || Objects.equals(item.getBindStatus(), 1))
                .map(EduStudentGuardianDO::getStudentId).distinct().toList();
        return ids.isEmpty() ? List.of() : studentMapper.selectBatchIds(ids).stream()
                .filter(item -> Objects.equals(item.getSchoolId(), guardian.getSchoolId()))
                .filter(item -> Objects.equals(item.getStatus(), 0)).toList();
    }

    public EduStudentDO requireGuardianChild(Long studentId) {
        return getGuardianChildren().stream().filter(item -> Objects.equals(item.getId(), studentId)).findFirst()
                .orElseThrow(() -> exception(DATA_SCOPE_DENIED));
    }

    public List<EduTeachingAssignmentDO> getActiveTeacherAssignments() {
        EduTeacherDO teacher = requireTeacher();
        LocalDate today = LocalDate.now();
        return assignmentMapper.selectActiveListByTeacherId(teacher.getId()).stream()
                .filter(item -> item.getStartDate() == null || !item.getStartDate().isAfter(today))
                .filter(item -> item.getEndDate() == null || !item.getEndDate().isBefore(today))
                .toList();
    }

    public Set<Long> getTeacherClassIds() {
        return getActiveTeacherAssignments().stream().map(EduTeachingAssignmentDO::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
    }

    public void requireTeacherScope(Long classId, Long subjectId) {
        boolean allowed = getActiveTeacherAssignments().stream().anyMatch(item ->
                Objects.equals(item.getClassId(), classId)
                        && (subjectId == null || Objects.equals(item.getSubjectId(), subjectId)));
        if (!allowed) throw exception(DATA_SCOPE_DENIED);
    }
}
