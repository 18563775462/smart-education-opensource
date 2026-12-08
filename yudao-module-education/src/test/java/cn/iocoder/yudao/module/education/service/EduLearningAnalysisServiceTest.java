package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class EduLearningAnalysisServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduLearningAnalysisService service;
    @Mock private EduManagementService managementService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduExamMapper examMapper;
    @Mock private EduExamScoreMapper scoreMapper;
    @Mock private EduExamSubjectMapper examSubjectMapper;
    @Mock private EduSemesterMapper semesterMapper;
    @Mock private EduSubjectMapper subjectMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduClassMapper classMapper;
    @Mock private EduGradeMapper gradeMapper;

    @BeforeAll
    static void registerMapperMetadata() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "learning-analysis-test");
        TableInfoHelper.initTableInfo(assistant, EduExamDO.class);
        TableInfoHelper.initTableInfo(assistant, EduExamScoreDO.class);
    }

    @Test
    void classAnalysisShouldNormalizeScoresAndExcludeAbsenceFromRates() {
        EduLearningAnalysisReqVO request = new EduLearningAnalysisReqVO();
        request.setScopeType("CLASS");
        request.setScopeId(3L);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(false));
        when(classMapper.selectById(3L)).thenReturn(new EduClassDO().setId(3L).setCampusId(1L)
                .setGradeId(2L).setName("一年级一班"));
        EduExamDO exam = new EduExamDO().setId(10L).setSchoolId(7L).setSemesterId(1L)
                .setName("期中考试").setStartDate(LocalDate.of(2026, 5, 10)).setGradeId(2L)
                .setClassId(3L).setSubjectId(4L);
        when(examMapper.selectList(any())).thenReturn(List.of(exam));
        when(scoreMapper.selectList(any())).thenReturn(List.of(
                score(20L, 11L, false, "90"), score(21L, 12L, false, "60"),
                score(22L, 13L, true, "0")));
        when(examSubjectMapper.selectBatchIds(any())).thenReturn(List.of(new EduExamSubjectDO().setId(30L)
                .setFullScore(new BigDecimal("100")).setPassScore(new BigDecimal("60"))));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(new EduSubjectDO().setId(4L).setName("数学")));
        when(studentMapper.selectBatchIds(any())).thenReturn(List.of(
                student(11L, "张三"), student(12L, "李四"), student(13L, "王五")));

        var result = service.analyze(request);

        assertThat(result.overview().scoreCount()).isEqualTo(3);
        assertThat(result.overview().absentCount()).isEqualTo(1);
        assertThat(result.overview().averageRate()).isEqualByComparingTo("75.00");
        assertThat(result.overview().passRate()).isEqualByComparingTo("100.00");
        assertThat(result.overview().excellentRate()).isEqualByComparingTo("50.00");
        assertThat(result.subjects()).singleElement().satisfies(item -> {
            assertThat(item.subjectName()).isEqualTo("数学");
            assertThat(item.averageScore()).isEqualByComparingTo("75.00");
        });
    }

    private static EduExamScoreDO score(Long id, Long studentId, boolean absent, String score) {
        return new EduExamScoreDO().setId(id).setSchoolId(7L).setExamId(10L).setExamSubjectId(30L)
                .setStudentId(studentId).setGradeId(2L).setClassId(3L).setSubjectId(4L)
                .setAbsentFlag(absent).setScore(new BigDecimal(score));
    }

    private static EduStudentDO student(Long id, String name) {
        return new EduStudentDO().setId(id).setStudentNo("S" + id).setName(name);
    }
}
