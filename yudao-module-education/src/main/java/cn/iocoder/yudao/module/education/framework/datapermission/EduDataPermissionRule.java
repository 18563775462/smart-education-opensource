package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.datapermission.core.rule.DataPermissionRule;
import cn.iocoder.yudao.framework.mybatis.core.util.MyBatisUtils;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import net.sf.jsqlparser.expression.Alias;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import net.sf.jsqlparser.expression.operators.conditional.OrExpression;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.expression.operators.relational.EqualsTo;
import net.sf.jsqlparser.expression.operators.relational.ExpressionList;
import net.sf.jsqlparser.expression.operators.relational.InExpression;
import net.sf.jsqlparser.expression.operators.relational.ParenthesedExpressionList;
import net.sf.jsqlparser.expression.operators.relational.ExistsExpression;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.select.ParenthesedSelect;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.SelectItem;

import java.util.*;

/**
 * 教育领域行级数据权限。租户拦截器先隔离学校，本规则再按校区/年级/班级/人员关系收窄。
 */
public class EduDataPermissionRule implements DataPermissionRule {

    static final String CONTEXT_KEY = EduDataPermissionRule.class.getSimpleName();

    private final EduDataScopeService scopeService;
    private final Set<String> tableNames = new HashSet<>();
    private final Map<String, ResourceType> resources = new HashMap<>();

    public EduDataPermissionRule(EduDataScopeService scopeService) {
        this.scopeService = scopeService;
        register("edu_campus", ResourceType.CAMPUS);
        register("edu_grade", ResourceType.GRADE);
        register("edu_subject", ResourceType.SUBJECT);
        register("edu_class", ResourceType.CLASS);
        register("edu_teacher_profile", ResourceType.TEACHER);
        register("edu_student_profile", ResourceType.STUDENT);
        register("edu_parent_profile", ResourceType.GUARDIAN);
        register("edu_student_guardian", ResourceType.STUDENT_GUARDIAN);
        register("edu_class_teacher_rel", ResourceType.ASSIGNMENT);
        register("edu_timetable", ResourceType.TIMETABLE);
        register("edu_timetable_item", ResourceType.TIMETABLE_ITEM);
        register("edu_exam", ResourceType.EXAM);
        register("edu_exam_subject", ResourceType.EXAM_SUBJECT);
        register("edu_exam_score", ResourceType.SCORE);
        register("edu_exam_question_record", ResourceType.SCORE);
        register("edu_wrong_question", ResourceType.SCORE);
        register("edu_exam_paper", ResourceType.CONTENT);
        register("edu_exam_rank_snapshot", ResourceType.SCORE);
        register("edu_wrong_question_attempt", ResourceType.STUDENT_REF);
        register("edu_subject_bias_report", ResourceType.STUDENT_REF);
        register("edu_learning_plan", ResourceType.LEARNING_PLAN);
        register("edu_exam_room", ResourceType.ROOM);
        register("edu_exam_seat", ResourceType.SEAT);
        register("edu_knowledge_point", ResourceType.CONTENT);
        register("edu_whiteboard", ResourceType.WHITEBOARD);
        register("edu_student_growth_record", ResourceType.STUDENT_REF);
        register("edu_student_quality_evaluation", ResourceType.STUDENT_REF);
        register("edu_discipline_record", ResourceType.STUDENT_REF);
        // 学年、学科属于当前学校公共字典，只做 tenant_id 隔离。
    }

    private void register(String tableName, ResourceType type) {
        tableNames.add(tableName);
        resources.put(tableName, type);
    }

    @Override
    public Set<String> getTableNames() {
        return tableNames;
    }

