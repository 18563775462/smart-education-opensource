package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileLeaveApplyReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileLeaveApproveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileLeaveRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/** 移动端学生请假：学生/家长提交，班主任或任课教师审批。 */
@Service
public class EduMobileLeaveService {
    private static final int STATUS_PENDING = 0;
    private static final int STATUS_APPROVED = 1;
    private static final int STATUS_REJECTED = 2;
    private static final int STATUS_CANCELLED = 3;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    @Resource private EduLeaveRequestMapper leaveMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduTeachingAssignmentMapper assignmentMapper;
    @Resource private EduMobileIdentityService identityService;
    @Resource private EduMobileMessageService messageService;

    @Transactional(rollbackFor = Exception.class)
    public Long apply(EduMobileLeaveApplyReqVO req) {
        validateRequest(req);
        Long userId = identityService.currentUserId();
        EduStudentDO student;
        Integer applicantRole;
        EduStudentDO self = studentMapper.selectByUserId(userId);
        if (self != null && Objects.equals(self.getStatus(), 0)) {
            if (req.getStudentId() != null && !Objects.equals(req.getStudentId(), self.getId())) {
                throw exception(LEAVE_APPLICANT_SCOPE_INVALID);
            }
            student = self;
            applicantRole = 1;
        } else {
            if (req.getStudentId() == null) throw exception(LEAVE_APPLICANT_SCOPE_INVALID);
            student = identityService.requireGuardianChild(req.getStudentId());
            applicantRole = 2;
        }
        if (!Objects.equals(student.getStatus(), 0) || student.getClassId() == null) {
            throw exception(LEAVE_APPLICANT_SCOPE_INVALID);
        }

        EduLeaveRequestDO value = new EduLeaveRequestDO();
        value.setSchoolId(student.getSchoolId());
        value.setCampusId(student.getCampusId());
        value.setGradeId(student.getGradeId());
        value.setClassId(student.getClassId());
        value.setStudentId(student.getId());
        value.setApplicantUserId(userId);
        value.setApplicantRole(applicantRole);
        value.setLeaveType(req.getLeaveType());
        value.setStartTime(req.getStartTime());
        value.setEndTime(req.getEndTime());
        value.setReason(req.getReason().trim());
        value.setStatus(STATUS_PENDING);
        leaveMapper.insert(value);

        String title = "新的请假申请";
        String content = student.getName() + " 提交了" + leaveTypeLabel(value.getLeaveType()) + "申请（"
                + TIME_FORMAT.format(value.getStartTime()) + " 至 " + TIME_FORMAT.format(value.getEndTime())
                + "），请及时审批";
        messageService.send(getApproverUserIds(value.getClassId()), "LEAVE_APPLY", "LEAVE", value.getId(),
                title, content);
        return value.getId();
    }

    public PageResult<EduMobileLeaveRespVO> getMyPage(PageParam page, Long studentId, Integer status) {
        Long userId = identityService.currentUserId();
        List<Long> studentIds = new ArrayList<>();
        EduStudentDO self = studentMapper.selectByUserId(userId);
        if (self != null && Objects.equals(self.getStatus(), 0)) {
            if (studentId != null && !Objects.equals(studentId, self.getId())) {
                throw exception(DATA_SCOPE_DENIED);
            }
            studentIds.add(self.getId());
        } else {
            List<EduStudentDO> children = identityService.getGuardianChildren();
            if (studentId != null) {
                children = children.stream().filter(item -> Objects.equals(item.getId(), studentId)).toList();
                if (children.isEmpty()) throw exception(DATA_SCOPE_DENIED);
            }
            children.stream().map(EduStudentDO::getId).forEach(studentIds::add);
        }
        if (studentIds.isEmpty()) return PageResult.empty();
        PageResult<EduLeaveRequestDO> result = leaveMapper.selectPageByStudentIds(page, studentIds, status);
        return new PageResult<>(enrich(result.getList()), result.getTotal());
    }

