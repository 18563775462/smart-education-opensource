package cn.iocoder.yudao.module.education.service;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamPaperQuestionDO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.Objects;

/** Reuse the caller's RR snapshot; never request a second pool connection while holding locks. */
@Service
public class EduExamPracticeSnapshotReader {
    @Resource private EduQuestionBankService questionBankService;
    @Resource private EduExamQuestionSnapshotService snapshotService;
    @Transactional(propagation=Propagation.MANDATORY)
    public EduExamPracticeService.Frozen capture(Long id,Long school,Long subject,Long grade,Long knowledge,Long paper) {
        var question=questionBankService.getQuestion(id);
        if(!Objects.equals(question.getSchoolId(),school)||!Objects.equals(question.getSubjectId(),subject)
                ||!Objects.equals(question.getGradeId(),grade)||!Objects.equals(question.getStatus(),0)||!Objects.equals(question.getAuditStatus(),2)
                ||question.getDefaultScore()==null||question.getDefaultScore().signum()<=0||question.getDefaultScore().scale()>2
                ||question.getKnowledgeRelations()==null||question.getKnowledgeRelations().stream().noneMatch(k->Objects.equals(k.getKnowledgePointId(),knowledge)))
            throw new cn.iocoder.yudao.framework.common.exception.ServiceException(403,"题目不在当前授权学校、学科年级和知识点范围内，或已停用/未通过审核");
        var item=new EduExamPaperQuestionDO().setSchoolId(school).setPaperId(paper).setQuestionId(id);
        snapshotService.capture(item,question);
        return new EduExamPracticeService.Frozen(id,question.getDefaultScore(),item.getSnapshotJson(),item.getSnapshotHash());
    }
}
