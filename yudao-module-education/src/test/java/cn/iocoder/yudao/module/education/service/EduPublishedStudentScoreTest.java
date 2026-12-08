package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EduPublishedStudentScoreTest {
    @Test
    void changedClassDoesNotHideOwnHistoricalScoresAndOnlyPublishedReferencesReachPageQuery() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), EduExamDO.class);
        var service = new EduAssessmentService();
        var management = mock(EduManagementService.class);
        var students = mock(EduStudentMapper.class);
        var scores = mock(EduExamScoreMapper.class);
        var exams = mock(EduExamMapper.class);
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "scoreMapper", scores);
        ReflectionTestUtils.setField(service, "examMapper", exams);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(students.selectById(101L)).thenReturn(new EduStudentDO().setId(101L).setSchoolId(7L)
                .setGradeId(999L).setClassId(888L));
        when(scores.selectListByStudentId(101L)).thenReturn(List.of(
                new EduExamScoreDO().setStudentId(101L).setSchoolId(7L).setExamId(10L).setGradeId(1L).setClassId(2L),
                new EduExamScoreDO().setStudentId(101L).setSchoolId(7L).setExamId(11L)));
        when(exams.selectList(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenAnswer(invocation -> {
            LambdaQueryWrapper<EduExamDO> query = invocation.getArgument(0);
            assertThat(query.getSqlSegment()).contains("publish_status", "school_id", "id IN")
                    .doesNotContain("grade_id", "class_id");
            assertThat(query.getParamNameValuePairs().values()).contains(7L, 10L, 11L, 1);
            return List.of(new EduExamDO().setId(10L)); // 11 未发布
        });
        var req = new EduPageReqVO(); req.setStudentId(101L);
        when(scores.selectPublishedStudentPage(req, List.of(10L))).thenReturn(new PageResult<>(List.of(), 0L));
        service.getPublishedStudentScorePage(req);
        verify(scores).selectPublishedStudentPage(req, List.of(10L));
        verify(scores, never()).selectPage(any(EduPageReqVO.class));
    }
}