    public EduMobileLeaveRespVO getDetail(Long id) {
        EduLeaveRequestDO value = requireLeave(id);
        if (!canRead(value)) throw exception(LEAVE_REQUEST_NOT_EXISTS);
        return enrich(List.of(value)).get(0);
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long id) {
        EduLeaveRequestDO value = requireLeave(id);
        if (!Objects.equals(value.getApplicantUserId(), identityService.currentUserId())) {
            throw exception(LEAVE_REQUEST_NOT_EXISTS);
        }
        if (!Objects.equals(value.getStatus(), STATUS_PENDING)) {
            throw exception(LEAVE_REQUEST_STATUS_INVALID);
        }
        value.setStatus(STATUS_CANCELLED);
        leaveMapper.updateById(value);
    }

    public PageResult<EduMobileLeaveRespVO> getTeacherPage(PageParam page, Integer status) {
        Set<Long> classIds = getTeacherClassIds();
        if (classIds.isEmpty()) return PageResult.empty();
        PageResult<EduLeaveRequestDO> result = leaveMapper.selectPageByClassIds(page, classIds, status);
        return new PageResult<>(enrich(result.getList()), result.getTotal());
    }

    @Transactional(rollbackFor = Exception.class)
    public void approve(Long id, EduMobileLeaveApproveReqVO req) {
        if (!Objects.equals(req.getStatus(), STATUS_APPROVED) && !Objects.equals(req.getStatus(), STATUS_REJECTED)) {
            throw exception(LEAVE_REQUEST_STATUS_INVALID);
        }
        EduLeaveRequestDO value = requireLeave(id);
        if (!getTeacherClassIds().contains(value.getClassId())) throw exception(LEAVE_REQUEST_NOT_EXISTS);
        if (!Objects.equals(value.getStatus(), STATUS_PENDING)) throw exception(LEAVE_REQUEST_STATUS_INVALID);

        value.setStatus(req.getStatus());
        value.setApproverUserId(identityService.currentUserId());
        value.setApproveTime(LocalDateTime.now());
        value.setApproveRemark(req.getRemark() == null ? null : req.getRemark().trim());
        leaveMapper.updateById(value);

        EduStudentDO student = studentMapper.selectById(value.getStudentId());
        String studentName = student == null ? "学生" : student.getName();
        boolean approved = Objects.equals(value.getStatus(), STATUS_APPROVED);
        String title = approved ? "请假申请已通过" : "请假申请已驳回";
        String content = studentName + " 的" + leaveTypeLabel(value.getLeaveType()) + "申请（"
                + TIME_FORMAT.format(value.getStartTime()) + " 至 " + TIME_FORMAT.format(value.getEndTime()) + "）"
                + (approved ? "已通过" : "已驳回")
                + (value.getApproveRemark() == null || value.getApproveRemark().isEmpty()
                    ? "" : "，审批意见：" + value.getApproveRemark());
        messageService.send(List.of(value.getApplicantUserId()), "LEAVE_RESULT", "LEAVE", value.getId(),
                title, content);
    }

    private void validateRequest(EduMobileLeaveApplyReqVO req) {
        if (!Objects.equals(req.getLeaveType(), 1) && !Objects.equals(req.getLeaveType(), 2)
                && !Objects.equals(req.getLeaveType(), 3)) {
            throw exception(LEAVE_TYPE_INVALID);
        }
        if (req.getStartTime() == null || req.getEndTime() == null
                || !req.getStartTime().isBefore(req.getEndTime())) {
            throw exception(LEAVE_TIME_INVALID);
        }
    }

    private EduLeaveRequestDO requireLeave(Long id) {
        EduLeaveRequestDO value = id == null ? null : leaveMapper.selectById(id);
        if (value == null) throw exception(LEAVE_REQUEST_NOT_EXISTS);
        return value;
    }

