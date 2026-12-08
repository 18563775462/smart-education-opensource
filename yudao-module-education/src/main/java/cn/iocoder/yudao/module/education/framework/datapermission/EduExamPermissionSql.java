package cn.iocoder.yudao.module.education.framework.datapermission;

import net.sf.jsqlparser.expression.Alias;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

/** Self-contained predicates: injected subqueries must not depend on a second permission pass. */
public final class EduExamPermissionSql {
    private EduExamPermissionSql() {}

    public static Expression exam(EduDataScope scope, String table, Alias alias) {
        Names names = new Names(table, alias);
        String e = names.outer;
        return parse(base(scope, e) + " AND (" + examBody(scope, e, names) + ")");
    }

    public static Expression score(EduDataScope scope, String table, Alias alias) {
        Names names = new Names(table, alias);
        String row = names.outer;
        if (!EduExamAccessPolicy.hasIdentity(scope)) return parse("1=0");
        List<String> parts = new ArrayList<>();
        if ("edu_wrong_question".equals(table)) {
            // This row contains cross-exam lifetime counters. Partial-term staff must use
            // a scoped evidence projection, never receive the raw cumulative counters.
            if (scope.isAllSchool()) parts.add("1=1");
            parts.add(in(row + ".subject_id", scope.getManagedSubjectIds()));
            parts.add(in(row + ".student_id", scope.getSelfStudentIds()));
            return parse(base(scope, row) + " AND (" + or(parts) + ")");
        }
        String e = names.fresh("__edu_acl_exam");
        String link = e + ".id=" + row + ".exam_id AND " + sameIdentity(e, row) + " AND " + e + ".deleted=0"
                + " AND (" + e + ".class_id IS NULL OR " + e + ".class_id=" + row + ".class_id)"
                + " AND " + e + ".grade_id=" + row + ".grade_id";
        String subject = row + ".subject_id=" + e + ".subject_id";
        if ("edu_exam_rank_snapshot".equals(table)) subject = "(" + subject + " OR " + row + ".subject_id IS NULL)";
        link += " AND " + subject;
        if (scope.isAllSchool()) parts.add("1=1");
        parts.add("(" + row + ".subject_id=" + e + ".subject_id AND "
                + in(e + ".subject_id", scope.getManagedSubjectIds()) + ")");
        parts.add(managedScoreLocation(scope, e, row, names));
        parts.add(in(row + ".student_id", scope.getSelfStudentIds()));
        parts.add(teaching(scope, e, row, names));
        return parse(base(scope, row) + " AND EXISTS (SELECT 1 FROM edu_exam " + e
                + " WHERE " + link + " AND (" + or(parts) + "))");
    }

    public static Expression examSubject(EduDataScope scope, String table, Alias alias) {
        Names names = new Names(table, alias);
        String e = names.fresh("__edu_acl_exam");
        return parse(base(scope, names.outer) + " AND EXISTS (SELECT 1 FROM edu_exam " + e
                + " WHERE " + e + ".id=" + names.outer + ".exam_id AND " + sameIdentity(e, names.outer)
                + " AND " + e + ".deleted=0 AND " + e + ".subject_id=" + names.outer + ".subject_id AND ("
                + examBody(scope, e, names) + "))");
    }

    private static String examBody(EduDataScope scope, String e, Names names) {
        if (!EduExamAccessPolicy.hasIdentity(scope)) return "1=0";
        if (scope.isAllSchool()) return "1=1";
        List<String> parts = new ArrayList<>();
        parts.add(in(e + ".subject_id", scope.getManagedSubjectIds()));
        parts.add(in(e + ".grade_id", scope.getManagedGradeIds()));
        String grade = names.fresh("__edu_acl_grade");
        parts.add("EXISTS (SELECT 1 FROM edu_grade " + grade + " WHERE " + grade + ".id=" + e + ".grade_id"
                + " AND " + sameIdentity(grade, e) + " AND " + grade + ".deleted=0 AND "
                + in(grade + ".campus_id", scope.getManagedCampusIds()) + ")");
        parts.add(in(e + ".class_id", scope.getManagedClassIds()));
        String clazz = names.fresh("__edu_acl_managed_class");
        parts.add("(" + e + ".class_id IS NULL AND EXISTS (SELECT 1 FROM edu_class " + clazz
                + " WHERE " + clazz + ".grade_id=" + e + ".grade_id AND " + sameIdentity(clazz, e)
                + " AND " + clazz + ".deleted=0 AND " + in(clazz + ".id", scope.getManagedClassIds()) + "))");
        parts.add(teaching(scope, e, null, names));
        return or(parts);
    }

    private static String managedScoreLocation(EduDataScope scope, String e, String row, Names names) {
        String grade = names.fresh("__edu_acl_managed_grade");
        return "(" + in(row + ".class_id", scope.getManagedClassIds()) + " OR "
                + in(row + ".grade_id", scope.getManagedGradeIds())
                + " OR EXISTS (SELECT 1 FROM edu_grade " + grade + " WHERE " + grade + ".id=" + row + ".grade_id"
                + " AND " + sameIdentity(grade, row) + " AND " + grade + ".deleted=0 AND "
                + in(grade + ".campus_id", scope.getManagedCampusIds()) + "))";
    }

