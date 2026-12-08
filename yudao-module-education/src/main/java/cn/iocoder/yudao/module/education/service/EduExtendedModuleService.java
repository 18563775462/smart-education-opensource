package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExtendedPageReqVO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;

import java.util.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;


import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;

/** 教师发展、学生发展、心理服务、监管等扩展业务的统一安全查询入口。 */
@Service
public class EduExtendedModuleService {

    private record Config(String table, String keywordColumn, String statusColumn, String scopeColumn,
                          boolean tenantScoped, Set<String> writable) {}

    private static final Map<String, Config> CONFIGS = Map.ofEntries(
            entry("teacher-development-record", "edu_teacher_development_record", "record_title", "review_status", "teacher_id", true,
                    "school_id,teacher_id,record_no,development_type,record_title,record_content,record_date,score,review_status,archive_status,remark"),
            entry("teacher-training", "edu_teacher_training", "training_title", "status", null, true,
                    "school_id,training_no,training_title,training_type,organizer,start_time,end_time,credit_hours,participant_count,completed_count,status,remark"),
            entry("school-supervision", "edu_school", "school_name", "status", null, true, ""),
            entry("supervision-notice", "edu_supervision_notice", "notice_title", "status", null, false,
                    "bureau_id,notice_no,notice_title,notice_type,notice_content,publish_user_id,publish_time,status,remark"),
            entry("school-report-task", "edu_school_report_task", "task_name", "status", null, false,
                    "bureau_id,task_name,task_type,report_scope,start_date,end_date,deadline_time,status"),
            entry("supervision-check-task", "edu_supervision_check_task", "task_name", "status", null, false,
                    "bureau_id,task_type,task_name,task_scope,start_time,end_time,status"),
            entry("supervision-check-record", "edu_supervision_check_record", "problem_desc", "result_status", "school_id", true,
                    "check_task_id,school_id,biz_type,biz_id,result_status,problem_desc,suggestion,checker_user_id,check_time"),
            entry("compliance-audit", "edu_compliance_audit_log", "audit_content", "audit_result", "school_id", true,
                    "school_id,biz_type,biz_id,audit_scene,audit_result,audit_content,audit_user_id,audit_time"),
            entry("classroom-monitor", "edu_classroom_monitor", "alert_content", "monitor_status", "school_id", true,
                    "school_id,campus_id,grade_id,class_id,subject_id,teacher_id,classroom_name,capture_url,capture_time,monitor_status,desensitized_flag,risk_level,alert_content,remark"),
            entry("home-monitor", "edu_home_monitor", "alert_content", "monitor_status", "student_id", true,
                    "school_id,student_id,subject_id,plan_id,capture_url,capture_time,monitor_status,desensitized_flag,focus_level,alert_content,remark")
    );
    private static final Map<String, String> PERMISSIONS = Map.ofEntries(
            Map.entry("teacher-development-record", "edu:teacher:development-record:query"), Map.entry("teacher-training", "edu:teacher:training:query"),
            Map.entry("school-supervision", "edu:supervision:school:query"), Map.entry("supervision-notice", "edu:supervision:notice:query"),
            Map.entry("school-report-task", "edu:supervision:report-task:query"), Map.entry("supervision-check-task", "edu:supervision:check-task:query"),
            Map.entry("supervision-check-record", "edu:supervision:check-record:query"), Map.entry("compliance-audit", "edu:supervision:compliance-audit:query"),
            Map.entry("classroom-monitor", "edu:supervision:classroom-monitor:query"), Map.entry("home-monitor", "edu:supervision:home-monitor:query")
    );

    @Resource private JdbcTemplate jdbcTemplate;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private SecurityFrameworkService securityFrameworkService;
    @Resource private EduManagementService managementService;
    @Resource private EduReportSummaryService reportSummaryService;

    private record Actor(EduDataScope scope, Set<Long> bureauIds) {}

