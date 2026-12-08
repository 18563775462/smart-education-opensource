package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGuardianDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentGuardianDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamScoreMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduMobileMessageMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentGuardianMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.EXAM_NOT_EXISTS;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.SCORE_NOTICE_NOT_READY;

/** 成绩录入完成后，由全校数据管理员显式通知学生及当前绑定的家长。 */
@Service
public class EduExamScoreNoticeService {
    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduAssessmentService assessmentService;
    @Resource private EduExamMapper examMapper;
    @Resource private EduExamScoreMapper scoreMapper;
    @Resource private EduStudentGuardianMapper relationMapper;
    @Resource private EduGuardianMapper guardianMapper;
    @Resource private EduMobileMessageMapper messageMapper;
    @Resource private EduMobileMessageService messageService;

    /** 返回 false 表示该考试已通知过；不重发、不泄露成绩到消息正文。 */
    @Transactional(rollbackFor = Exception.class)
    public boolean publish(Long examId) {
        dataScopeService.checkSchoolWide();
        EduExamDO exam = managementService.getExam(examId);
        Long lockedId = examMapper.lockForScoreNotice(examId, exam.getSchoolId(),
                TenantContextHolder.getRequiredTenantId());
        if (lockedId == null) throw exception(EXAM_NOT_EXISTS);
        if (messageMapper.hasScorePublishedNotice(examId)) return false;
        if (!Objects.equals(exam.getStatus(), 1)) {
            throw exception(SCORE_NOTICE_NOT_READY, "请先发布考试安排");
        }

        List<EduStudentDO> students = assessmentService.getScoreEntryStudents(examId);
        if (students.isEmpty()) throw exception(SCORE_NOTICE_NOT_READY, "考试范围内没有在读学生");
        List<EduExamScoreDO> scores = scoreMapper.selectList(examId, exam.getSubjectId());
        Set<Long> completeStudentIds = scores.stream()
                .filter(row -> row.getStudentId() != null)
                .filter(row -> row.getScore() != null || Boolean.TRUE.equals(row.getAbsentFlag()))
                .map(EduExamScoreDO::getStudentId).collect(Collectors.toSet());
        if (students.stream().anyMatch(student -> !completeStudentIds.contains(student.getId()))) {
            throw exception(SCORE_NOTICE_NOT_READY, "考试范围内仍有学生未录入成绩或缺考状态");
        }

        List<Long> studentIds = students.stream().map(EduStudentDO::getId).toList();
        List<EduStudentGuardianDO> activeRelations = relationMapper.selectListByStudentIds(studentIds).stream()
                .filter(item -> item.getBindStatus() == null || Objects.equals(item.getBindStatus(), 1))
                .toList();
        Set<Long> guardianIds = activeRelations.stream().map(EduStudentGuardianDO::getGuardianId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, EduGuardianDO> guardians = guardianIds.isEmpty() ? Map.of() :
                guardianMapper.selectBatchIds(guardianIds).stream()
                        .collect(Collectors.toMap(EduGuardianDO::getId, Function.identity()));
        Map<Long, List<EduStudentGuardianDO>> relationsByStudent = new HashMap<>();
        for (EduStudentGuardianDO relation : activeRelations) {
            relationsByStudent.computeIfAbsent(relation.getStudentId(), ignored -> new ArrayList<>()).add(relation);
        }

        boolean delivered = false;
        for (EduStudentDO student : students) {
            Set<Long> recipients = new LinkedHashSet<>();
            if (student.getUserId() != null) recipients.add(student.getUserId());
            for (EduStudentGuardianDO relation : relationsByStudent.getOrDefault(student.getId(), List.of())) {
                EduGuardianDO guardian = guardians.get(relation.getGuardianId());
                if (guardian != null && guardian.getUserId() != null) recipients.add(guardian.getUserId());
            }
            if (recipients.isEmpty()) continue;
            messageService.send(recipients, "SCORE_PUBLISHED", "EXAM", examId,
                    "考试成绩已发布", student.getName() + "的《" + exam.getName() + "》成绩已发布，请查看成绩详情。");
            delivered = true;
        }
        if (!delivered) throw exception(SCORE_NOTICE_NOT_READY, "学生及家长均未开通可接收消息的账号");
        return true;
    }
}
