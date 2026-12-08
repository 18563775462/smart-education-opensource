package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;

import java.util.*;

/** SQL predicates shared by extension lists and mutations; JDBC has no MyBatis row interceptor. */
final class EduExtendedScopePolicy {
    record Predicate(String sql, List<Object> args) {}

    private EduExtendedScopePolicy() {}

    static Predicate scoped(String resource, EduDataScope scope, Set<Long> bureauIds) {
        List<Object> args = new ArrayList<>();
        String sql;
        if (isBureau(resource)) {
            sql = in("r.bureau_id", bureauIds, args);
        } else {
            args.add(scope.getTenantId());
            args.add(scope.getSchoolId());
            sql = "r.tenant_id=? AND " + (resource.equals("school-supervision") ? "r.id" : "r.school_id") + "=?";
            sql += switch (resource) {
                case "classroom-monitor" -> " AND " + classroom("r", scope, args);
                case "home-monitor" -> " AND " + home("r", scope, args);
                case "teacher-development-record" -> " AND " + teacher("r.teacher_id", "r", scope, args);
                case "supervision-check-record", "compliance-audit" -> " AND " + businessTarget(scope, args);
                // Training has no location or attendee scope in the existing schema: school-shared metadata.
                case "teacher-training", "school-supervision" -> "";
                default -> throw new IllegalArgumentException("未知扩展资源");
            };
            if (resource.equals("supervision-check-record")) {
                sql += " AND EXISTS (SELECT 1 FROM edu_supervision_check_task task JOIN edu_school school"
                        + " ON school.bureau_id=task.bureau_id WHERE task.id=r.check_task_id AND task.deleted=0"
                        + " AND school.id=r.school_id AND school.tenant_id=r.tenant_id AND school.deleted=0)";
            }
        }
        return new Predicate(sql + " AND r.deleted=0", List.copyOf(args));
    }

    static boolean isBureau(String resource) {
        return Set.of("supervision-notice", "school-report-task", "supervision-check-task").contains(resource);
    }

    /** All identifiers are fixed in code. Runtime identifiers and scope members are bound parameters. */
    static String in(String column, Collection<Long> ids, List<Object> args) {
        if (ids.isEmpty()) return "1=0";
        List<Long> sorted = ids.stream().filter(Objects::nonNull).distinct().sorted().toList();
        if (sorted.isEmpty()) return "1=0";
        args.addAll(sorted);
        return column + " IN (" + String.join(",", Collections.nCopies(sorted.size(), "?")) + ")";
    }

    private static String classroom(String row, EduDataScope scope, List<Object> args) {
        return "EXISTS (SELECT 1 FROM edu_class c JOIN edu_grade g ON g.id=c.grade_id"
                + " AND g.campus_id=c.campus_id AND g.school_id=c.school_id AND g.tenant_id=c.tenant_id AND g.deleted=0"
                + " JOIN edu_campus campus ON campus.id=c.campus_id AND campus.school_id=c.school_id"
                + " AND campus.tenant_id=c.tenant_id AND campus.deleted=0"
                + " JOIN edu_subject subject ON subject.id=" + row + ".subject_id AND subject.school_id=c.school_id"
                + " AND subject.tenant_id=c.tenant_id AND subject.deleted=0"
                + " JOIN edu_teacher_profile teacher ON teacher.id=" + row + ".teacher_id"
                + " AND teacher.school_id=c.school_id AND teacher.tenant_id=c.tenant_id AND teacher.deleted=0"
                + " WHERE c.id=" + row + ".class_id AND c.campus_id=" + row + ".campus_id AND c.grade_id=" + row + ".grade_id"
                + " AND c.tenant_id=" + row + ".tenant_id AND c.school_id=" + row + ".school_id AND c.deleted=0"
                + " AND (" + location("c", row + ".subject_id", scope, args) + "))";
    }