    public PageResult<Map<String, Object>> getPage(String resource, EduExtendedPageReqVO req) {
        Config config = requireConfig(resource);
        Actor actor = requireActor(resource);
        requirePermission(resource, "query");
        var predicate = EduExtendedScopePolicy.scoped(resource, actor.scope, actor.bureauIds);
        List<Object> args = new ArrayList<>(predicate.args());
        StringBuilder where = new StringBuilder(" WHERE ").append(predicate.sql());
        if (req.getKeyword() != null && !req.getKeyword().isBlank()) {
            where.append(" AND r.").append(config.keywordColumn).append(" LIKE ?");
            args.add("%" + req.getKeyword().trim() + "%");
        }
        if (req.getStatus() != null && config.statusColumn != null) {
            where.append(" AND r.").append(config.statusColumn).append("=?");
            args.add(req.getStatus());
        }
        if (req.getPageNo() == null || req.getPageNo() < 1 || req.getPageSize() == null
                || req.getPageSize() < 1 || req.getPageSize() > 200) throw exception(BAD_REQUEST);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + config.table + " r" + where,
                Long.class, args.toArray());
        args.add(Math.multiplyExact((long) req.getPageNo() - 1, req.getPageSize()));
        args.add(req.getPageSize());
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT r.* FROM " + config.table + " r" + where + " ORDER BY r.id DESC LIMIT ?,?", args.toArray());
        return new PageResult<>(rows, total == null ? 0 : total);
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Long save(String resource, Long id, Map<String, Object> values) {
        Config config = requireWritableConfig(resource);
        Actor actor = requireActor(resource);
        String action = id == null ? "create" : "update";
        requirePermission(resource, action);
        if (values == null || values.isEmpty()) throw exception(BAD_REQUEST);
        Map<String, Object> current = id == null ? null : loadRow(resource, config, actor, id);
        // A lock wait cannot preserve a revoked grant. READ_COMMITTED makes these fresh reads.
        if (current != null) {
            actor = requireActor(resource);
            requirePermission(resource, action);
            requireVisible(resource, actor, current);
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> item : values.entrySet()) {
            if (config.writable.contains(item.getKey()) && !isAttribution(item.getKey())) {
                safe.put(item.getKey(), normalizeValue(item.getValue()));
            }
        }
        if (safe.isEmpty()) throw exception(BAD_REQUEST);
        bindOwnership(resource, actor, current, safe);
        Map<String, Object> candidate = current == null ? new LinkedHashMap<>() : new LinkedHashMap<>(current);
        candidate.putAll(safe);
        candidate.put("deleted", 0);
        validateBusinessFields(resource, candidate);
        requireVisible(resource, actor, candidate);
        stampAttribution(resource, actor.scope.getUserId(), current, candidate, safe);
        if (id == null) {
            if (hasColumn(config.table, "creator")) safe.put("creator", actor.scope.getUserId().toString());
            String columns = String.join(",", safe.keySet());
            String marks = String.join(",", Collections.nCopies(safe.size(), "?"));
            org.springframework.jdbc.support.KeyHolder holder = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbcTemplate.update(connection -> {
                var statement = connection.prepareStatement("INSERT INTO " + config.table + " (" + columns + ") VALUES (" + marks + ")",
                        java.sql.Statement.RETURN_GENERATED_KEYS);
                int index = 1;
                for (Object value : safe.values()) statement.setObject(index++, value);
                return statement;
            }, holder);
            Number key = holder.getKey();
            return key == null ? null : key.longValue();
        }
        safe.remove("tenant_id"); safe.remove("school_id"); safe.remove("bureau_id");
        if (hasColumn(config.table, "updater")) safe.put("updater", actor.scope.getUserId().toString());
        String assignments = String.join(",", safe.keySet().stream().map(key -> key + "=?").toList());
        var predicate = EduExtendedScopePolicy.scoped(resource, actor.scope, actor.bureauIds);
        List<Object> args = new ArrayList<>(safe.values());
        args.add(id); args.addAll(predicate.args());
        int updated = jdbcTemplate.update("UPDATE " + config.table + " r SET " + assignments
                + " WHERE r.id=? AND " + predicate.sql(), args.toArray());
        if (updated == 0) throw exception(FORBIDDEN);
        return id;
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public void delete(String resource, Long id) {
        Config config = requireWritableConfig(resource);
        Actor actor = requireActor(resource);
        requirePermission(resource, "delete");
        Map<String, Object> current = loadRow(resource, config, actor, id);
        actor = requireActor(resource);
        requirePermission(resource, "delete");
        requireVisible(resource, actor, current);
        var predicate = EduExtendedScopePolicy.scoped(resource, actor.scope, actor.bureauIds);
        List<Object> args = new ArrayList<>(); args.add(id); args.addAll(predicate.args());
        int affected = jdbcTemplate.update("UPDATE " + config.table + " r SET deleted=1 WHERE r.id=? AND "
                + predicate.sql(), args.toArray());
        if (affected == 0) throw exception(FORBIDDEN);
    }

    private Actor requireActor(String resource) {
        var user = SecurityFrameworkUtils.getLoginUser();
        Long tenant = TenantContextHolder.getTenantId();
        if (user == null || user.getId() == null || user.getId() <= 0
                || !Objects.equals(user.getUserType(), UserTypeEnum.ADMIN.getValue())
                || tenant == null || tenant <= 0 || !Objects.equals(user.getTenantId(), tenant)
                || user.getVisitTenantId() != null || TenantContextHolder.isIgnore()
                || DataPermissionContextHolder.get() != null && !DataPermissionContextHolder.get().enable()) {
            throw exception(FORBIDDEN);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (scope == null || !Objects.equals(scope.getUserId(), user.getId())
                || !Objects.equals(scope.getTenantId(), tenant) || scope.getSchoolId() == null || scope.getSchoolId() <= 0
                || !Objects.equals(scope.getSchoolId(), managementService.getCurrentSchoolId())) throw exception(FORBIDDEN);
        // Exact current bindings win over a stale STAFF scope, including disabled portal profiles.
        for (String table : List.of("edu_student_profile", "edu_parent_profile")) {
            Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table
                            + " WHERE user_id=? AND tenant_id=? AND school_id=? AND deleted=0",
                    Integer.class, user.getId(), tenant, scope.getSchoolId());
            if (count != null && count > 0) throw exception(FORBIDDEN);
        }
        if (!EduExtendedScopePolicy.isBureau(resource)) {
            if (!scope.isContentManagementAllowed()) throw exception(FORBIDDEN);
            return new Actor(scope, Set.of());
        }
        // Neither school ownership, tenant administrator nor a role name proves bureau authority.
        if (!hasColumn("edu_bureau_user_scope", "bureau_id")) {
            throw new ServiceException(409, "教育局授权尚未配置，请由管理员安装授权表并核实用户与教育局关系");
        }
        Set<Long> bureaus = new LinkedHashSet<>(jdbcTemplate.queryForList(
                "SELECT bureau_id FROM edu_bureau_user_scope WHERE tenant_id=? AND user_id=?"
                        + " AND status=0 AND deleted=0 AND bureau_id>0", Long.class, tenant, user.getId()));
        if (bureaus.isEmpty()) throw exception(FORBIDDEN);
        return new Actor(scope, Set.copyOf(bureaus));
    }

    private void bindOwnership(String resource, Actor actor, Map<String, Object> current, Map<String, Object> safe) {
        if (EduExtendedScopePolicy.isBureau(resource)) {
            Long bureau = asLong(safe.get("bureau_id"));
            if (current != null) {
                Long original = asLong(current.get("bureau_id"));
                if (bureau != null && !bureau.equals(original)) throw exception(FORBIDDEN);
                bureau = original;
            } else if (bureau == null && actor.bureauIds.size() == 1) {
                bureau = actor.bureauIds.iterator().next();
            }
            if (bureau == null) throw new ServiceException(400, "请明确选择已授权的教育局");
            if (!actor.bureauIds.contains(bureau)) throw exception(FORBIDDEN);
            safe.put("bureau_id", bureau);
        } else {
            if (safe.get("school_id") != null && !Objects.equals(asLong(safe.get("school_id")), actor.scope.getSchoolId())) {
                throw exception(FORBIDDEN);
            }
            safe.put("tenant_id", actor.scope.getTenantId());
            safe.put("school_id", actor.scope.getSchoolId());
        }
    }

    private Map<String, Object> loadRow(String resource, Config config, Actor actor, Long id) {
        if (id == null || id <= 0) throw exception(BAD_REQUEST);
        var predicate = EduExtendedScopePolicy.scoped(resource, actor.scope, actor.bureauIds);
        List<Object> args = new ArrayList<>(); args.add(id); args.addAll(predicate.args());
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT r.* FROM " + config.table
                + " r WHERE r.id=? AND " + predicate.sql() + " FOR UPDATE", args.toArray());
        if (rows.isEmpty()) throw exception(FORBIDDEN);
        return rows.getFirst();
    }

