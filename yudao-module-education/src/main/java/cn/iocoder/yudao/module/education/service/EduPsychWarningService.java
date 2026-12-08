package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningHandleReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningHandleLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningHandleLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_WARNING_NOT_EXISTS;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.PSYCH_WARNING_STATUS_INVALID;

/** 心理预警只允许状态流转并完整留痕，不提供物理或逻辑删除入口。 */
@Service
public class EduPsychWarningService {

    @Resource private EduPsychWarningMapper warningMapper;
    @Resource private EduPsychWarningHandleLogMapper handleLogMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;

    public PageResult<EduPsychWarningRespVO> getPage(EduPsychWarningPageReqVO reqVO) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        PageResult<EduPsychWarningDO> page = warningMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), scope.isAllSchool(), scope.getStudentIds());
        Map<Long, EduStudentDO> students = studentMapper.selectBatchIds(page.getList().stream()
                        .map(EduPsychWarningDO::getStudentId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(EduStudentDO::getId, Function.identity()));
        return new PageResult<>(page.getList().stream().map(item -> toResp(item,
                students.get(item.getStudentId()))).toList(), page.getTotal());
    }

    public EduPsychWarningRespVO get(Long id) {
        EduPsychWarningDO warning = validateReadable(id);
        EduPsychWarningRespVO response = toResp(warning, studentMapper.selectById(warning.getStudentId()));
        response.setHandleLogs(handleLogMapper.selectByWarningId(id));
        return response;
    }

    @Transactional(rollbackFor = Exception.class)
    public void handle(EduPsychWarningHandleReqVO reqVO) {
        EduPsychWarningDO warning = validateReadable(reqVO.getId());
        int before = warning.getWarningStatus() == null ? 0 : warning.getWarningStatus();
        if (before == 2 || before == 0 && reqVO.getStatus() == 2 || before < 0 || before > 2) {
            throw exception(PSYCH_WARNING_STATUS_INVALID);
        }
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        LocalDateTime now = LocalDateTime.now();
        EduPsychWarningDO update = new EduPsychWarningDO();
        update.setId(warning.getId());
        update.setWarningStatus(reqVO.getStatus());
        update.setFollowUserId(userId);
        if (reqVO.getStatus() == 1) update.setFollowTime(now);
        if (reqVO.getStatus() == 2) update.setCloseTime(now);
        warningMapper.updateById(update);

        EduPsychWarningHandleLogDO log = new EduPsychWarningHandleLogDO();
        log.setTenantId(TenantContextHolder.getRequiredTenantId());
        log.setSchoolId(warning.getSchoolId());
        log.setWarningId(warning.getId());
        log.setOperatorUserId(userId);
        log.setBeforeStatus(before);
        log.setAfterStatus(reqVO.getStatus());
        log.setHandleRemark(reqVO.getRemark().trim());
        log.setHandleTime(now);
        handleLogMapper.insert(log);
    }

    private EduPsychWarningDO validateReadable(Long id) {
        EduPsychWarningDO warning = id == null ? null : warningMapper.selectById(id);
        if (warning == null || !Objects.equals(warning.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(PSYCH_WARNING_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && !scope.getStudentIds().contains(warning.getStudentId())) {
            throw exception(PSYCH_WARNING_NOT_EXISTS);
        }
        return warning;
    }

    private EduPsychWarningRespVO toResp(EduPsychWarningDO source, EduStudentDO student) {
        EduPsychWarningRespVO target = new EduPsychWarningRespVO();
        target.setId(source.getId()); target.setStudentId(source.getStudentId());
        target.setStudentName(student == null ? "已删除学生" : student.getName());
        target.setStudentNo(student == null ? "" : student.getStudentNo());
        target.setSourceType(source.getSourceType()); target.setSourceId(source.getSourceId());
        target.setWarningLevel(source.getWarningLevel()); target.setWarningReason(source.getWarningReason());
        target.setWarningStatus(source.getWarningStatus()); target.setFollowUserId(source.getFollowUserId());
        target.setFollowTime(source.getFollowTime()); target.setCloseTime(source.getCloseTime());
        return target;
    }
}
