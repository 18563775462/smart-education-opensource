package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/** 教育局、调课、作息、座位与升学档案的基础业务。 */
@Service
public class EduAcademicSupportService {

    private static final int MAX_ROWS = 30;
    private static final int MAX_COLS = 30;

    @Resource private EduBureauMapper bureauMapper;
    @Resource private EduTimetableAdjustMapper timetableAdjustMapper;
    @Resource private EduRestScheduleMapper restScheduleMapper;
    @Resource private EduRestScheduleItemMapper restScheduleItemMapper;
    @Resource private EduSeatPlanMapper seatPlanMapper;
    @Resource private EduSeatPlanItemMapper seatPlanItemMapper;
    @Resource private EduEnrollmentArchiveMapper enrollmentArchiveMapper;
    @Resource private EduEnrollmentArchiveItemMapper enrollmentArchiveItemMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduManagementService managementService;
    @Resource private JdbcTemplate jdbcTemplate;

    // ==================== 教育局 ====================

    public PageResult<EduBureauDO> getBureauPage(EduPageReqVO reqVO) {
        return bureauMapper.selectPage(reqVO);
    }

    public EduBureauDO getBureau(Long id) {
        return require(bureauMapper.selectById(id), "教育局不存在");
    }

    public Long saveBureau(EduBureauSaveReqVO reqVO) {
        EduBureauDO sameCode = bureauMapper.selectByCode(reqVO.getBureauCode());
        if (sameCode != null && !Objects.equals(sameCode.getId(), reqVO.getId())) {
            throw new ServiceException(400, "教育局编码已存在");
        }
        EduBureauDO entity = new EduBureauDO();
        entity.setId(reqVO.getId());
        entity.setBureauName(reqVO.getBureauName());
        entity.setBureauCode(reqVO.getBureauCode());
        entity.setBureauLevel(reqVO.getBureauLevel() == null ? 3 : reqVO.getBureauLevel());
        entity.setProvinceCode(reqVO.getProvinceCode());
        entity.setCityCode(reqVO.getCityCode());
        entity.setDistrictCode(reqVO.getDistrictCode());
        entity.setContactPerson(reqVO.getContactPerson());
        entity.setContactPhone(reqVO.getContactPhone());
        entity.setStatus(reqVO.getStatus());
        entity.setRemark(reqVO.getRemark());
        if (reqVO.getId() == null) {
            bureauMapper.insert(entity);
        } else {
            bureauMapper.updateById(entity);
        }
        return entity.getId();
    }

    public void deleteBureau(Long id) {
        require(bureauMapper.selectById(id), "教育局不存在");
        bureauMapper.physicalDeleteById(id);
    }

    // ==================== 调课管理 ====================

    public PageResult<EduTimetableAdjustDO> getTimetableAdjustPage(EduPageReqVO reqVO) {
        return timetableAdjustMapper.selectPage(reqVO, currentSchoolId());
    }

    public EduTimetableAdjustDO getTimetableAdjust(Long id) {
        EduTimetableAdjustDO entity = require(timetableAdjustMapper.selectById(id), "调课申请不存在");
        checkSchool(entity.getSchoolId());
        return entity;
    }