    private static String home(String row, EduDataScope scope, List<Object> args) {
        return "EXISTS (SELECT 1 FROM edu_student_profile s JOIN edu_class c ON c.id=s.class_id"
                + " AND c.tenant_id=s.tenant_id AND c.school_id=s.school_id AND c.campus_id=s.campus_id"
                + " AND c.grade_id=s.grade_id AND c.deleted=0"
                + " JOIN edu_subject subject ON subject.id=" + row + ".subject_id AND subject.school_id=s.school_id"
                + " AND subject.tenant_id=s.tenant_id AND subject.deleted=0"
                + " WHERE s.id=" + row + ".student_id AND s.tenant_id=" + row + ".tenant_id"
                + " AND s.school_id=" + row + ".school_id AND s.deleted=0 AND ("
                + location("c", row + ".subject_id", scope, args) + ")"
                + " AND (" + row + ".plan_id IS NULL OR EXISTS (SELECT 1 FROM edu_learning_plan plan"
                + " WHERE plan.id=" + row + ".plan_id AND plan.student_id=s.id AND plan.target_subject_id=" + row + ".subject_id"
                + " AND plan.tenant_id=s.tenant_id AND plan.school_id=s.school_id AND plan.deleted=0)))";
    }

    private static String location(String clazz, String subject, EduDataScope scope, List<Object> args) {
        if (scope.isAllSchool()) return "1=1";
        List<String> choices = new ArrayList<>();
        choices.add(in(clazz + ".campus_id", scope.getManagedCampusIds(), args));
        choices.add(in(clazz + ".grade_id", scope.getManagedGradeIds(), args));
        choices.add(in(clazz + ".id", scope.getManagedClassIds(), args));
        choices.add(in(subject, scope.getManagedSubjectIds(), args));
        // Each real pair is kept intact; unrelated subject/class directory sets are never multiplied.
        scope.getTeachingSubjectClassPairs().stream()
                .sorted(Comparator.comparing(EduDataScope.SubjectClassPair::classId)
                        .thenComparing(EduDataScope.SubjectClassPair::subjectId))
                .forEach(pair -> {
                    choices.add("(" + clazz + ".id=? AND " + subject + "=?)");
                    args.add(pair.classId()); args.add(pair.subjectId());
                });
        return String.join(" OR ", choices);
    }

    private static String teacher(String id, String row, EduDataScope scope, List<Object> args) {
        Set<Long> ids = new HashSet<>(scope.getTeacherIds());
        // Directory references allow choosing/displaying a teacher; they do not
        // grant access to that teacher's private development record.
        String allowed = scope.isAllSchool() ? "1=1" : in("teacher.id", ids, args);
        return "EXISTS (SELECT 1 FROM edu_teacher_profile teacher WHERE teacher.id=" + id
                + " AND teacher.tenant_id=" + row + ".tenant_id AND teacher.school_id=" + row + ".school_id"
                + " AND teacher.deleted=0 AND (" + allowed + "))";
    }

    private static String businessTarget(EduDataScope scope, List<Object> args) {
        List<String> choices = new ArrayList<>();
        choices.add("(r.biz_type IN ('classroom-monitor','edu_classroom_monitor') AND EXISTS (SELECT 1 FROM"
                + " edu_classroom_monitor target WHERE target.id=r.biz_id AND target.tenant_id=r.tenant_id"
                + " AND target.school_id=r.school_id AND target.deleted=0 AND " + classroom("target", scope, args) + "))");
        choices.add("(r.biz_type IN ('home-monitor','edu_home_monitor') AND EXISTS (SELECT 1 FROM"
                + " edu_home_monitor target WHERE target.id=r.biz_id AND target.tenant_id=r.tenant_id"
                + " AND target.school_id=r.school_id AND target.deleted=0 AND " + home("target", scope, args) + "))");
        choices.add("(r.biz_type IN ('teacher-development-record','edu_teacher_development_record') AND EXISTS (SELECT 1 FROM"
                + " edu_teacher_development_record target WHERE target.id=r.biz_id AND target.tenant_id=r.tenant_id"
                + " AND target.school_id=r.school_id AND target.deleted=0 AND " + teacher("target.teacher_id", "target", scope, args) + "))");
        if (scope.isAllSchool()) {
            choices.add("(r.biz_type IN ('teacher-training','edu_teacher_training') AND EXISTS (SELECT 1 FROM"
                    + " edu_teacher_training target WHERE target.id=r.biz_id AND target.tenant_id=r.tenant_id"
                    + " AND target.school_id=r.school_id AND target.deleted=0))");
        }
        return "(" + String.join(" OR ", choices) + ")";
    }
}