    private boolean canRead(EduLeaveRequestDO value) {
        Long userId = identityService.currentUserId();
        if (Objects.equals(value.getApplicantUserId(), userId)) return true;
        EduStudentDO self = studentMapper.selectByUserId(userId);
        if (self != null) return Objects.equals(self.getId(), value.getStudentId());
        if (guardianMapper.selectByUserId(userId) != null) {
            return identityService.getGuardianChildren().stream()
                    .anyMatch(child -> Objects.equals(child.getId(), value.getStudentId()));
        }
        return getTeacherClassIds().contains(value.getClassId());
    }

    /** 教师可审批的班级：本人任班主任的班级 + 当前有效任教班级。 */
    private Set<Long> getTeacherClassIds() {
        EduTeacherDO teacher = identityService.requireTeacher();
        Set<Long> classIds = new LinkedHashSet<>(identityService.getTeacherClassIds());
        DataPermissionUtils.executeIgnore(() -> classMapper.selectListByHeadTeacherId(teacher.getId()))
                .stream().map(EduClassDO::getId).filter(Objects::nonNull).forEach(classIds::add);
        return classIds;
    }

    private List<Long> getApproverUserIds(Long classId) {
        EduClassDO clazz = classId == null ? null
                : DataPermissionUtils.executeIgnore(() -> classMapper.selectById(classId));
        if (clazz == null) return List.of();
        if (clazz.getHeadTeacherId() != null) {
            EduTeacherDO headTeacher = teacherMapper.selectById(clazz.getHeadTeacherId());
            if (headTeacher != null && headTeacher.getUserId() != null) {
                return List.of(headTeacher.getUserId());
            }
        }
        LocalDate today = LocalDate.now();
        List<Long> teacherIds = assignmentMapper.selectListByClassIds(List.of(classId)).stream()
                .filter(item -> Objects.equals(item.getStatus(), 0))
                .filter(item -> item.getStartDate() == null || !item.getStartDate().isAfter(today))
                .filter(item -> item.getEndDate() == null || !item.getEndDate().isBefore(today))
                .map(EduTeachingAssignmentDO::getTeacherId).filter(Objects::nonNull).distinct().toList();
        if (teacherIds.isEmpty()) return List.of();
        return teacherMapper.selectBatchIds(teacherIds).stream().map(EduTeacherDO::getUserId)
                .filter(Objects::nonNull).collect(Collectors.toList());
    }

    private List<EduMobileLeaveRespVO> enrich(List<EduLeaveRequestDO> list) {
        if (list.isEmpty()) return List.of();
        Set<Long> studentIds = list.stream().map(EduLeaveRequestDO::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> classIds = list.stream().map(EduLeaveRequestDO::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, EduStudentDO> students = studentIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(
                () -> studentMapper.selectBatchIds(studentIds)).stream()
                .collect(Collectors.toMap(EduStudentDO::getId, item -> item));
        Map<Long, EduClassDO> classes = classIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(
                () -> classMapper.selectBatchIds(classIds)).stream()
                .collect(Collectors.toMap(EduClassDO::getId, item -> item));
        return list.stream().map(item -> {
            EduMobileLeaveRespVO resp = new EduMobileLeaveRespVO();
            resp.setId(item.getId());
            resp.setStudentId(item.getStudentId());
            EduStudentDO student = students.get(item.getStudentId());
            resp.setStudentName(student == null ? null : student.getName());
            resp.setClassId(item.getClassId());
            EduClassDO clazz = classes.get(item.getClassId());
            resp.setClassName(clazz == null ? null : clazz.getName());
            resp.setApplicantRole(item.getApplicantRole());
            resp.setLeaveType(item.getLeaveType());
            resp.setStartTime(item.getStartTime());
            resp.setEndTime(item.getEndTime());
            resp.setReason(item.getReason());
            resp.setStatus(item.getStatus());
            resp.setApproveTime(item.getApproveTime());
            resp.setApproveRemark(item.getApproveRemark());
            resp.setCreateTime(item.getCreateTime());
            return resp;
        }).toList();
    }

    private String leaveTypeLabel(Integer leaveType) {
        if (Objects.equals(leaveType, 1)) return "病假";
        if (Objects.equals(leaveType, 2)) return "事假";
        return "请假";
    }
}