    public Long saveTimetableAdjust(EduTimetableAdjustSaveReqVO reqVO) {
        if (reqVO.getTargetLessonNo() < 1 || reqVO.getTargetLessonNo() > 20) {
            throw new ServiceException(400, "目标节次必须在 1 到 20 之间");
        }
        Long schoolId = currentSchoolId();
        EduTimetableAdjustDO entity;
        if (reqVO.getId() == null) {
            entity = new EduTimetableAdjustDO();
            entity.setSchoolId(schoolId);
            entity.setApplyUserId(SecurityFrameworkUtils.getLoginUserId());
            entity.setApproveStatus(0);
        } else {
            entity = require(timetableAdjustMapper.selectById(reqVO.getId()), "调课申请不存在");
            checkSchool(entity.getSchoolId());
            if (!Objects.equals(entity.getApproveStatus(), 0)) {
                throw new ServiceException(409, "已审批的调课申请不能再修改");
            }
        }
        entity.setClassId(reqVO.getClassId());
        entity.setSemesterId(reqVO.getSemesterId());
        entity.setSourceTimetableItemId(reqVO.getSourceTimetableItemId());
        entity.setAdjustType(reqVO.getAdjustType());
        entity.setSourceDate(reqVO.getSourceDate());
        entity.setTargetDate(reqVO.getTargetDate());
        entity.setSourceLessonNo(reqVO.getSourceLessonNo());
        entity.setTargetLessonNo(reqVO.getTargetLessonNo());
        entity.setSourceTeacherId(reqVO.getSourceTeacherId());
        entity.setTargetTeacherId(reqVO.getTargetTeacherId());
        entity.setReason(reqVO.getReason());
        entity.setRemark(reqVO.getRemark());
        if (entity.getId() == null) {
            timetableAdjustMapper.insert(entity);
        } else {
            timetableAdjustMapper.updateById(entity);
        }
        return entity.getId();
    }

    public void approveTimetableAdjust(Long id, Integer approveStatus, String remark) {
        if (!Objects.equals(approveStatus, 1) && !Objects.equals(approveStatus, 2)) {
            throw new ServiceException(400, "审批结果只能是通过或驳回");
        }
        EduTimetableAdjustDO entity = require(timetableAdjustMapper.selectById(id), "调课申请不存在");
        checkSchool(entity.getSchoolId());
        if (!Objects.equals(entity.getApproveStatus(), 0)) {
            throw new ServiceException(409, "该调课申请已审批");
        }
        if (Objects.equals(approveStatus, 1)) {
            Long conflicts = timetableAdjustMapper.countApprovedConflict(entity.getSchoolId(),
                    entity.getClassId(), entity.getTargetDate(), entity.getTargetLessonNo(), entity.getId());
            if (conflicts != null && conflicts > 0) {
                throw new ServiceException(409, "目标日期和节次已有通过的调课安排");
            }
        }
        EduTimetableAdjustDO update = new EduTimetableAdjustDO();
        update.setId(id);
        update.setApproveStatus(approveStatus);
        update.setApproveUserId(SecurityFrameworkUtils.getLoginUserId());
        update.setApproveTime(LocalDateTime.now());
        update.setRemark(remark);
        timetableAdjustMapper.updateById(update);
    }

    public void cancelTimetableAdjust(Long id) {
        EduTimetableAdjustDO entity = require(timetableAdjustMapper.selectById(id), "调课申请不存在");
        checkSchool(entity.getSchoolId());
        if (Objects.equals(entity.getApproveStatus(), 3)) {
            throw new ServiceException(409, "调课申请已取消");
        }
        EduTimetableAdjustDO update = new EduTimetableAdjustDO();
        update.setId(id);
        update.setApproveStatus(3);
        timetableAdjustMapper.updateById(update);
    }

    public void deleteTimetableAdjust(Long id) {
        EduTimetableAdjustDO entity = require(timetableAdjustMapper.selectById(id), "调课申请不存在");
        checkSchool(entity.getSchoolId());
        if (Objects.equals(entity.getApproveStatus(), 1)) {
            throw new ServiceException(409, "已通过的调课申请不能删除");
        }
        timetableAdjustMapper.deleteById(id);
    }

    // ==================== 作息管理 ====================

    public PageResult<EduRestScheduleDO> getRestSchedulePage(EduPageReqVO reqVO) {
        return restScheduleMapper.selectPage(reqVO, currentSchoolId());
    }

    public EduRestScheduleDO getRestSchedule(Long id) {
        EduRestScheduleDO entity = require(restScheduleMapper.selectById(id), "作息方案不存在");
        checkSchool(entity.getSchoolId());
        return entity;
    }

