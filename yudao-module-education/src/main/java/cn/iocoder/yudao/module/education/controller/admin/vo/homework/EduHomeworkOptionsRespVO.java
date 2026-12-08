package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import lombok.Data;

import java.util.List;

@Data
public class EduHomeworkOptionsRespVO {
    private List<SubjectOption> subjects;
    private List<ClassOption> classes;
    private List<AssignmentOption> assignments;

    public record SubjectOption(Long id, String name) { }

    public record ClassOption(Long id, String name, String gradeName, Long gradeId) { }

    public record AssignmentOption(Long subjectId, Long classId) { }
}
