package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileNoticeSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileNoticeRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileHomeworkRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

@Service
public class EduClassNoticeService {
    @Resource private EduClassNoticeMapper classNoticeMapper;
    @Resource private EduClassNoticeTargetMapper targetMapper;
    @Resource private EduClassNoticeAttachmentMapper attachmentMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduStudentGuardianMapper relationMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduMobileIdentityService identityService;
    @Resource private EduMobileMessageService messageService;
    @Resource private EduManagementService managementService;
    @Resource private FileService fileService;

    public List<EduMobileNoticeRespVO> getTeacherList() {
        identityService.requireTeacher();
        return classNoticeMapper.selectByOwner(identityService.currentUserId()).stream().map(this::toResp).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(EduMobileNoticeSaveReqVO req) {
        EduTeacherDO teacher = identityService.requireTeacher();
        List<Long> classIds = req.getClassIds().stream().filter(Objects::nonNull).distinct().toList();
        classIds.forEach(id -> identityService.requireTeacherScope(id, null));
        EduClassNoticeDO value;
        if (req.getId() == null) {
            value = new EduClassNoticeDO();
            value.setSchoolId(managementService.getCurrentSchoolId());
            value.setTeacherId(teacher.getId()); value.setOwnerUserId(identityService.currentUserId());
            value.setStatus(0);
        } else {
            value = requireOwned(req.getId());
            if (!Objects.equals(value.getStatus(), 0)) throw exception(HOMEWORK_STATE_INVALID);
        }
        value.setTitle(req.getTitle().trim()); value.setContent(req.getContent().trim());
        if (value.getId() == null) classNoticeMapper.insert(value); else classNoticeMapper.updateById(value);
        targetMapper.deleteByNoticeId(value.getId());
        classIds.forEach(id -> {
            EduClassNoticeTargetDO target = new EduClassNoticeTargetDO();
            target.setNoticeId(value.getId()); target.setClassId(id); targetMapper.insert(target);
        });
        replaceAttachments(value.getId(), req.getAttachments());
        return value.getId();
    }

    /** 学生、家长只可读取本班/已绑定孩子班级的已发布通知；教师只可读取自己的通知。 */
    public EduMobileNoticeRespVO getReadable(Long id) {
        EduClassNoticeDO value = id == null ? null : classNoticeMapper.selectById(id);
        if (value == null) throw exception(CLASS_NOTICE_NOT_EXISTS);
        Long userId = identityService.currentUserId();
        if (Objects.equals(value.getOwnerUserId(), userId)) return toResp(value);
        if (!Objects.equals(value.getStatus(), 1) || !canReadPublished(value, userId)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        return toResp(value);
    }

    public FileDO requireAttachmentReadable(Long noticeId, Long fileId) {
        getReadable(noticeId);
        EduClassNoticeAttachmentDO attachment = attachmentMapper.selectByFileId(fileId);
        if (attachment == null || !Objects.equals(attachment.getNoticeId(), noticeId)) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
        FileDO file = fileService.getFile(fileId);
        if (file == null || !Integer.valueOf(1).equals(file.getAccessScope())
                || !Objects.equals(file.getTenantId(), TenantContextHolder.getRequiredTenantId())) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
        return file;
    }

    public void publish(Long id) {
        EduClassNoticeDO value = requireOwned(id);
        if (!Objects.equals(value.getStatus(), 0)) throw exception(HOMEWORK_STATE_INVALID);
        value.setStatus(1); value.setPublishTime(LocalDateTime.now()); classNoticeMapper.updateById(value);
        List<Long> classIds = targetMapper.selectByNoticeId(id).stream().map(EduClassNoticeTargetDO::getClassId).toList();
        Set<Long> users = new LinkedHashSet<>();
        List<EduStudentDO> students = studentMapper.selectListByClassIds(classIds);
        students.stream().map(EduStudentDO::getUserId).filter(Objects::nonNull).forEach(users::add);
        List<Long> studentIds = students.stream().map(EduStudentDO::getId).toList();
        if (!studentIds.isEmpty()) {
            List<Long> guardianIds = relationMapper.selectListByStudentIds(studentIds).stream()
                    .filter(item -> item.getBindStatus() == null || Objects.equals(item.getBindStatus(), 1))
                    .map(EduStudentGuardianDO::getGuardianId).distinct().toList();
            if (!guardianIds.isEmpty()) guardianMapper.selectBatchIds(guardianIds).stream()
                    .map(EduGuardianDO::getUserId).filter(Objects::nonNull).forEach(users::add);
        }
        messageService.send(users, "CLASS_NOTICE", "CLASS_NOTICE", id, value.getTitle(), value.getContent());
    }

    private EduClassNoticeDO requireOwned(Long id) {
        EduClassNoticeDO value = classNoticeMapper.selectById(id);
        if (value == null || !Objects.equals(value.getOwnerUserId(), identityService.currentUserId())) {
            throw exception(CLASS_NOTICE_NOT_EXISTS);
        }
        return value;
    }

    private void replaceAttachments(Long noticeId, List<cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileHomeworkSaveReqVO.Attachment> attachments) {
        attachmentMapper.deleteByNoticeId(noticeId);
        if (attachments == null) return;
        attachments.forEach(item -> {
            FileDO file = fileService.getFile(item.fileId());
            if (file == null || !Integer.valueOf(1).equals(file.getAccessScope())
                    || !Objects.equals(file.getOwnerUserId(), identityService.currentUserId())
                    || !Objects.equals(file.getTenantId(), TenantContextHolder.getRequiredTenantId())) {
                throw exception(MOBILE_FILE_ACCESS_DENIED);
            }
            EduClassNoticeAttachmentDO value = new EduClassNoticeAttachmentDO();
            value.setNoticeId(noticeId); value.setFileId(item.fileId()); value.setFileName(item.fileName());
            attachmentMapper.insert(value);
        });
    }

    private boolean canReadPublished(EduClassNoticeDO notice, Long userId) {
        Set<Long> classIds = targetMapper.selectByNoticeId(notice.getId()).stream()
                .map(EduClassNoticeTargetDO::getClassId).collect(java.util.stream.Collectors.toSet());
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student != null) return classIds.contains(student.getClassId());
        if (guardianMapper.selectByUserId(userId) == null) return false;
        return identityService.getGuardianChildren().stream().anyMatch(child -> classIds.contains(child.getClassId()));
    }

    private EduMobileNoticeRespVO toResp(EduClassNoticeDO value) {
        EduMobileNoticeRespVO resp = new EduMobileNoticeRespVO();
        resp.setId(value.getId()); resp.setTitle(value.getTitle()); resp.setContent(value.getContent());
        resp.setStatus(value.getStatus()); resp.setPublishTime(value.getPublishTime());
        List<Long> classIds = targetMapper.selectByNoticeId(value.getId()).stream()
                .map(EduClassNoticeTargetDO::getClassId).filter(Objects::nonNull).distinct().toList();
        resp.setClassIds(classIds);
        List<EduClassDO> classes = classIds.isEmpty() ? List.of()
                : DataPermissionUtils.executeIgnore(() -> classMapper.selectBatchIds(classIds));
        Map<Long, String> classNames = new HashMap<>();
        classes.forEach(item -> classNames.put(item.getId(), Objects.toString(item.getName(), "")));
        resp.setClassNames(classIds.stream().map(classNames::get).filter(Objects::nonNull).toList());
        Set<Long> recipients = new LinkedHashSet<>();
        List<EduStudentDO> students = classIds.isEmpty() ? List.of() : studentMapper.selectListByClassIds(classIds);
        students.stream().map(EduStudentDO::getUserId).filter(Objects::nonNull).forEach(recipients::add);
        List<Long> studentIds = students.stream().map(EduStudentDO::getId).toList();
        if (!studentIds.isEmpty()) {
            List<Long> guardianIds = relationMapper.selectListByStudentIds(studentIds).stream()
                    .filter(item -> item.getBindStatus() == null || Objects.equals(item.getBindStatus(), 1))
                    .map(EduStudentGuardianDO::getGuardianId).filter(Objects::nonNull).distinct().toList();
            if (!guardianIds.isEmpty()) {
                guardianMapper.selectBatchIds(guardianIds).stream().map(EduGuardianDO::getUserId)
                        .filter(Objects::nonNull).forEach(recipients::add);
            }
        }
        resp.setRecipientCount(recipients.size());
        resp.setAttachments(attachmentMapper.selectByNoticeId(value.getId()).stream()
                .map(item -> new EduMobileHomeworkRespVO.Attachment(item.getFileId(), item.getFileName())).toList());
        return resp;
    }
}