    public List<EduRestScheduleItemDO> getRestScheduleItems(Long id) {
        getRestSchedule(id);
        return restScheduleItemMapper.selectListByScheduleId(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveRestSchedule(EduRestScheduleSaveReqVO reqVO) {
        Long schoolId = currentSchoolId();
        EduRestScheduleDO entity;
        if (reqVO.getId() == null) {
            entity = new EduRestScheduleDO();
            entity.setSchoolId(schoolId);
        } else {
            entity = require(restScheduleMapper.selectById(reqVO.getId()), "作息方案不存在");
            checkSchool(entity.getSchoolId());
        }
        entity.setSemesterId(reqVO.getSemesterId());
        entity.setScheduleName(reqVO.getScheduleName());
        entity.setScheduleType(reqVO.getScheduleType() == null ? 1 : reqVO.getScheduleType());
        entity.setEffectiveStartDate(reqVO.getEffectiveStartDate());
        entity.setEffectiveEndDate(reqVO.getEffectiveEndDate());
        entity.setStatus(reqVO.getStatus());
        entity.setRemark(reqVO.getRemark());
        if (entity.getId() == null) {
            restScheduleMapper.insert(entity);
        } else {
            restScheduleMapper.updateById(entity);
        }
        restScheduleItemMapper.deleteByScheduleId(entity.getId());
        List<EduRestScheduleSaveReqVO.Item> items = reqVO.getItems() == null ? List.of() : reqVO.getItems();
        int sort = 0;
        for (EduRestScheduleSaveReqVO.Item item : items) {
            if (item.getStartTime() != null && item.getEndTime() != null
                    && !item.getStartTime().isBefore(item.getEndTime())) {
                throw new ServiceException(400, "时段结束时间必须晚于开始时间：" + item.getPeriodName());
            }
            EduRestScheduleItemDO row = new EduRestScheduleItemDO();
            row.setSchoolId(schoolId);
            row.setRestScheduleId(entity.getId());
            row.setPeriodName(item.getPeriodName());
            row.setPeriodType(item.getPeriodType() == null ? 1 : item.getPeriodType());
            row.setStartTime(item.getStartTime());
            row.setEndTime(item.getEndTime());
            row.setSort(item.getSort() == null ? sort : item.getSort());
            row.setRemark(item.getRemark());
            restScheduleItemMapper.insert(row);
            sort++;
        }
        return entity.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteRestSchedule(Long id) {
        EduRestScheduleDO entity = require(restScheduleMapper.selectById(id), "作息方案不存在");
        checkSchool(entity.getSchoolId());
        restScheduleItemMapper.deleteByScheduleId(id);
        restScheduleMapper.deleteById(id);
    }

    // ==================== 座位管理 ====================

    public PageResult<EduSeatPlanDO> getSeatPlanPage(EduPageReqVO reqVO) {
        return seatPlanMapper.selectPage(reqVO, currentSchoolId());
    }

    public EduSeatPlanDO getSeatPlan(Long id) {
        EduSeatPlanDO entity = require(seatPlanMapper.selectById(id), "座位图不存在");
        checkSchool(entity.getSchoolId());
        return entity;
    }

    public List<EduSeatPlanItemDO> getSeatPlanItems(Long id) {
        getSeatPlan(id);
        return seatPlanItemMapper.selectListByPlanId(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveSeatPlan(EduSeatPlanSaveReqVO reqVO) {
        if (reqVO.getRowCount() > MAX_ROWS || reqVO.getColCount() > MAX_COLS) {
            throw new ServiceException(400, "座位图最多支持 30 行、30 列");
        }
        Long schoolId = currentSchoolId();
        EduSeatPlanDO entity;
        if (reqVO.getId() == null) {
            entity = new EduSeatPlanDO();
            entity.setSchoolId(schoolId);
            entity.setVersionNo(seatPlanMapper.selectMaxVersionIncludingDeleted(
                    schoolId, reqVO.getClassId(), reqVO.getSemesterId()) + 1);
        } else {
            entity = require(seatPlanMapper.selectById(reqVO.getId()), "座位图不存在");
            checkSchool(entity.getSchoolId());
        }
        entity.setSemesterId(reqVO.getSemesterId());
        entity.setGradeId(reqVO.getGradeId());
        entity.setClassId(reqVO.getClassId());
        entity.setPlanName(reqVO.getPlanName());
        entity.setRowCount(reqVO.getRowCount());
        entity.setColCount(reqVO.getColCount());
        entity.setEffectiveDate(reqVO.getEffectiveDate());
        entity.setStatus(reqVO.getStatus());
        entity.setRemark(reqVO.getRemark());
        if (entity.getId() == null) {
            seatPlanMapper.insert(entity);
        } else {
            seatPlanMapper.updateById(entity);
        }
        seatPlanItemMapper.deleteByPlanId(entity.getId());
        List<EduSeatPlanSaveReqVO.Item> items = reqVO.getItems() == null ? List.of() : reqVO.getItems();
        if (items.size() > reqVO.getRowCount() * reqVO.getColCount()) {
            throw new ServiceException(400, "座位明细不能超过座位图容量");
        }
        Set<String> seatNos = new HashSet<>();
        Set<Long> studentIds = new HashSet<>();
        for (EduSeatPlanSaveReqVO.Item item : items) {
            if (item.getRowNo() < 1 || item.getRowNo() > reqVO.getRowCount()
                    || item.getColNo() < 1 || item.getColNo() > reqVO.getColCount()) {
                throw new ServiceException(400, "座位行列超出座位图范围");
            }
            if (!seatNos.add(item.getSeatNo())) {
                throw new ServiceException(400, "座位号重复：" + item.getSeatNo());
            }
            if (!studentIds.add(item.getStudentId())) {
                throw new ServiceException(400, "同一学生不能占用多个座位");
            }
            EduStudentDO student = studentMapper.selectById(item.getStudentId());
            if (student == null || !Objects.equals(student.getSchoolId(), schoolId)
                    || !Objects.equals(student.getClassId(), reqVO.getClassId())) {
                throw new ServiceException(400, "座位学生不属于当前班级");
            }
            EduSeatPlanItemDO row = new EduSeatPlanItemDO();
            row.setSchoolId(schoolId);
            row.setSeatPlanId(entity.getId());
            row.setStudentId(item.getStudentId());
            row.setSeatNo(item.getSeatNo());
            row.setRowNo(item.getRowNo());
            row.setColNo(item.getColNo());
            row.setGroupName(item.getGroupName());
            row.setStatus(item.getStatus() == null ? 1 : item.getStatus());
            row.setRemark(item.getRemark());
            seatPlanItemMapper.insert(row);
        }
        return entity.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteSeatPlan(Long id) {
        EduSeatPlanDO entity = require(seatPlanMapper.selectById(id), "座位图不存在");
        checkSchool(entity.getSchoolId());
        seatPlanItemMapper.deleteByPlanId(id);
        seatPlanMapper.deleteById(id);
    }

    /** 按班级当前学生顺序生成座位预览，不直接落库。 */
    public List<EduSeatPlanItemRespVO> generateSeatPlan(Long classId, Integer rowCount, Integer colCount) {
        if (rowCount == null || rowCount < 1 || rowCount > MAX_ROWS
                || colCount == null || colCount < 1 || colCount > MAX_COLS) {
            throw new ServiceException(400, "座位图最多支持 30 行、30 列");
        }
        EduPageReqVO query = new EduPageReqVO();
        query.setSchoolId(currentSchoolId());
        query.setClassId(classId);
        query.setStatus(0);
        List<EduStudentDO> students = studentMapper.selectList(query);
        if (students.isEmpty()) {
            throw new ServiceException(400, "当前班级暂无在读学生");
        }
        students.sort(Comparator
                .comparing(EduStudentDO::getStudentNo, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(EduStudentDO::getId));
        List<EduSeatPlanItemRespVO> result = new ArrayList<>();
        int capacity = rowCount * colCount;
        for (int index = 0; index < Math.min(students.size(), capacity); index++) {
            EduStudentDO student = students.get(index);
            int rowNo = index / colCount + 1;
            int colNo = index % colCount + 1;
            EduSeatPlanItemRespVO item = new EduSeatPlanItemRespVO();
            item.setStudentId(student.getId());
            item.setStudentNo(student.getStudentNo());
            item.setStudentName(student.getName());
            item.setRowNo(rowNo);
            item.setColNo(colNo);
            item.setSeatNo(rowNo + "-" + colNo);
            result.add(item);
        }
        return result;
    }

    // ==================== 升学档案 ====================

    public PageResult<EduEnrollmentArchiveDO> getEnrollmentArchivePage(EduPageReqVO reqVO) {
        return enrollmentArchiveMapper.selectPage(reqVO, currentSchoolId());
    }

    public EduEnrollmentArchiveDO getEnrollmentArchive(Long id) {
        EduEnrollmentArchiveDO entity = require(enrollmentArchiveMapper.selectById(id), "升学档案不存在");
        checkSchool(entity.getSchoolId());
        return entity;
    }

    public List<EduEnrollmentArchiveItemDO> getEnrollmentArchiveItems(Long id) {
        getEnrollmentArchive(id);
        return enrollmentArchiveItemMapper.selectListByArchiveId(id);
    }

    public Long saveEnrollmentArchive(EduEnrollmentArchiveSaveReqVO reqVO) {
        Long schoolId = currentSchoolId();
        EduStudentDO student = studentMapper.selectById(reqVO.getStudentId());
        if (student == null || !Objects.equals(student.getSchoolId(), schoolId)) {
            throw new ServiceException(400, "学生不存在或不属于当前学校");
        }
        EduEnrollmentArchiveDO entity;
        if (reqVO.getId() == null) {
            entity = enrollmentArchiveMapper.selectByStudent(schoolId, reqVO.getStudentId());
            if (entity == null) {
                entity = new EduEnrollmentArchiveDO();
                entity.setSchoolId(schoolId);
                entity.setStudentId(reqVO.getStudentId());
                entity.setArchiveNo("EA" + schoolId + "-" + reqVO.getStudentId());
                entity.setLatestTotalScore(BigDecimal.ZERO);
                entity.setLatestClassRank(0);
                entity.setLatestGradeRank(0);
            }
        } else {
            entity = require(enrollmentArchiveMapper.selectById(reqVO.getId()), "升学档案不存在");
            checkSchool(entity.getSchoolId());
        }
        entity.setCurrentStage(reqVO.getCurrentStage() == null ? 2 : reqVO.getCurrentStage());
        entity.setOverallSummary(reqVO.getOverallSummary());
        entity.setStatus(reqVO.getStatus());
        entity.setRemark(reqVO.getRemark());
        if (entity.getId() == null) {
            enrollmentArchiveMapper.insert(entity);
        } else {
            enrollmentArchiveMapper.updateById(entity);
        }
        return entity.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteEnrollmentArchive(Long id) {
        EduEnrollmentArchiveDO entity = require(enrollmentArchiveMapper.selectById(id), "升学档案不存在");
        checkSchool(entity.getSchoolId());
        enrollmentArchiveItemMapper.physicalDeleteByArchiveId(id);
        enrollmentArchiveMapper.physicalDeleteById(id);
    }

    /** 从已发布考试的总分和排名快照重建档案明细。 */
    @Transactional(rollbackFor = Exception.class)
    public EduEnrollmentArchiveDO refreshEnrollmentArchive(Long id) {
        EduEnrollmentArchiveDO archive = getEnrollmentArchive(id);
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        Long schoolId = archive.getSchoolId();
        List<Map<String, Object>> exams = jdbcTemplate.queryForList("""
                SELECT ts.exam_id, ts.total_score, e.exam_name, e.exam_type
                FROM edu_exam_total_score ts
                JOIN edu_exam e ON e.id = ts.exam_id AND e.deleted = 0
                WHERE ts.tenant_id = ? AND ts.school_id = ? AND ts.student_id = ?
                  AND ts.deleted = 0 AND e.publish_status = 1
                ORDER BY e.start_date IS NULL, e.start_date DESC, e.id DESC
                LIMIT 10
                """, tenantId, schoolId, archive.getStudentId());
        enrollmentArchiveItemMapper.deleteByArchiveId(id);
        for (Map<String, Object> exam : exams) {
            Long examId = ((Number) exam.get("exam_id")).longValue();
            Map<Integer, Integer> ranks = new HashMap<>();
            jdbcTemplate.query("""
                    SELECT rank_scope, rank_no FROM edu_exam_rank_snapshot
                    WHERE tenant_id = ? AND school_id = ? AND exam_id = ? AND student_id = ?
                      AND subject_id = 0 AND rank_type = 2 AND deleted = 0
                    """, rs -> {
                ranks.put(rs.getInt("rank_scope"), rs.getInt("rank_no"));
            }, tenantId, schoolId, examId, archive.getStudentId());
            List<Map<String, Object>> subjects = jdbcTemplate.queryForList("""
                    SELECT subject_id, final_score FROM edu_exam_score
                    WHERE tenant_id = ? AND school_id = ? AND exam_id = ? AND student_id = ?
                      AND deleted = 0
                    ORDER BY subject_id
                    """, tenantId, schoolId, examId, archive.getStudentId());
            EduEnrollmentArchiveItemDO item = new EduEnrollmentArchiveItemDO();
            item.setSchoolId(schoolId);
            item.setArchiveId(id);
            item.setExamId(examId);
            item.setExamName(String.valueOf(exam.get("exam_name")));
            item.setExamType(((Number) exam.get("exam_type")).intValue());
            item.setSubjectId(0L);
            item.setScoreValue(new BigDecimal(String.valueOf(exam.get("total_score"))));
            item.setClassRankNo(ranks.getOrDefault(1, 0));
            item.setGradeRankNo(ranks.getOrDefault(2, 0));
            item.setSnapshotJson(JsonUtils.toJsonString(Map.of("subjects", subjects)));
            enrollmentArchiveItemMapper.insert(item);
        }
        EduEnrollmentArchiveDO update = new EduEnrollmentArchiveDO();
        update.setId(id);
        if (exams.isEmpty()) {
            update.setLatestExamId(0L);
            update.setLatestTotalScore(BigDecimal.ZERO);
            update.setLatestClassRank(0);
            update.setLatestGradeRank(0);
        } else {
            Map<String, Object> latest = exams.get(0);
            Long latestExamId = ((Number) latest.get("exam_id")).longValue();
            Map<Integer, Integer> ranks = new HashMap<>();
            jdbcTemplate.query("""
                    SELECT rank_scope, rank_no FROM edu_exam_rank_snapshot
                    WHERE tenant_id = ? AND school_id = ? AND exam_id = ? AND student_id = ?
                      AND subject_id = 0 AND rank_type = 2 AND deleted = 0
                    """, rs -> {
                ranks.put(rs.getInt("rank_scope"), rs.getInt("rank_no"));
            }, tenantId, schoolId, latestExamId, archive.getStudentId());
            update.setLatestExamId(latestExamId);
            update.setLatestTotalScore(new BigDecimal(String.valueOf(latest.get("total_score"))));
            update.setLatestClassRank(ranks.getOrDefault(1, 0));
            update.setLatestGradeRank(ranks.getOrDefault(2, 0));
        }
        enrollmentArchiveMapper.updateById(update);
        return getEnrollmentArchive(id);
    }

    // ==================== 公共 ====================

    private Long currentSchoolId() {
        Long schoolId = managementService.getCurrentSchoolId();
        if (schoolId == null) {
            throw new ServiceException(403, "当前账号没有可用的学校范围");
        }
        return schoolId;
    }

    private void checkSchool(Long schoolId) {
        if (!Objects.equals(schoolId, currentSchoolId())) {
            throw new ServiceException(403, "无权访问其他学校的数据");
        }
    }

    private <T> T require(T value, String message) {
        if (value == null) {
            throw new ServiceException(404, message);
        }
        return value;
    }
}
