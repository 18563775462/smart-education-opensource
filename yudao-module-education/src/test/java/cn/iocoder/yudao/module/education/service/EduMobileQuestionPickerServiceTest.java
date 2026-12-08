package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionBankPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduMobileQuestionPickerServiceTest extends BaseMockitoUnitTest {
    @InjectMocks private EduMobileQuestionPickerService service;
    @Mock private EduMobileIdentityService identityService;
    @Mock private EduClassMapper classMapper;
    @Mock private EduQuestionBankService questionBankService;

    @Test
    void banksAreRestrictedToCurrentTeachingClassSubjectAndGrade() {
        EduClassDO clazz = new EduClassDO();
        clazz.setGradeId(7L);
        when(classMapper.selectById(12L)).thenReturn(clazz);
        when(questionBankService.getQuestionBankPage(any())).thenReturn(PageResult.empty());

        service.banks(12L, 8L, 2, 20);

        verify(identityService).requireTeacherScope(12L, 8L);
        ArgumentCaptor<EduQuestionBankPageReqVO> request =
                ArgumentCaptor.forClass(EduQuestionBankPageReqVO.class);
        verify(questionBankService).getQuestionBankPage(request.capture());
        assertThat(request.getValue().getSubjectId()).isEqualTo(8L);
        assertThat(request.getValue().getGradeId()).isEqualTo(7L);
        assertThat(request.getValue().getStatus()).isZero();
        assertThat(request.getValue().getPageNo()).isEqualTo(2);
    }

    @Test
    void questionBankFromAnotherSubjectIsRejectedBeforeQuestionQuery() {
        EduClassDO clazz = new EduClassDO();
        clazz.setGradeId(7L);
        EduQuestionBankDO bank = new EduQuestionBankDO();
        bank.setSubjectId(9L);
        bank.setGradeId(7L);
        bank.setStatus(0);
        when(classMapper.selectById(12L)).thenReturn(clazz);
        when(questionBankService.getQuestionBank(30L)).thenReturn(bank);

        assertThrows(ServiceException.class,
                () -> service.questions(12L, 8L, 30L, 1, 20, null));
        verify(identityService).requireTeacherScope(12L, 8L);
        verify(questionBankService, never()).getQuestionPage(any(EduQuestionPageReqVO.class));
    }
}