    @Override
    public Expression getExpression(String tableName, Alias tableAlias) {
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser();
        if (loginUser == null || !Objects.equals(loginUser.getUserType(), UserTypeEnum.ADMIN.getValue())) {
            return null;
        }
        EduDataScope scope = loginUser.getContext(CONTEXT_KEY, EduDataScope.class);
        if (scope == null) {
            scope = scopeService.resolve(loginUser.getId());
            loginUser.setContext(CONTEXT_KEY, scope);
        }
        ResourceType type = resources.get(tableName);
        if (type == null) return deny();
        if (type == ResourceType.EXAM) return EduExamPermissionSql.exam(scope, tableName, tableAlias);
        if (type == ResourceType.SCORE) return EduExamPermissionSql.score(scope, tableName, tableAlias);
        if (type == ResourceType.EXAM_SUBJECT) return EduExamPermissionSql.examSubject(scope, tableName, tableAlias);
        if (scope.isAllSchool()) return null;

        List<Expression> expressions = new ArrayList<>();
        switch (type) {
            case CAMPUS:
                if (!scope.getManagedSubjectIds().isEmpty()) return null;
                addIn(expressions, tableName, tableAlias, "id", union(scope.getCampusIds(), scope.getReferenceCampusIds()));
                break;
            case GRADE:
                if (!scope.getManagedSubjectIds().isEmpty()) return null;
                addIn(expressions, tableName, tableAlias, "campus_id", scope.getCampusIds());
                addIn(expressions, tableName, tableAlias, "id", union(scope.getGradeIds(), scope.getReferenceGradeIds()));
                break;
            case SUBJECT:
                if (scope.isBroadTeachingContent()) return null;
                addIn(expressions, tableName, tableAlias, "id",
                        union(scope.getSubjectIds(), scope.getManagedSubjectIds()));
                break;
            case CLASS:
                if (!scope.getManagedSubjectIds().isEmpty()) return null;
                addIn(expressions, tableName, tableAlias, "campus_id", scope.getCampusIds());
                addIn(expressions, tableName, tableAlias, "grade_id", scope.getGradeIds());
                addIn(expressions, tableName, tableAlias, "id", scope.getClassIds());
                break;
            case TEACHER:
                addIn(expressions, tableName, tableAlias, "campus_id", scope.getCampusIds());
                addIn(expressions, tableName, tableAlias, "id", union(scope.getTeacherIds(), scope.getReferenceTeacherIds()));
                addEquals(expressions, tableName, tableAlias, "user_id", scope.getUserId());
                break;
            case STUDENT:
                addLocation(expressions, tableName, tableAlias, scope);
                addIn(expressions, tableName, tableAlias, "id", scope.getStudentIds());
                break;
            case GUARDIAN:
                addIn(expressions, tableName, tableAlias, "id", scope.getGuardianIds());
                break;
            case STUDENT_GUARDIAN:
                addIn(expressions, tableName, tableAlias, "student_id", scope.getStudentIds());
                addIn(expressions, tableName, tableAlias, "parent_id", scope.getGuardianIds());
                break;
            case STUDENT_REF:
                addIn(expressions, tableName, tableAlias, "student_id", union(scope.getStudentIds(), scope.getSelfStudentIds()));
                break;
            case LEARNING_PLAN:
                addIn(expressions, tableName, tableAlias, "student_id", scope.getSelfStudentIds());
                if (scope.isBroadTeachingContent()) {
                    addIn(expressions, tableName, tableAlias, "student_id", scope.getManagedStudentIds());
                }
                addIn(expressions, tableName, tableAlias, "target_subject_id", scope.getManagedSubjectIds());
                addLearningPlanTeachingScope(expressions, tableName, tableAlias, scope);
                break;
            case ASSIGNMENT:
                if (scope.isBroadTeachingContent()) {
                    addIn(expressions, tableName, tableAlias, "class_id", scope.getManagedClassIds());
                }
                addIn(expressions, tableName, tableAlias, "teacher_id", scope.getTeacherIds());
                break;
            case TIMETABLE:
                addIn(expressions, tableName, tableAlias, "grade_id", scope.getManagedGradeIds());
                addIn(expressions, tableName, tableAlias, "class_id", scope.getClassIds());
                break;
            case TIMETABLE_ITEM:
                addIn(expressions, tableName, tableAlias, "teacher_id", scope.getTeacherIds());
                addManagedTimetableScope(expressions, tableName, tableAlias, scope);
                break;
            case CONTENT:
                if (scope.isBroadTeachingContent()) {
                    addIn(expressions, tableName, tableAlias, "grade_id", scope.getManagedGradeIds());
                }
                addIn(expressions, tableName, tableAlias, "subject_id", scope.getManagedSubjectIds());
                addSubjectGradePairs(expressions, tableName, tableAlias, scope.getTeachingSubjectGradePairs());
                break;
            case WHITEBOARD:
                addEquals(expressions, tableName, tableAlias, "owner_user_id", scope.getUserId());
                if (scope.isBroadTeachingContent()) {
                    addIn(expressions, tableName, tableAlias, "grade_id", scope.getManagedGradeIds());
                    addIn(expressions, tableName, tableAlias, "class_id", scope.getManagedClassIds());
                }
                addIn(expressions, tableName, tableAlias, "subject_id", scope.getManagedSubjectIds());
                addSubjectGradePairs(expressions, tableName, tableAlias, scope.getTeachingSubjectGradePairs());
                addSubjectClassPairs(expressions, tableName, tableAlias, scope.getTeachingSubjectClassPairs());
                break;
            case SEAT:
                addLocation(expressions, tableName, tableAlias, scope);
                addIn(expressions, tableName, tableAlias, "student_id", scope.getStudentIds());
                break;
            case ROOM:
                addIn(expressions, tableName, tableAlias, "campus_id", scope.getCampusIds());
                addIn(expressions, tableName, tableAlias, "grade_id", scope.getGradeIds());
                break;
            default:
                return deny();
        }
        return combineOr(expressions);
    }