    private static String teaching(EduDataScope scope, String e, String row, Names names) {
        List<String> grants = new ArrayList<>();
        for (var grant : scope.getTeachingExamGrants()) {
            if (!EduExamAccessPolicy.validGrant(scope, grant)) continue;
            String match = e + ".semester_id=" + grant.semesterId() + " AND " + e + ".subject_id=" + grant.subjectId()
                    + " AND " + e + ".grade_id=" + grant.gradeId()
                    + " AND (" + e + ".class_id IS NULL OR " + e + ".class_id=" + grant.classId() + ")";
            if (row != null) match += " AND " + row + ".class_id=" + grant.classId()
                    + " AND " + row + ".subject_id=" + grant.subjectId() + " AND " + row + ".grade_id=" + grant.gradeId();
            String clazz = names.fresh("__edu_acl_teacher_class");
            String grade = names.fresh("__edu_acl_teacher_grade");
            String campus = names.fresh("__edu_acl_teacher_campus");
            String subject = names.fresh("__edu_acl_teacher_subject");
            match += " AND EXISTS (SELECT 1 FROM edu_class " + clazz + " JOIN edu_grade " + grade
                    + " ON " + grade + ".id=" + clazz + ".grade_id AND " + sameIdentity(grade, clazz)
                    + " JOIN edu_campus " + campus + " ON " + campus + ".id=" + clazz + ".campus_id AND " + sameIdentity(campus, clazz)
                    + " JOIN edu_subject " + subject + " ON " + subject + ".id=" + e + ".subject_id AND " + sameIdentity(subject, clazz)
                    + " WHERE " + clazz + ".id=" + grant.classId() + " AND " + sameIdentity(clazz, e)
                    + " AND " + clazz + ".grade_id=" + e + ".grade_id AND " + clazz + ".campus_id=" + grant.campusId()
                    + " AND " + grade + ".campus_id=" + clazz + ".campus_id";
            for (String item : List.of(clazz, grade, campus, subject)) match += " AND " + item + ".deleted=0 AND " + item + ".status=0";
            grants.add("(" + match + "))");
        }
        if (grants.isEmpty()) return "1=0";
        String term = names.fresh("__edu_acl_term");
        String year = names.fresh("__edu_acl_year");
        return "(" + or(grants) + " AND EXISTS (SELECT 1 FROM edu_semester " + term + " JOIN edu_school_year " + year
                + " ON " + year + ".id=" + term + ".school_year_id AND " + sameIdentity(year, term)
                + " WHERE " + term + ".id=" + e + ".semester_id AND " + sameIdentity(term, e)
                + " AND " + term + ".deleted=0 AND " + year + ".deleted=0 AND " + term + ".status=0 AND " + year + ".status=0"
                + " AND " + term + ".semester_no IN (1,2) AND " + term + ".start_date<=" + term + ".end_date"
                + " AND " + year + ".start_date<=" + year + ".end_date AND " + term + ".start_date>=" + year + ".start_date"
                + " AND " + term + ".end_date<=" + year + ".end_date"
                + " AND " + e + ".start_date<=" + e + ".end_date AND " + e + ".start_date>=" + term + ".start_date"
                + " AND " + e + ".end_date<=" + term + ".end_date))";
    }

    private static String base(EduDataScope scope, String row) {
        if (!EduExamAccessPolicy.hasIdentity(scope)) return "1=0";
        return row + ".tenant_id=" + scope.getTenantId() + " AND " + row + ".school_id=" + scope.getSchoolId() + " AND " + row + ".deleted=0";
    }

    private static String sameIdentity(String left, String right) {
        return left + ".tenant_id=" + right + ".tenant_id AND " + left + ".school_id=" + right + ".school_id";
    }

    private static String in(String field, Collection<Long> ids) {
        var allowed = ids.stream().filter(id -> id != null && id > 0).sorted().map(String::valueOf).toList();
        return allowed.isEmpty() ? "1=0" : field + " IN (" + String.join(",", allowed) + ")";
    }

    private static String or(List<String> parts) { return parts.isEmpty() ? "1=0" : "(" + String.join(" OR ", parts) + ")"; }

    private static Expression parse(String predicate) {
        try { return CCJSqlParserUtil.parseCondExpression(predicate); }
        catch (Exception error) { throw new IllegalStateException("考试数据权限谓词无法解析，已拒绝执行", error); }
    }

    private static final class Names {
        private final Set<String> reserved = new HashSet<>();
        private final String outer;
        private Names(String table, Alias alias) {
            // MyBatisUtils currently builds Column("alias.id"), whose getTable()
            // is null with this JSqlParser version. Keep the parser-provided
            // qualifier instead of trying to recover it from a synthetic column.
            outer = alias == null ? table : alias.getName();
            reserved.add(outer.replace("`", "").replace("\"", "").toLowerCase(Locale.ROOT));
        }
        private String fresh(String prefix) {
            String value = prefix;
            int suffix = 0;
            while (!reserved.add(value.toLowerCase(Locale.ROOT))) value = prefix + "_" + ++suffix;
            return value;
        }
    }
}
