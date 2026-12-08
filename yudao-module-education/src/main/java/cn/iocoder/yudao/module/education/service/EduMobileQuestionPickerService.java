package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionBankPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;

/** 移动端教师选题入口。每次查询都重新校验当前任课关系，不依赖客户端筛选。 */
@Service
public class EduMobileQuestionPickerService {
    @Resource private EduMobileIdentityService identityService;
    @Resource private EduClassMapper classMapper;
    @Resource private EduQuestionBankService questionBankService;

    public PageResult<EduQuestionBankDO> banks(Long classId, Long subjectId, int pageNo, int pageSize) {
        EduClassDO clazz = requireTeachingClass(classId, subjectId);
        EduQuestionBankPageReqVO req = new EduQuestionBankPageReqVO();
        req.setSubjectId(subjectId);
        req.setGradeId(clazz.getGradeId());
        req.setStatus(0);
        req.setPageNo(pageNo);
        req.setPageSize(pageSize);
        return questionBankService.getQuestionBankPage(req);
    }

    public PageResult<EduQuestionDO> questions(Long classId, Long subjectId, Long bankId,
                                                int pageNo, int pageSize, String keyword) {
        EduClassDO clazz = requireTeachingClass(classId, subjectId);
        EduQuestionBankDO bank = questionBankService.getQuestionBank(bankId);
        if (!Objects.equals(bank.getSubjectId(), subjectId)
                || !Objects.equals(bank.getGradeId(), clazz.getGradeId())
                || !Objects.equals(bank.getStatus(), 0)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduQuestionPageReqVO req = new EduQuestionPageReqVO();
        req.setBankId(bankId);
        req.setSubjectId(subjectId);
        req.setGradeId(clazz.getGradeId());
        req.setStatus(0);
        req.setKeyword(keyword);
        req.setPageNo(pageNo);
        req.setPageSize(pageSize);
        return questionBankService.getQuestionPage(req);
    }

    private EduClassDO requireTeachingClass(Long classId, Long subjectId) {
        identityService.requireTeacherScope(classId, subjectId);
        EduClassDO clazz = classMapper.selectById(classId);
        if (clazz == null || clazz.getGradeId() == null) throw exception(DATA_SCOPE_DENIED);
        return clazz;
    }
}