    /** Check prospective references with exactly the same SQL predicate used for stored rows. */
    private void requireVisible(String resource, Actor actor, Map<String, Object> row) {
        List<String> columns = switch (resource) {
            case "supervision-notice", "school-report-task", "supervision-check-task" -> List.of("bureau_id", "deleted");
            case "classroom-monitor" -> List.of("tenant_id", "school_id", "campus_id", "grade_id", "class_id", "subject_id", "teacher_id", "deleted");
            case "home-monitor" -> List.of("tenant_id", "school_id", "student_id", "subject_id", "plan_id", "deleted");
            case "teacher-development-record" -> List.of("tenant_id", "school_id", "teacher_id", "deleted");
            case "supervision-check-record" -> List.of("tenant_id", "school_id", "biz_type", "biz_id", "check_task_id", "deleted");
            case "compliance-audit" -> List.of("tenant_id", "school_id", "biz_type", "biz_id", "deleted");
            default -> List.of("tenant_id", "school_id", "deleted");
        };
        List<Object> args = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        for (String column : columns) {
            Object value = row.get(column);
            // Typed bound projections work for both H2 and MySQL; no client SQL fragments are used.
            fields.add(column.equals("biz_type") ? "CAST(? AS CHAR(100)) AS " + column : "CAST(? AS SIGNED) AS " + column);
            args.add(column.equals("biz_type") ? value : column.equals("deleted") ? deleted(value) : asLong(value));
        }
        var predicate = EduExtendedScopePolicy.scoped(resource, actor.scope, actor.bureauIds);
        args.addAll(predicate.args());
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM (SELECT " + String.join(",", fields)
                + ") r WHERE " + predicate.sql(), Integer.class, args.toArray());
        if (count == null || count != 1) throw exception(FORBIDDEN);
    }