    private void addManagedTimetableScope(List<Expression> result, String table, Alias alias, EduDataScope scope) {
        if (scope.getManagedClassIds().isEmpty()) return;
        String parentAlias = "managed_timetable_scope";
        if (alias != null && parentAlias.equals(alias.getName())) parentAlias += "_parent";
        Alias timetable = new Alias(parentAlias);
        Expression match = new EqualsTo(MyBatisUtils.buildColumn("edu_timetable", timetable, "id"),
                MyBatisUtils.buildColumn(table, alias, "timetable_id"));
        for (String field : List.of("tenant_id", "school_id")) match = new AndExpression(match,
                new EqualsTo(MyBatisUtils.buildColumn("edu_timetable", timetable, field), MyBatisUtils.buildColumn(table, alias, field)));
        match = new AndExpression(match, new EqualsTo(MyBatisUtils.buildColumn("edu_timetable", timetable, "deleted"), new LongValue(0)));
        List<Expression> classes = new ArrayList<>();
        addIn(classes, "edu_timetable", timetable, "class_id", scope.getManagedClassIds());
        match = new AndExpression(match, combineOr(classes));
        var select = new PlainSelect().withSelectItems(new SelectItem<>(new LongValue(1)))
                .withFromItem(new Table("edu_timetable").withAlias(timetable)).withWhere(match);
        result.add(new ExistsExpression().withRightExpression(new ParenthesedSelect().withSelect(select)));
    }

    /** 计划没有班级快照，按学生当前班级和精确任教学科配对；子查询显式关联租户与学校。 */
    private void addLearningPlanTeachingScope(List<Expression> result, String table, Alias alias, EduDataScope scope) {
        Alias student = new Alias("plan_scope_student");
        for (var pair : scope.getTeachingSubjectClassPairs()) {
            if (pair.subjectId() == null || pair.classId() == null) continue;
            Expression match = new EqualsTo(MyBatisUtils.buildColumn("edu_student_profile", student, "id"),
                    MyBatisUtils.buildColumn(table, alias, "student_id"));
            for (String field : List.of("tenant_id", "school_id")) {
                match = new AndExpression(match, new EqualsTo(MyBatisUtils.buildColumn("edu_student_profile", student, field),
                        MyBatisUtils.buildColumn(table, alias, field)));
            }
            match = new AndExpression(match, new EqualsTo(MyBatisUtils.buildColumn("edu_student_profile", student, "deleted"), new LongValue(0)));
            match = new AndExpression(match, new EqualsTo(MyBatisUtils.buildColumn("edu_student_profile", student, "class_id"), new LongValue(pair.classId())));
            var select = new PlainSelect().withSelectItems(new SelectItem<>(new LongValue(1)))
                    .withFromItem(new Table("edu_student_profile").withAlias(student)).withWhere(match);
            result.add(new ParenthesedExpressionList(new AndExpression(
                    new EqualsTo(MyBatisUtils.buildColumn(table, alias, "target_subject_id"), new LongValue(pair.subjectId())),
                    new ExistsExpression().withRightExpression(new ParenthesedSelect().withSelect(select)))));
        }
    }

