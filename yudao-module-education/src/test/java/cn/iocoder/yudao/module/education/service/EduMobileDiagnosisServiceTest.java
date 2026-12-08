package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileClassDiagnosisRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduClassDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduClassMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EduMobileDiagnosisServiceTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, EduWrongQuestionDO.class);
    }

    @Test
    void classDiagnosisAggregatesKnowledgePointsAndStudents() {
        EduMobileDiagnosisService service = new EduMobileDiagnosisService();
        EduClassMapper classMapper = mock(EduClassMapper.class);
        EduSubjectMapper subjectMapper = mock(EduSubjectMapper.class);
        EduStudentMapper studentMapper = mock(EduStudentMapper.class);
        EduWrongQuestionMapper wrongQuestionMapper = mock(EduWrongQuestionMapper.class);
        EduQuestionKnowledgeRelMapper relationMapper = mock(EduQuestionKnowledgeRelMapper.class);
        EduKnowledgePointMapper pointMapper = mock(EduKnowledgePointMapper.class);
        ReflectionTestUtils.setField(service, "classMapper", classMapper);
        ReflectionTestUtils.setField(service, "subjectMapper", subjectMapper);
        ReflectionTestUtils.setField(service, "studentMapper", studentMapper);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongQuestionMapper);
        ReflectionTestUtils.setField(service, "knowledgeRelMapper", relationMapper);
        ReflectionTestUtils.setField(service, "knowledgePointMapper", pointMapper);

        when(classMapper.selectById(30L)).thenReturn(new EduClassDO().setId(30L)
                .setSchoolId(7L).setGradeId(20L).setName("一班"));
        when(subjectMapper.selectById(300L)).thenReturn(new EduSubjectDO().setId(300L)
                .setSchoolId(7L).setName("数学").setStatus(0));
        when(studentMapper.selectListByClassIds(List.of(30L))).thenReturn(List.of(
                new EduStudentDO().setId(1L).setSchoolId(7L).setClassId(30L)
                        .setStatus(0).setName("张三").setStudentNo("S001"),
                new EduStudentDO().setId(2L).setSchoolId(7L).setClassId(30L)
                        .setStatus(0).setName("李四").setStudentNo("S002")));
        when(wrongQuestionMapper.selectList(any())).thenReturn(List.of(
                wrong(1L, 10L, 2), wrong(2L, 11L, 1)));
        when(relationMapper.selectListByQuestionIds(any())).thenReturn(List.of(
                relation(10L, 100L), relation(11L, 100L)));
        when(pointMapper.selectBatchIds(any())).thenReturn(List.of(
                new EduKnowledgePointDO().setId(100L).setSchoolId(7L).setGradeId(20L)
                        .setSubjectId(300L).setStatus(0).setName("一元一次方程")));

        EduMobileClassDiagnosisRespVO result = service.getClassDiagnosis(30L, 300L);

        assertThat(result.getTotalWrongCount()).isEqualTo(3L);
        assertThat(result.getStudentCount()).isEqualTo(2);
        assertThat(result.getQuestionCount()).isEqualTo(2);
        assertThat(result.getKnowledgePoints()).hasSize(1);
        assertThat(result.getKnowledgePoints().get(0).getName()).isEqualTo("一元一次方程");
        assertThat(result.getKnowledgePoints().get(0).getWrongCount()).isEqualTo(3L);
        assertThat(result.getStudents()).hasSize(2);
    }

    private static EduWrongQuestionDO wrong(Long studentId, Long questionId, int count) {
        return new EduWrongQuestionDO().setSchoolId(7L).setStudentId(studentId)
                .setQuestionId(questionId).setClassId(30L).setGradeId(20L)
                .setSubjectId(300L).setWrongCount(count).setLastWrongTime(LocalDateTime.now());
    }

    private static EduQuestionKnowledgeRelDO relation(Long questionId, Long pointId) {
        return new EduQuestionKnowledgeRelDO().setSchoolId(7L)
                .setQuestionId(questionId).setKnowledgePointId(pointId);
    }
}