    private int deleted(Object value) {
        if (value instanceof Boolean flag) return flag ? 1 : 0;
        return value == null ? 0 : Math.toIntExact(asLong(value));
    }

    private static boolean isAttribution(String key) {
        return Set.of("publish_user_id", "publish_time", "checker_user_id", "check_time", "audit_user_id", "audit_time").contains(key);
    }

    private void stampAttribution(String resource, Long userId, Map<String, Object> current,
                                  Map<String, Object> candidate, Map<String, Object> safe) {
        if (resource.equals("supervision-notice") && Objects.equals(asLong(candidate.get("status")), 1L)
                && (current == null || !Objects.equals(asLong(current.get("status")), 1L))) {
            safe.put("publish_user_id", userId); safe.put("publish_time", LocalDateTime.now());
        }
        if (current != null) return; // Original event attribution is immutable; updater records subsequent edits.
        if (resource.equals("supervision-check-record")) {
            safe.put("checker_user_id", userId); safe.put("check_time", LocalDateTime.now());
        } else if (resource.equals("compliance-audit")) {
            safe.put("audit_user_id", userId); safe.put("audit_time", LocalDateTime.now());
        }
    }

    private void validateBusinessFields(String resource, Map<String, Object> row) {
        for (String field : List.of("status", "review_status", "archive_status", "result_status", "audit_result", "monitor_status", "risk_level")) {
            if (row.get(field) == null) continue;
            long value = asLong(row.get(field));
            if (value < 0 || value > 3) throw new ServiceException(400, "状态值不合法: " + field);
        }
        for (String field : List.of("score", "credit_hours", "participant_count", "completed_count", "focus_level")) {
            if (row.get(field) != null && decimal(row.get(field)).signum() < 0) throw new ServiceException(400, "数值不能为负数: " + field);
        }
        if (resource.equals("teacher-training")) {
            long participants = row.get("participant_count") == null ? 0 : asLong(row.get("participant_count"));
            long completed = row.get("completed_count") == null ? 0 : asLong(row.get("completed_count"));
            if (completed > participants) throw new ServiceException(400, "完成人数不能超过参加人数");
        }
        for (List<String> pair : List.of(List.of("start_time", "end_time"), List.of("start_date", "end_date"))) {
            if (row.get(pair.get(0)) != null && row.get(pair.get(1)) != null
                    && dateTime(row.get(pair.get(0))).isAfter(dateTime(row.get(pair.get(1))))) {
                throw new ServiceException(400, "开始时间不能晚于结束时间");
            }
        }
    }

