package cn.iocoder.yudao.module.ai.service.education;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static java.util.Map.entry;

/** Agent 工具目录的功能权限。业务接口仍校验对象范围和具体操作权限。 */
final class EducationAgentV2StaffTools {

    private static final Map<List<String>, List<String>> GRANTS = Map.ofEntries(
            // 知识、公开心理指导和本人任教关系由各自的服务限定可见范围。
            entry(List.of("edu:agent:use"), List.of(
                    "education_search_school_knowledge", "education_query_teaching_materials",
                    "education_search_psych_guidance", "education_search_psych_guidance_rag",
                    "education_query_my_teaching", "education_analyze_my_teaching_class")),
            entry(List.of("edu:analysis:learning-plan:query"), List.of("education_query_staff_learning_plans")),
            entry(List.of("edu:analysis:learning-plan:query", "edu:analysis:learning-plan:create",
                    "edu:analysis:learning-plan:update"), List.of("education_query_learning_plan_students")),
            entry(List.of("edu:analysis:learning-plan:create"), List.of("education_propose_learning_plan_create")),
            entry(List.of("edu:analysis:wrong-question:query"), List.of("education_query_staff_wrong_questions")),
            entry(List.of("edu:analysis:performance:query"), List.of("education_get_my_data_scope")),
            entry(List.of("edu:psych:assessment:query"), List.of("education_query_psych_assessments")),
            entry(List.of("edu:psych:ai-consultation:query"), List.of("education_query_psych_consultations")),
            entry(List.of("edu:psych:warning:query"), List.of("education_query_psych_warnings")),
            entry(List.of("edu:student-development:growth:query"), List.of("education_query_my_growth_records")),
            entry(List.of("edu:student-development:quality:query"), List.of("education_query_my_quality_evaluations")),
            // 目录类型和删除对象走不同业务权限，具体参数由目标接口重新判定。
            entry(List.of("edu:base:campus:query", "edu:base:school-year:query", "edu:base:grade:query",
                    "edu:base:class:query", "edu:base:subject:query"), List.of("education_query_catalog")),
            entry(List.of("edu:whiteboard:delete", "edu:analysis:learning-plan:delete"),
                    List.of("education_propose_delete")),
            entry(List.of("hrm:employee:query", "edu:base:teacher-profile:create"),
                    List.of("education_query_hrm_employees")),
            entry(List.of("edu:whiteboard:query"), List.of("education_query_whiteboards")),
            entry(List.of("edu:schedule:timetable:query"), List.of("education_query_course_schedules")),
            entry(List.of("edu:schedule:timetable:create"), List.of("education_propose_course_schedule")),
            entry(List.of("edu:base:class-teacher-rel:query"), List.of("education_query_teaching_assignments")),
            entry(List.of("edu:base:teacher-profile:query"), List.of("education_query_teachers")),
            entry(List.of("edu:base:teacher-profile:create"), List.of("education_propose_teacher_create")),
            entry(List.of("edu:base:student-profile:query"), List.of("education_query_students")),
            entry(List.of("edu:base:student-profile:create"), List.of("education_propose_student_create")),
            entry(List.of("edu:base:student-profile:create", "edu:base:student-profile:update"),
                    List.of("education_propose_student_save")),
            entry(List.of("edu:exam:exam:query"), List.of("education_query_exams")),
            entry(List.of("edu:exam:exam:create"), List.of("education_propose_exam_create")),
            entry(List.of("edu:exam:exam:create", "edu:exam:exam:update"), List.of("education_propose_exam_save")),
            entry(List.of("edu:exam:score:query"), List.of(
                    "education_query_exam_scores", "education_query_score_entry_students",
                    "education_query_scan_tasks", "education_query_grading_job", "education_propose_grading_job_start")),
            entry(List.of("edu:exam:score:create"), List.of("education_propose_exam_paper_blueprint_generate")),
            entry(List.of("edu:exam:score:create", "edu:exam:score:update"),
                    List.of("education_propose_score_batch_save", "education_propose_exam_paper_save")),
            entry(List.of("edu:analysis:question-bank:query"),
                    List.of("education_query_question_banks", "education_query_questions")),
            entry(List.of("edu:analysis:knowledge-point:query"), List.of("education_query_knowledge_points")),
            entry(List.of("edu:analysis:question-bank:create"),
                    List.of("education_propose_question_bank_create", "education_propose_questions_batch_save")),
            entry(List.of("edu:analysis:question-bank:create", "edu:analysis:question-bank:update"),
                    List.of("education_propose_question_bank_save", "education_propose_question_save")),
            entry(List.of("edu:homework:query"), List.of("education_query_homeworks", "education_query_homework_submissions")),
            entry(List.of("edu:homework:grade"), List.of("education_preview_homework_ai_grade", "education_propose_homework_grade")),
            entry(List.of("edu:exam:room:query"), List.of("education_query_exam_rooms")),
            entry(List.of("edu:exam:room:create"), List.of("education_propose_exam_room_create")),
            entry(List.of("edu:exam:room:create", "edu:exam:room:update"), List.of("education_propose_exam_room_save")),
            entry(List.of("edu:exam:room:generate"), List.of("education_propose_exam_seats_generate"))
    );

    private EducationAgentV2StaffTools() {
    }

    static Set<String> allowedTools(Predicate<String> hasPermission) {
        Map<String, Boolean> permissions = new HashMap<>();
        Set<String> result = new HashSet<>();
        GRANTS.forEach((required, tools) -> {
            if (required.stream().anyMatch(permission -> permissions.computeIfAbsent(permission, hasPermission::test))) {
                result.addAll(tools);
            }
        });
        return result;
    }
}
