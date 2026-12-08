package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDisciplineRecordDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDisciplineRectificationDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduDisciplineRecordMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduDisciplineRectificationMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/** 学生违纪与整改闭环。禁止通过通用 Map/JDBC 接口绕过状态机。 */
@Service
public class EduDisciplineService {

    @Resource private EduDisciplineRecordMapper recordMapper;
    @Resource private EduDisciplineRectificationMapper rectificationMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;

    public PageResult<EduDisciplineRecordRespVO> getRecordPage(EduDisciplineRecordPageReqVO reqVO) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        PageResult<EduDisciplineRecordDO> page = recordMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), scope.isAllSchool(), visibleStudentIds(scope),
                !scope.isContentManagementAllowed());
        return new PageResult<>(mapRecords(page.getList()), page.getTotal());
    }

    public EduDisciplineRecordRespVO getRecord(Long id) {
        return toRecord(validateRecordReadable(id), null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveRecord(EduDisciplineRecordSaveReqVO reqVO) {
        EduStudentDO student = validateStudent(reqVO.getStudentId());
        EduDisciplineRecordDO target;
        if (reqVO.getId() == null) {
            target = new EduDisciplineRecordDO();
            target.setSchoolId(managementService.getCurrentSchoolId());
            target.setReviewStatus(0); target.setReviewUserId(0L); target.setReviewRemark("");
            target.setArchiveStatus(0);
        } else {
            EduDisciplineRecordDO current = validateRecordWritable(reqVO.getId());
            if (!Objects.equals(current.getReviewStatus(), 0) && !Objects.equals(current.getReviewStatus(), 3)) {
                throw exception(DISCIPLINE_RECORD_STATE_INVALID, "只有草稿或驳回档案可以修改");
            }
            target = new EduDisciplineRecordDO(); target.setId(current.getId());
            target.setReviewStatus(0); target.setReviewUserId(0L); target.setReviewTime(null); target.setReviewRemark("");
            target.setArchiveStatus(current.getArchiveStatus());
        }
        String recordNo = StrUtil.blankToDefault(reqVO.getRecordNo(), generateRecordNo()).trim();
        EduDisciplineRecordDO sameNo = recordMapper.selectByRecordNo(recordNo);
        if (sameNo != null && !Objects.equals(sameNo.getId(), reqVO.getId())) {
            throw exception(DISCIPLINE_RECORD_STATE_INVALID, "档案编号已存在");
        }
        target.setStudentId(student.getId()); target.setGradeId(student.getGradeId()); target.setClassId(student.getClassId());
        target.setRecordNo(recordNo); target.setOccurTime(reqVO.getOccurTime());
        target.setDisciplineType(reqVO.getDisciplineType()); target.setDisciplineLevel(reqVO.getDisciplineLevel());
        target.setIncidentTitle(reqVO.getIncidentTitle().trim()); target.setIncidentContent(reqVO.getIncidentContent().trim());
        target.setProcessResult(StrUtil.blankToDefault(reqVO.getProcessResult(), "").trim());
        target.setRectificationRequired(reqVO.getRectificationRequired());
        target.setRemark(StrUtil.blankToDefault(reqVO.getRemark(), "").trim());
        if (target.getId() == null) recordMapper.insert(target); else recordMapper.updateById(target);
        return target.getId();
    }

    public void submitRecord(Long id) {
        EduDisciplineRecordDO current = validateRecordWritable(id);
        if (!Objects.equals(current.getReviewStatus(), 0) && !Objects.equals(current.getReviewStatus(), 3)) {
            throw exception(DISCIPLINE_RECORD_STATE_INVALID, "只有草稿或驳回档案可以提交审核");
        }
        EduDisciplineRecordDO update = new EduDisciplineRecordDO(); update.setId(id);
        update.setReviewStatus(1); update.setReviewRemark(""); recordMapper.updateById(update);
    }

    public void reviewRecord(EduDisciplineReviewReqVO reqVO) {
        EduDisciplineRecordDO current = validateRecordReadable(reqVO.getId());
        if (!Objects.equals(current.getReviewStatus(), 1)) {
            throw exception(DISCIPLINE_RECORD_STATE_INVALID, "只有待审核档案可以审核");
        }
        EduDisciplineRecordDO update = new EduDisciplineRecordDO(); update.setId(current.getId());
        update.setReviewStatus(reqVO.getResult()); update.setReviewUserId(currentUserId());
        update.setReviewTime(LocalDateTime.now()); update.setReviewRemark(reqVO.getRemark().trim());
        recordMapper.updateById(update);
    }

    public void archiveRecord(Long id) {
        EduDisciplineRecordDO current = validateRecordReadable(id);
        if (!Objects.equals(current.getReviewStatus(), 2) || Objects.equals(current.getArchiveStatus(), 1)) {
            throw exception(DISCIPLINE_RECORD_STATE_INVALID, "只有审核通过且未归档的档案可以归档");
        }
        EduDisciplineRecordDO update = new EduDisciplineRecordDO(); update.setId(id); update.setArchiveStatus(1);
        recordMapper.updateById(update);
    }

    public void deleteRecord(Long id) {
        EduDisciplineRecordDO current = validateRecordWritable(id);
        if (!Objects.equals(current.getReviewStatus(), 0) && !Objects.equals(current.getReviewStatus(), 3)) {
            throw exception(DISCIPLINE_RECORD_STATE_INVALID, "只有草稿或驳回档案可以删除");
        }
        if (rectificationMapper.selectCountByRecordId(id) > 0) {
            throw exception(DISCIPLINE_RECORD_STATE_INVALID, "档案已有整改记录，不能删除");
        }
        recordMapper.deleteById(id);
    }

    public PageResult<EduDisciplineRectificationRespVO> getRectificationPage(
            EduDisciplineRectificationPageReqVO reqVO) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        Map<Long, EduDisciplineRecordDO> records = accessibleRecords(scope);
        if (reqVO.getStudentId() != null) records.entrySet().removeIf(item ->
                !Objects.equals(item.getValue().getStudentId(), reqVO.getStudentId()));
        PageResult<EduDisciplineRectificationDO> page = rectificationMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), records.keySet(), !scope.isContentManagementAllowed());
        return new PageResult<>(mapRectifications(page.getList(), records), page.getTotal());
    }

    public EduDisciplineRectificationRespVO getRectification(Long id) {
        EduDisciplineRectificationDO item = validateRectificationReadable(id);
        return toRectification(item, validateRecordReadable(item.getRecordId()), null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveRectification(EduDisciplineRectificationSaveReqVO reqVO) {
        EduDisciplineRecordDO record = validateRecordReadable(reqVO.getRecordId());
        if (!Objects.equals(record.getReviewStatus(), 2) || !Boolean.TRUE.equals(record.getRectificationRequired())) {
            throw exception(DISCIPLINE_RECTIFICATION_STATE_INVALID, "只能为审核通过且要求整改的档案创建整改记录");
        }
        EduDisciplineRectificationDO target;
        if (reqVO.getId() == null) {
            target = new EduDisciplineRectificationDO(); target.setSchoolId(managementService.getCurrentSchoolId());
            target.setStatus(0); target.setSubmitUserId(currentUserId()); target.setReviewUserId(0L); target.setReviewRemark("");
        } else {
            EduDisciplineRectificationDO current = validateRectificationWritable(reqVO.getId());
            if (!Objects.equals(current.getStatus(), 0) && !Objects.equals(current.getStatus(), 3)) {
                throw exception(DISCIPLINE_RECTIFICATION_STATE_INVALID, "只有草稿或驳回整改可以修改");
            }
            target = new EduDisciplineRectificationDO(); target.setId(current.getId());
            target.setStatus(0); target.setSubmitUserId(current.getSubmitUserId()); target.setSubmitTime(null);
            target.setReviewUserId(0L); target.setReviewTime(null); target.setReviewRemark("");
        }
        target.setRecordId(record.getId()); target.setRectificationContent(reqVO.getRectificationContent().trim());
        target.setRectificationResult(StrUtil.blankToDefault(reqVO.getRectificationResult(), "").trim());
        if (target.getId() == null) rectificationMapper.insert(target); else rectificationMapper.updateById(target);
        return target.getId();
    }

    public void submitRectification(Long id) {
        EduDisciplineRectificationDO current = validateRectificationWritable(id);
        if (!Objects.equals(current.getStatus(), 0) && !Objects.equals(current.getStatus(), 3)) {
            throw exception(DISCIPLINE_RECTIFICATION_STATE_INVALID, "只有草稿或驳回整改可以提交审核");
        }
        EduDisciplineRectificationDO update = new EduDisciplineRectificationDO(); update.setId(id);
        update.setStatus(1); update.setSubmitUserId(currentUserId()); update.setSubmitTime(LocalDateTime.now());
        update.setReviewRemark(""); rectificationMapper.updateById(update);
    }

    public void reviewRectification(EduDisciplineReviewReqVO reqVO) {
        EduDisciplineRectificationDO current = validateRectificationReadable(reqVO.getId());
        if (!Objects.equals(current.getStatus(), 1)) {
            throw exception(DISCIPLINE_RECTIFICATION_STATE_INVALID, "只有待审核整改可以审核");
        }
        EduDisciplineRectificationDO update = new EduDisciplineRectificationDO(); update.setId(current.getId());
        update.setStatus(reqVO.getResult()); update.setReviewUserId(currentUserId());
        update.setReviewTime(LocalDateTime.now()); update.setReviewRemark(reqVO.getRemark().trim());
        rectificationMapper.updateById(update);
    }

    public void deleteRectification(Long id) {
        EduDisciplineRectificationDO current = validateRectificationWritable(id);
        if (!Objects.equals(current.getStatus(), 0) && !Objects.equals(current.getStatus(), 3)) {
            throw exception(DISCIPLINE_RECTIFICATION_STATE_INVALID, "只有草稿或驳回整改可以删除");
        }
        rectificationMapper.deleteById(id);
    }

    private EduStudentDO validateStudent(Long studentId) {
        EduStudentDO student = studentId == null ? null : studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(STUDENT_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !visibleStudentIds(scope).contains(studentId)) throw exception(DATA_SCOPE_DENIED);
        return student;
    }

    private EduDisciplineRecordDO validateRecordReadable(Long id) {
        EduDisciplineRecordDO record = id == null ? null : recordMapper.selectById(id);
        if (record == null || !Objects.equals(record.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DISCIPLINE_RECORD_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !visibleStudentIds(scope).contains(record.getStudentId())) {
            throw exception(DISCIPLINE_RECORD_NOT_EXISTS);
        }
        if (!scope.isContentManagementAllowed() && !Objects.equals(record.getReviewStatus(), 2)) {
            throw exception(DISCIPLINE_RECORD_NOT_EXISTS);
        }
        return record;
    }

    private EduDisciplineRecordDO validateRecordWritable(Long id) {
        EduDisciplineRecordDO record = validateRecordReadableForStaff(id);
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !Objects.equals(record.getCreator(), String.valueOf(currentUserId()))) {
            throw exception(DISCIPLINE_RECORD_STATE_INVALID, "只能修改自己创建的违纪档案");
        }
        return record;
    }

    private EduDisciplineRecordDO validateRecordReadableForStaff(Long id) {
        EduDisciplineRecordDO record = id == null ? null : recordMapper.selectById(id);
        if (record == null || !Objects.equals(record.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DISCIPLINE_RECORD_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isContentManagementAllowed() || !scope.isAllSchool()
                && !visibleStudentIds(scope).contains(record.getStudentId())) {
            throw exception(DISCIPLINE_RECORD_NOT_EXISTS);
        }
        return record;
    }

    private EduDisciplineRectificationDO validateRectificationReadable(Long id) {
        EduDisciplineRectificationDO item = id == null ? null : rectificationMapper.selectById(id);
        if (item == null || !Objects.equals(item.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DISCIPLINE_RECTIFICATION_NOT_EXISTS);
        }
        validateRecordReadable(item.getRecordId());
        return item;
    }

    private EduDisciplineRectificationDO validateRectificationWritable(Long id) {
        EduDisciplineRectificationDO item = id == null ? null : rectificationMapper.selectById(id);
        if (item == null || !Objects.equals(item.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DISCIPLINE_RECTIFICATION_NOT_EXISTS);
        }
        validateRecordReadableForStaff(item.getRecordId());
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !Objects.equals(item.getCreator(), String.valueOf(currentUserId()))) {
            throw exception(DISCIPLINE_RECTIFICATION_STATE_INVALID, "只能修改自己创建的整改记录");
        }
        return item;
    }

    private Map<Long, EduDisciplineRecordDO> accessibleRecords(EduDataScope scope) {
        return recordMapper.selectAccessible(managementService.getCurrentSchoolId(), scope.isAllSchool(),
                        visibleStudentIds(scope)).stream()
                .collect(Collectors.toMap(EduDisciplineRecordDO::getId, Function.identity()));
    }

    private List<EduDisciplineRecordRespVO> mapRecords(List<EduDisciplineRecordDO> records) {
        Map<Long, EduStudentDO> students = studentMap(records.stream().map(EduDisciplineRecordDO::getStudentId).toList());
        return records.stream().map(item -> toRecord(item, students.get(item.getStudentId()))).toList();
    }

    private List<EduDisciplineRectificationRespVO> mapRectifications(List<EduDisciplineRectificationDO> items,
                                                                      Map<Long, EduDisciplineRecordDO> records) {
        Map<Long, EduStudentDO> students = studentMap(records.values().stream().map(EduDisciplineRecordDO::getStudentId).toList());
        return items.stream().map(item -> {
            EduDisciplineRecordDO record = records.get(item.getRecordId());
            return toRectification(item, record, record == null ? null : students.get(record.getStudentId()));
        }).toList();
    }

    private Map<Long, EduStudentDO> studentMap(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return studentMapper.selectBatchIds(new HashSet<>(ids)).stream()
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
    }

    private EduDisciplineRecordRespVO toRecord(EduDisciplineRecordDO source, EduStudentDO student) {
        if (student == null) student = studentMapper.selectById(source.getStudentId());
        EduDisciplineRecordRespVO target = new EduDisciplineRecordRespVO();
        target.setId(source.getId()); target.setStudentId(source.getStudentId());
        target.setStudentName(student == null ? "已删除学生" : student.getName()); target.setStudentNo(student == null ? "" : student.getStudentNo());
        target.setGradeId(source.getGradeId()); target.setClassId(source.getClassId()); target.setRecordNo(source.getRecordNo());
        target.setOccurTime(source.getOccurTime()); target.setDisciplineType(source.getDisciplineType()); target.setDisciplineLevel(source.getDisciplineLevel());
        target.setIncidentTitle(source.getIncidentTitle()); target.setIncidentContent(source.getIncidentContent()); target.setProcessResult(source.getProcessResult());
        target.setRectificationRequired(source.getRectificationRequired()); target.setReviewStatus(source.getReviewStatus());
        target.setReviewUserId(source.getReviewUserId()); target.setReviewTime(source.getReviewTime()); target.setReviewRemark(source.getReviewRemark());
        target.setArchiveStatus(source.getArchiveStatus()); target.setRemark(source.getRemark()); target.setCreator(source.getCreator()); target.setCreateTime(source.getCreateTime());
        return target;
    }

    private EduDisciplineRectificationRespVO toRectification(EduDisciplineRectificationDO source,
                                                               EduDisciplineRecordDO record, EduStudentDO student) {
        if (record != null && student == null) student = studentMapper.selectById(record.getStudentId());
        EduDisciplineRectificationRespVO target = new EduDisciplineRectificationRespVO();
        target.setId(source.getId()); target.setRecordId(source.getRecordId());
        target.setRecordNo(record == null ? "" : record.getRecordNo()); target.setIncidentTitle(record == null ? "" : record.getIncidentTitle());
        target.setStudentId(record == null ? null : record.getStudentId()); target.setStudentName(student == null ? "已删除学生" : student.getName());
        target.setStudentNo(student == null ? "" : student.getStudentNo()); target.setRectificationContent(source.getRectificationContent());
        target.setRectificationResult(source.getRectificationResult()); target.setStatus(source.getStatus());
        target.setSubmitUserId(source.getSubmitUserId()); target.setSubmitTime(source.getSubmitTime());
        target.setReviewUserId(source.getReviewUserId()); target.setReviewTime(source.getReviewTime()); target.setReviewRemark(source.getReviewRemark());
        target.setCreator(source.getCreator()); target.setCreateTime(source.getCreateTime()); return target;
    }

    private Set<Long> visibleStudentIds(EduDataScope scope) {
        Set<Long> ids = new HashSet<>(scope.getStudentIds()); ids.addAll(scope.getSelfStudentIds()); return ids;
    }

    private Long currentUserId() {
        Long userId = SecurityFrameworkUtils.getLoginUserId(); return userId == null ? 0L : userId;
    }

    private String generateRecordNo() {
        return "DR" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + IdUtil.fastSimpleUUID().substring(0, 6).toUpperCase();
    }
}