    private LocalDateTime dateTime(Object value) {
        if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime();
        if (value instanceof LocalDateTime datetime) return datetime;
        if (value instanceof java.sql.Date date) return date.toLocalDate().atStartOfDay();
        try {
            String text = value.toString().replace(' ', 'T');
            return text.length() == 10 ? java.time.LocalDate.parse(text).atStartOfDay() : LocalDateTime.parse(text);
        } catch (RuntimeException ex) { throw exception(BAD_REQUEST); }
    }

    private BigDecimal decimal(Object value) {
        try { return new BigDecimal(value.toString()); }
        catch (RuntimeException ex) { throw exception(BAD_REQUEST); }
    }

    private Long asLong(Object value) {
        if (value == null) return null;
        try { return decimal(value).longValueExact(); }
        catch (ArithmeticException ex) { throw exception(BAD_REQUEST); }
    }

    private Object normalizeValue(Object value) {
        if (value instanceof String string && string.isBlank()) return null;
        if (value instanceof Map<?, ?> || value instanceof Collection<?>) throw exception(BAD_REQUEST);
        return value;
    }

    private Config requireWritableConfig(String resource) {
        Config config = requireConfig(resource);
        if (config.writable.isEmpty()) throw exception(FORBIDDEN);
        return config;
    }

    private void requirePermission(String resource, String action) {
        String queryPermission = PERMISSIONS.get(resource);
        String permission = queryPermission.substring(0, queryPermission.lastIndexOf(':') + 1) + action;
        if (!securityFrameworkService.hasAnyPermissions(permission)) throw exception(FORBIDDEN);
    }

    public Map<String, Object> getReportSummary() {
        return reportSummaryService.getSummary();
    }

    private boolean hasColumn(String table, String column) {
        return Boolean.TRUE.equals(jdbcTemplate.execute((ConnectionCallback<Boolean>) connection -> {
            try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), null, table, null)) {
                while (columns.next()) {
                    if (table.equalsIgnoreCase(columns.getString("TABLE_NAME"))
                            && column.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) return true;
                }
                return false;
            }
        }));
    }

    private Config requireConfig(String resource) {
        Config config = CONFIGS.get(resource);
        if (config == null) throw new IllegalArgumentException("不支持的教育扩展资源: " + resource);
        return config;
    }

    private static Map.Entry<String, Config> entry(String name, String table, String keyword, String status,
                                                    String scope, boolean tenant, String writable) {
        return Map.entry(name, new Config(table, keyword, status, scope, tenant,
                writable.isBlank() ? Set.of() : Set.of(writable.split(","))));
    }
}