    private void addLocation(List<Expression> result, String table, Alias alias, EduDataScope scope) {
        addIn(result, table, alias, "campus_id", scope.getCampusIds());
        addIn(result, table, alias, "grade_id", scope.getGradeIds());
        addIn(result, table, alias, "class_id", scope.getClassIds());
    }

    private void addIn(List<Expression> result, String table, Alias alias, String column, Set<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        List<LongValue> values = new ArrayList<>();
        for (Long id : ids) if (id != null) values.add(new LongValue(id));
        if (!values.isEmpty()) {
            result.add(new InExpression(MyBatisUtils.buildColumn(table, alias, column),
                    new ParenthesedExpressionList(new ExpressionList<LongValue>(values))));
        }
    }

    private void addEquals(List<Expression> result, String table, Alias alias, String column, Long id) {
        if (id != null) result.add(new EqualsTo(MyBatisUtils.buildColumn(table, alias, column), new LongValue(id)));
    }

    private void addSubjectGradePairs(List<Expression> result, String table, Alias alias,
            Set<EduDataScope.SubjectGradePair> pairs) {
        for (EduDataScope.SubjectGradePair pair : pairs) {
            if (pair.subjectId() == null || pair.gradeId() == null) continue;
            result.add(new ParenthesedExpressionList(new AndExpression(
                    new EqualsTo(MyBatisUtils.buildColumn(table, alias, "subject_id"), new LongValue(pair.subjectId())),
                    new EqualsTo(MyBatisUtils.buildColumn(table, alias, "grade_id"), new LongValue(pair.gradeId())))));
        }
    }

    private void addSubjectClassPairs(List<Expression> result, String table, Alias alias,
            Set<EduDataScope.SubjectClassPair> pairs) {
        for (EduDataScope.SubjectClassPair pair : pairs) {
            if (pair.subjectId() == null || pair.classId() == null) continue;
            result.add(new ParenthesedExpressionList(new AndExpression(
                    new EqualsTo(MyBatisUtils.buildColumn(table, alias, "subject_id"), new LongValue(pair.subjectId())),
                    new EqualsTo(MyBatisUtils.buildColumn(table, alias, "class_id"), new LongValue(pair.classId())))));
        }
    }

    private Expression combineOr(List<Expression> expressions) {
        if (expressions.isEmpty()) return deny();
        Expression result = expressions.get(0);
        for (int i = 1; i < expressions.size(); i++) result = new OrExpression(result, expressions.get(i));
        return expressions.size() == 1 ? result : new ParenthesedExpressionList(result);
    }

    private Expression deny() {
        return new EqualsTo(null, null); // SQL: NULL = NULL，结果恒为 UNKNOWN（不返回数据）
    }

    private Set<Long> union(Set<Long> first, Set<Long> second) {
        Set<Long> result = new HashSet<>(first);
        result.addAll(second);
        return result;
    }

    enum ResourceType { CAMPUS, GRADE, SUBJECT, CLASS, TEACHER, STUDENT, GUARDIAN, STUDENT_GUARDIAN, ASSIGNMENT,
        TIMETABLE, TIMETABLE_ITEM, EXAM, EXAM_SUBJECT, SCORE, CONTENT, WHITEBOARD, ROOM, SEAT, STUDENT_REF, LEARNING_PLAN }
}
