package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileStudentSimpleRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileProfileContactReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.system.controller.admin.user.vo.profile.UserProfileUpdateReqVO;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;

@Service
public class EduMobilePortalService {
    @Resource private EduMobileIdentityService identityService;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduSchoolMapper schoolMapper;
    @Resource private EduCampusMapper campusMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduTimetableMapper timetableMapper;
    @Resource private EduSemesterMapper semesterMapper;
    @Resource private EduCourseScheduleMapper scheduleMapper;
    @Resource private EduExamScoreMapper scoreMapper;
    @Resource private EduExamMapper examMapper;
    @Resource private EduExamSubjectMapper examSubjectMapper;
    @Resource private EduExamRankSnapshotMapper rankSnapshotMapper;
    @Resource private EduExamSeatMapper examSeatMapper;
    @Resource private EduExamRoomMapper examRoomMapper;
    @Resource private EduLearningAnalysisService learningAnalysisService;
    @Resource private AdminUserService adminUserService;

    public Map<String, Object> getProfile() {
        Long userId = identityService.currentUserId();
        // 只回查当前登录账号本身。普通学生/家长不具备后台用户目录权限，但个人中心仍需要
        // 自己的邮箱和头像；精确 ID 回查不会扩大到其他账号，租户拦截仍然有效。
        AdminUserDO account = DataPermissionUtils.executeIgnore(() -> adminUserService.getUser(userId));
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student != null) {
            Map<String, Object> result = profile("STUDENT", student.getId(), student.getName(), student.getMobile(),
                    student.getSchoolId(), student.getCampusId(), student.getGradeId(), student.getClassId(), account);
            result.put("studentNo", student.getStudentNo());
            return result;
        }
        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        if (teacher != null) {
            Map<String, Object> result = profile("TEACHER", teacher.getId(), teacher.getName(), teacher.getMobile(),
                    teacher.getSchoolId(), teacher.getCampusId(), null, null, account);
            result.put("teacherNo", teacher.getTeacherNo());
            return result;
        }
        var guardian = identityService.requireGuardian();
        return profile("PARENT", guardian.getId(), guardian.getName(), guardian.getMobile(),
                guardian.getSchoolId(), null, null, null, account);
    }

    private Map<String, Object> profile(String audience, Long profileId, String name, String mobile, Long schoolId,
                                        Long campusId, Long gradeId, Long classId, AdminUserDO account) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("audience", audience); result.put("profileId", profileId); result.put("name", name);
        result.put("mobile", mobile); result.put("schoolId", schoolId); result.put("campusId", campusId);
        result.put("gradeId", gradeId); result.put("classId", classId);
        if (account != null) {
            result.put("username", account.getUsername()); result.put("email", account.getEmail());
            result.put("avatar", account.getAvatar());
        }
        DataPermissionUtils.executeIgnore(() -> {
            EduSchoolDO school = schoolId == null ? null : schoolMapper.selectById(schoolId);
            EduCampusDO campus = campusId == null ? null : campusMapper.selectById(campusId);
            EduGradeDO grade = gradeId == null ? null : gradeMapper.selectById(gradeId);
            EduClassDO clazz = classId == null ? null : classMapper.selectById(classId);
            result.put("schoolName", school == null ? "" : school.getSchoolName());
            result.put("campusName", campus == null ? "" : campus.getName());
            result.put("gradeName", grade == null ? "" : grade.getName());
            result.put("className", clazz == null ? "" : clazz.getName());
            return null;
        });
        return result;
    }

    public void updateContact(EduMobileProfileContactReqVO req) {
        Long userId = identityService.currentUserId();
        AdminUserDO user = DataPermissionUtils.executeIgnore(() -> adminUserService.getUser(userId));
        if (user == null) throw exception(DATA_SCOPE_DENIED);
        UserProfileUpdateReqVO update = new UserProfileUpdateReqVO();
        update.setNickname(user.getNickname()); update.setSex(user.getSex());
        update.setMobile(req.getMobile()); update.setEmail(req.getEmail()); update.setAvatar(req.getAvatar());
        adminUserService.updateUserProfile(userId, update);
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student != null) { student.setMobile(req.getMobile()); studentMapper.updateById(student); }
        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        if (teacher != null) { teacher.setMobile(req.getMobile()); teacherMapper.updateById(teacher); }
    }

    public void updateAvatar(String avatar) {
        Long userId = identityService.currentUserId();
        AdminUserDO user = DataPermissionUtils.executeIgnore(() -> adminUserService.getUser(userId));
        if (user == null) throw exception(DATA_SCOPE_DENIED);
        UserProfileUpdateReqVO update = new UserProfileUpdateReqVO();
        update.setNickname(user.getNickname()); update.setSex(user.getSex());
        update.setMobile(user.getMobile()); update.setEmail(user.getEmail()); update.setAvatar(avatar);
        adminUserService.updateUserProfile(userId, update);
    }

    public List<EduStudentDO> getChildren() {
        return identityService.getGuardianChildren();
    }

    public List<Map<String, Object>> getMyTimetable() {
        Long userId = identityService.currentUserId();
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student != null) return timetableForStudent(student);
        EduTeacherDO teacher = identityService.requireTeacher();
        return enrichSchedules(scheduleMapper.selectList(new LambdaQueryWrapperX<EduCourseScheduleDO>()
                .eq(EduCourseScheduleDO::getTeacherId, teacher.getId())
                .eq(EduCourseScheduleDO::getStatus, 0)
                .orderByAsc(EduCourseScheduleDO::getWeekDay).orderByAsc(EduCourseScheduleDO::getLessonNo)));
    }

    public List<Map<String, Object>> getChildTimetable(Long studentId) {
        return timetableForStudent(identityService.requireGuardianChild(studentId));
    }

    /** 身份由服务端解析，禁止模型将账号 ID 当作教师档案 ID 传入。 */
    public Map<String, Object> getMyTeachingContext() {
        EduTeacherDO teacher = identityService.requireTeacher();
        List<Map<String, Object>> classes = getTeacherClasses();
        Map<String, Map<String, Object>> allowed = classes.stream().collect(Collectors.toMap(
                row -> row.get("classId") + ":" + row.get("subjectId"), Function.identity()));
        java.time.LocalDate today = java.time.LocalDate.now();
        List<Map<String, Object>> schedules = new ArrayList<>();
        if (!allowed.isEmpty()) {
            List<EduCourseScheduleDO> items = scheduleMapper.selectList(new LambdaQueryWrapperX<EduCourseScheduleDO>()
                    .eq(EduCourseScheduleDO::getTeacherId, teacher.getId())
                    .eq(EduCourseScheduleDO::getStatus, 0)
                    .orderByAsc(EduCourseScheduleDO::getWeekDay).orderByAsc(EduCourseScheduleDO::getLessonNo));
            // 只回查已授权课时引用的课表，不跳过租户隔离；再次校验学校、学期和任教组合。
            for (EduCourseScheduleDO item : items) {
                EduTimetableDO table = DataPermissionUtils.executeIgnore(() -> timetableMapper.selectById(item.getTimetableId()));
                if (table == null || !Objects.equals(table.getSchoolId(), teacher.getSchoolId())
                        || !Objects.equals(table.getStatus(), 0)
                        || table.getEffectiveDate() != null && table.getEffectiveDate().isAfter(today)) continue;
                Map<String, Object> clazz = allowed.get(table.getClassId() + ":" + item.getSubjectId());
                if (clazz == null) continue;
                EduSemesterDO semester = DataPermissionUtils.executeIgnore(() -> semesterMapper.selectById(table.getSemesterId()));
                if (semester == null || !Objects.equals(semester.getSchoolId(), teacher.getSchoolId())
                        || !Objects.equals(semester.getStatus(), 0)
                        || semester.getStartDate() == null || semester.getEndDate() == null
                        || today.isBefore(semester.getStartDate()) || today.isAfter(semester.getEndDate())) continue;
                Map<String, Object> row = new LinkedHashMap<>(clazz);
                row.put("scheduleId", item.getId()); row.put("semesterId", semester.getId());
                // 教师可以查看自己的待发布排课，但不能误称已发布；学生入口仍仅查发布课表。
                row.put("published", Boolean.TRUE.equals(table.getPublishedFlag()));
                row.put("semesterName", semester.getSemesterName()); row.put("weekDay", item.getWeekDay());
                row.put("lessonNo", item.getLessonNo()); row.put("startTime", item.getStartTime());
                row.put("endTime", item.getEndTime()); row.put("classroom", item.getClassroom());
                schedules.add(row);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("teacherId", teacher.getId()); result.put("teacherName", teacher.getName());
        result.put("asOfDate", today); result.put("classes", classes); result.put("schedules", schedules);
        return result;
    }

    private List<Map<String, Object>> timetableForStudent(EduStudentDO student) {
        List<EduTimetableDO> tables = timetableMapper.selectList(new LambdaQueryWrapperX<EduTimetableDO>()
                .eq(EduTimetableDO::getClassId, student.getClassId())
                .eq(EduTimetableDO::getPublishedFlag, true)
                .orderByDesc(EduTimetableDO::getVersionNo));
        if (tables.isEmpty()) return List.of();
        return enrichSchedules(scheduleMapper.selectListByTimetableIds(
                tables.stream().map(EduTimetableDO::getId).toList(), null));
    }

    private List<Map<String, Object>> enrichSchedules(List<EduCourseScheduleDO> schedules) {
        Set<Long> subjectIds = schedules.stream().map(EduCourseScheduleDO::getSubjectId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> teacherIds = schedules.stream().map(EduCourseScheduleDO::getTeacherId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Map.of() : subjectMapper.selectBatchIds(subjectIds)
                .stream().collect(Collectors.toMap(EduSubjectDO::getId, Function.identity()));
        Map<Long, EduTeacherDO> teachers = teacherIds.isEmpty() ? Map.of() : teacherMapper.selectBatchIds(teacherIds)
                .stream().collect(Collectors.toMap(EduTeacherDO::getId, Function.identity()));
        return schedules.stream().map(item -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.getId()); row.put("weekDay", item.getWeekDay());
            row.put("lessonNo", item.getLessonNo()); row.put("timeSlotName", item.getTimeSlotName());
            row.put("startTime", item.getStartTime()); row.put("endTime", item.getEndTime());
            row.put("classroom", item.getClassroom()); row.put("subjectId", item.getSubjectId());
            row.put("teacherId", item.getTeacherId());
            row.put("subjectName", Optional.ofNullable(subjects.get(item.getSubjectId())).map(EduSubjectDO::getName).orElse(""));
            row.put("teacherName", Optional.ofNullable(teachers.get(item.getTeacherId())).map(EduTeacherDO::getName).orElse(""));
            return row;
        }).toList();
    }

    public List<Map<String, Object>> getMyScores() {
        return scoresForStudent(identityService.requireStudent());
    }

    public List<Map<String, Object>> getChildScores(Long studentId) {
        return scoresForStudent(identityService.requireGuardianChild(studentId));
    }

    public List<Map<String, Object>> getMyExams() {
        return examsForStudent(identityService.requireStudent());
    }

    public List<Map<String, Object>> getChildExams(Long studentId) {
        return examsForStudent(identityService.requireGuardianChild(studentId));
    }

    private List<Map<String, Object>> examsForStudent(EduStudentDO student) {
        // 学生本人或家长与孩子的关系已经在入口处完成强校验。这里按学校、年级、班级
        // 显式收敛考试范围后忽略后台角色数据权限，避免家长角色没有 EXAM 通用数据范围时
        // “成绩可见、考试安排为空”。DataPermissionUtils 只跳过角色规则，租户插件仍然生效。
        List<EduExamDO> exams = DataPermissionUtils.executeIgnore(() -> examMapper.selectList(
                new LambdaQueryWrapperX<EduExamDO>()
                        .eq(EduExamDO::getSchoolId, student.getSchoolId())
                        .eq(EduExamDO::getGradeId, student.getGradeId())
                        .eq(EduExamDO::getStatus, 1)
                        .and(query -> query.isNull(EduExamDO::getClassId)
                                .or().eq(EduExamDO::getClassId, student.getClassId()))
                        .orderByAsc(EduExamDO::getStartDate).orderByAsc(EduExamDO::getId)));
        if (exams.isEmpty()) return List.of();
        Set<Long> examIds = exams.stream().map(EduExamDO::getId).collect(Collectors.toSet());
        Map<Long, EduExamSeatDO> seats = DataPermissionUtils.executeIgnore(() -> examSeatMapper.selectList(
                        new LambdaQueryWrapperX<EduExamSeatDO>()
                                .in(EduExamSeatDO::getExamId, examIds)
                                .eq(EduExamSeatDO::getStudentId, student.getId())))
                .stream().collect(Collectors.toMap(EduExamSeatDO::getExamId, Function.identity(),
                        (left, right) -> left));
        Set<Long> roomIds = seats.values().stream().map(EduExamSeatDO::getRoomId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, EduExamRoomDO> rooms = roomIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                examRoomMapper.selectBatchIds(roomIds)).stream()
                .collect(Collectors.toMap(EduExamRoomDO::getId, Function.identity()));
        Set<Long> subjectIds = exams.stream().map(EduExamDO::getSubjectId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                subjectMapper.selectBatchIds(subjectIds)).stream()
                .collect(Collectors.toMap(EduSubjectDO::getId, Function.identity()));
        return exams.stream().map(exam -> {
            Map<String, Object> row = new LinkedHashMap<>();
            EduExamSeatDO seat = seats.get(exam.getId());
            EduExamRoomDO room = seat == null ? null : rooms.get(seat.getRoomId());
            row.put("id", exam.getId()); row.put("name", exam.getName()); row.put("type", exam.getType());
            row.put("subjectId", exam.getSubjectId());
            row.put("subjectName", Optional.ofNullable(subjects.get(exam.getSubjectId())).map(EduSubjectDO::getName).orElse(""));
            row.put("startDate", exam.getStartDate()); row.put("endDate", exam.getEndDate());
            row.put("roomName", room == null ? null : room.getName());
            row.put("building", room == null ? null : room.getBuilding());
            row.put("seatNo", seat == null ? null : seat.getSeatNo());
            return row;
        }).toList();
    }

    private List<Map<String, Object>> scoresForStudent(EduStudentDO student) {
        List<EduExamScoreDO> allScores = scoreMapper.selectListByStudentId(student.getId());
        // 分数行已经由 SCORE 规则严格收敛为本人（或已校验监护关系的孩子）。考试、学科、
        // 满分和排名只是这些授权分数的引用数据；按已授权 ID 精确回查，避免学生账号因
        // EXAM/SUBJECT 通用规则被过滤后，移动端只得到一组空名称和空排名。
        Map<Long, EduExamDO> exams = allScores.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                examMapper.selectBatchIds(allScores.stream().map(EduExamScoreDO::getExamId)
                                .filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                        .collect(Collectors.toMap(EduExamDO::getId, Function.identity())));
        // 考试安排未发布时，已经录入或正在复核的成绩不能提前暴露给学生和家长。
        List<EduExamScoreDO> scores = allScores.stream().filter(item -> {
            EduExamDO exam = exams.get(item.getExamId());
            return isPublishedExamForStudent(exam, student);
        }).toList();
        Map<Long, EduSubjectDO> subjects = scores.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                subjectMapper.selectBatchIds(scores.stream().map(EduExamScoreDO::getSubjectId)
                                .filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                        .collect(Collectors.toMap(EduSubjectDO::getId, Function.identity())));
        if (!scores.isEmpty()) {
            DataPermissionUtils.executeIgnore(() -> {
                for (EduExamScoreDO score : scores) {
                    EduExamSubjectDO examSubject = examSubjectMapper.selectByExamAndSubject(
                            score.getExamId(), score.getSubjectId());
                    if (examSubject != null) score.setFullScore(examSubject.getFullScore());
                    EduExamRankSnapshotDO classRank = rankSnapshotMapper.selectRank(
                            score.getExamId(), score.getStudentId(), score.getSubjectId(), 1);
                    EduExamRankSnapshotDO gradeRank = rankSnapshotMapper.selectRank(
                            score.getExamId(), score.getStudentId(), score.getSubjectId(), 2);
                    if (classRank != null) {
                        score.setRankNo(classRank.getRankNo());
                        score.setRankTotal(classRank.getParticipantCount());
                    }
                    if (gradeRank != null) {
                        score.setGradeRankNo(gradeRank.getRankNo());
                        score.setGradeRankTotal(gradeRank.getParticipantCount());
                    }
                    // 兼容修复前生成的历史错误快照：年级统考共用 exam_id 时，旧逻辑曾把全年级
                    // 人数写入班级排名。这里仅使用该授权分数对应考试、学科、班级的成绩即时校正。
                    applyLiveClassRank(score, scoreMapper.selectList(score.getExamId(), score.getSubjectId()));
                }
                return null;
            });
        }
        Map<Long, EduMobileExamAggregate.Result> totalsByExam = new HashMap<>();
        if (!scores.isEmpty()) {
            Map<Long, List<EduExamScoreDO>> ownByExam = scores.stream()
                    .collect(Collectors.groupingBy(EduExamScoreDO::getExamId));
            DataPermissionUtils.executeIgnore(() -> {
                for (Map.Entry<Long, List<EduExamScoreDO>> entry : ownByExam.entrySet()) {
                    List<EduExamScoreDO> ownRows = entry.getValue();
                    List<EduExamScoreDO> cohort = scoreMapper.selectList(new LambdaQueryWrapperX<EduExamScoreDO>()
                            .eq(EduExamScoreDO::getExamId, entry.getKey())
                            .eq(EduExamScoreDO::getSchoolId, student.getSchoolId()));
                    Set<Long> expectedSubjects = examSubjectMapper.selectList(new LambdaQueryWrapperX<EduExamSubjectDO>()
                                    .eq(EduExamSubjectDO::getExamId, entry.getKey())).stream()
                            .map(EduExamSubjectDO::getSubjectId).filter(Objects::nonNull)
                            .collect(Collectors.toSet());
                    totalsByExam.put(entry.getKey(), EduMobileExamAggregate.calculate(
                            student.getId(), ownRows.getFirst().getClassId(), ownRows.getFirst().getGradeId(),
                            ownRows, cohort, expectedSubjects));
                }
                return null;
            });
        }
        return scores.stream().map(item -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.getId()); row.put("examId", item.getExamId());
            row.put("examName", Optional.ofNullable(exams.get(item.getExamId())).map(EduExamDO::getName).orElse(""));
            row.put("examStartDate", Optional.ofNullable(exams.get(item.getExamId())).map(EduExamDO::getStartDate).orElse(null));
            row.put("subjectId", item.getSubjectId());
            row.put("subjectName", Optional.ofNullable(subjects.get(item.getSubjectId())).map(EduSubjectDO::getName).orElse(""));
            row.put("score", item.getScore()); row.put("fullScore", item.getFullScore());
            row.put("classRank", item.getRankNo()); row.put("classRankTotal", item.getRankTotal());
            row.put("gradeRank", item.getGradeRankNo()); row.put("gradeRankTotal", item.getGradeRankTotal());
            row.put("absent", item.getAbsentFlag());
            EduMobileExamAggregate.Result total = totalsByExam.get(item.getExamId());
            if (total != null) {
                row.put("examTotalScore", total.score()); row.put("examTotalFullScore", total.fullScore());
                row.put("examComplete", total.complete());
                row.put("examClassRank", total.classRank().number());
                row.put("examClassRankTotal", total.classRank().participants());
                row.put("examGradeRank", total.gradeRank().number());
                row.put("examGradeRankTotal", total.gradeRank().participants());
            }
            return row;
        }).toList();
    }

    static boolean isPublishedExamForStudent(EduExamDO exam, EduStudentDO student) {
        return exam != null && student != null && Objects.equals(exam.getStatus(), 1)
                && Objects.equals(exam.getSchoolId(), student.getSchoolId());
    }

    private void applyLiveClassRank(EduExamScoreDO target, List<EduExamScoreDO> examScores) {
        List<EduExamScoreDO> normal = examScores.stream()
                .filter(item -> Objects.equals(item.getClassId(), target.getClassId()))
                .filter(item -> !Boolean.TRUE.equals(item.getAbsentFlag()) && item.getScore() != null)
                .sorted(Comparator.comparing(EduExamScoreDO::getScore).reversed()
                        .thenComparing(EduExamScoreDO::getStudentId))
                .toList();
        target.setRankTotal(normal.size());
        if (Boolean.TRUE.equals(target.getAbsentFlag()) || target.getScore() == null) {
            target.setRankNo(null);
            return;
        }
        int rank = 0;
        java.math.BigDecimal previous = null;
        for (int index = 0; index < normal.size(); index++) {
            EduExamScoreDO item = normal.get(index);
            if (previous == null || item.getScore().compareTo(previous) != 0) rank = index + 1;
            if (Objects.equals(item.getStudentId(), target.getStudentId())) {
                target.setRankNo(rank);
                return;
            }
            previous = item.getScore();
        }
        target.setRankNo(null);
    }

    public EduLearningAnalysisRespVO getMyAnalysis() {
        return analyze(identityService.requireStudent());
    }

    public EduLearningAnalysisRespVO getChildAnalysis(Long studentId) {
        return analyze(identityService.requireGuardianChild(studentId));
    }

    private EduLearningAnalysisRespVO analyze(EduStudentDO student) {
        EduLearningAnalysisReqVO req = new EduLearningAnalysisReqVO();
        req.setScopeType("SELF"); req.setScopeId(student.getId());
        return learningAnalysisService.analyze(req);
    }

    public List<Map<String, Object>> getTeacherClasses() {
        List<EduTeachingAssignmentDO> assignments = new ArrayList<>(identityService.getActiveTeacherAssignments()
                .stream().filter(item -> item.getClassId() != null && item.getSubjectId() != null)
                .collect(Collectors.toMap(
                        item -> item.getClassId() + ":" + item.getSubjectId(),
                        Function.identity(), (left, right) -> left, LinkedHashMap::new)).values());
        if (assignments.isEmpty()) return List.of();
        Set<Long> classIds = assignments.stream().map(EduTeachingAssignmentDO::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, EduClassDO> classes = DataPermissionUtils.executeIgnore(() -> classMapper.selectBatchIds(classIds))
                .stream().collect(Collectors.toMap(EduClassDO::getId, Function.identity()));
        Set<Long> gradeIds = classes.values().stream().map(EduClassDO::getGradeId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, EduGradeDO> grades = gradeIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                gradeMapper.selectBatchIds(gradeIds)).stream()
                .collect(Collectors.toMap(EduGradeDO::getId, Function.identity()));
        Set<Long> campusIds = classes.values().stream().map(EduClassDO::getCampusId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, EduCampusDO> campuses = campusIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                campusMapper.selectBatchIds(campusIds)).stream()
                .collect(Collectors.toMap(EduCampusDO::getId, Function.identity()));
        Set<Long> subjectIds = assignments.stream().map(EduTeachingAssignmentDO::getSubjectId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(() ->
                subjectMapper.selectBatchIds(subjectIds)).stream()
                .collect(Collectors.toMap(EduSubjectDO::getId, Function.identity()));
        Map<Long, Long> studentCounts = DataPermissionUtils.executeIgnore(() ->
                        studentMapper.selectListByClassIds(classIds)).stream()
                .filter(student -> student.getClassId() != null)
                .collect(Collectors.groupingBy(EduStudentDO::getClassId, Collectors.counting()));
        return assignments.stream().map(item -> {
            Map<String, Object> row = new LinkedHashMap<>();
            EduClassDO clazz = classes.get(item.getClassId());
            row.put("classId", item.getClassId()); row.put("className", clazz == null ? "" : clazz.getName());
            row.put("gradeId", clazz == null ? null : clazz.getGradeId());
            EduGradeDO grade = clazz == null ? null : grades.get(clazz.getGradeId());
            row.put("gradeName", grade == null ? "" : grade.getName());
            row.put("campusId", clazz == null ? null : clazz.getCampusId());
            EduCampusDO campus = clazz == null ? null : campuses.get(clazz.getCampusId());
            row.put("campusName", campus == null ? "" : campus.getName());
            row.put("classroomName", clazz == null ? "" : clazz.getClassroomName());
            row.put("studentCount", studentCounts.getOrDefault(item.getClassId(), 0L));
            row.put("subjectId", item.getSubjectId());
            EduSubjectDO subject = subjects.get(item.getSubjectId());
            row.put("subjectName", subject == null ? "" : subject.getName());
            row.put("roleType", item.getRoleType()); row.put("mainFlag", item.getMainFlag());
            return row;
        }).toList();
    }

    public List<EduMobileStudentSimpleRespVO> getTeacherClassStudents(Long classId) {
        identityService.requireTeacherScope(classId, null);
        return studentMapper.selectListByClassIds(List.of(classId)).stream().map(student -> {
            EduMobileStudentSimpleRespVO result = new EduMobileStudentSimpleRespVO();
            result.setId(student.getId());
            result.setName(student.getName());
            result.setStudentNo(student.getStudentNo());
            return result;
        }).toList();
    }

    public List<EduExamScoreDO> getTeacherClassScores(Long classId, Long subjectId) {
        Set<Long> subjectIds = getTeacherSubjectIds(classId);
        if (subjectId != null && !subjectIds.contains(subjectId)) throw exception(DATA_SCOPE_DENIED);
        List<EduExamScoreDO> scores = scoreMapper.selectListByClassId(classId).stream()
                .filter(item -> subjectIds.contains(item.getSubjectId()))
                .filter(item -> subjectId == null || Objects.equals(item.getSubjectId(), subjectId)).toList();
        enrichTeacherScores(scores);
        return scores;
    }

    /**
     * 成绩行已由当前教师的有效“班级 + 学科”任教关系收敛；考试、学科、满分和排名
     * 只是这些授权行的展示引用。按授权 ID 精确补全，防止后台通用数据权限把名称与排名过滤为空。
     */
    private void enrichTeacherScores(List<EduExamScoreDO> scores) {
        if (scores.isEmpty()) return;
        Set<Long> examIds = scores.stream().map(EduExamScoreDO::getExamId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> subjectIds = scores.stream().map(EduExamScoreDO::getSubjectId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        DataPermissionUtils.executeIgnore(() -> {
            Map<Long, EduExamDO> exams = examIds.isEmpty() ? Map.of() : examMapper.selectBatchIds(examIds).stream()
                    .collect(Collectors.toMap(EduExamDO::getId, Function.identity()));
            Map<Long, EduSubjectDO> subjects = subjectIds.isEmpty() ? Map.of()
                    : subjectMapper.selectBatchIds(subjectIds).stream()
                    .collect(Collectors.toMap(EduSubjectDO::getId, Function.identity()));
            Map<String, List<EduExamScoreDO>> cohorts = new HashMap<>();
            for (EduExamScoreDO score : scores) {
                EduExamDO exam = exams.get(score.getExamId());
                score.setExamName(exam == null ? "" : exam.getName());
                score.setExamStartDate(exam == null ? null : exam.getStartDate());
                EduSubjectDO subject = subjects.get(score.getSubjectId());
                score.setSubjectName(subject == null ? "" : subject.getName());
                EduExamSubjectDO examSubject = examSubjectMapper.selectByExamAndSubject(
                        score.getExamId(), score.getSubjectId());
                if (examSubject != null) score.setFullScore(examSubject.getFullScore());
                EduExamRankSnapshotDO classRank = rankSnapshotMapper.selectRank(
                        score.getExamId(), score.getStudentId(), score.getSubjectId(), 1);
                EduExamRankSnapshotDO gradeRank = rankSnapshotMapper.selectRank(
                        score.getExamId(), score.getStudentId(), score.getSubjectId(), 2);
                if (classRank != null) {
                    score.setRankNo(classRank.getRankNo());
                    score.setRankTotal(classRank.getParticipantCount());
                }
                if (gradeRank != null) {
                    score.setGradeRankNo(gradeRank.getRankNo());
                    score.setGradeRankTotal(gradeRank.getParticipantCount());
                }
                String cohortKey = score.getExamId() + ":" + score.getSubjectId();
                List<EduExamScoreDO> cohort = cohorts.computeIfAbsent(cohortKey,
                        key -> scoreMapper.selectList(score.getExamId(), score.getSubjectId()));
                applyLiveClassRank(score, cohort);
            }
            return null;
        });
    }

    public EduLearningAnalysisRespVO getTeacherClassAnalysis(Long classId, Long subjectId) {
        // 聚合分析不支持传入多个学科；强制指定任教学科，避免无参数时返回班级全部成绩。
        if (subjectId == null || !getTeacherSubjectIds(classId).contains(subjectId)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduLearningAnalysisReqVO req = new EduLearningAnalysisReqVO();
        req.setScopeType("CLASS"); req.setScopeId(classId); req.setSubjectId(subjectId);
        return learningAnalysisService.analyze(req);
    }

    /**
     * 为 Agent V2 提供“我的任教班级”分析上下文。
     *
     * <p>移动端教师通常只说“分析我的班级成绩”。当有效任教关系只有一个时，服务端可以
     * 安全地自动确定班级和学科；存在多个候选时只返回当前教师自己的候选项，让 Agent
     * 请用户选择，绝不能猜测或扩大到其他班级。</p>
     */
    public Map<String, Object> getTeacherClassAnalysisContext(Long classId, Long subjectId) {
        List<Map<String, Object>> assignments = getTeacherClasses().stream()
                .filter(item -> classId == null || Objects.equals(item.get("classId"), classId))
                .filter(item -> subjectId == null || Objects.equals(item.get("subjectId"), subjectId))
                .distinct().toList();
        if (assignments.isEmpty()) throw exception(DATA_SCOPE_DENIED);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("options", assignments);
        if (assignments.size() != 1) {
            result.put("requiresSelection", true);
            result.put("message", "当前有多个任教班级或学科，请从 options 中选择 classId 和 subjectId 后重新查询");
            return result;
        }

        Map<String, Object> selected = assignments.getFirst();
        Long selectedClassId = ((Number) selected.get("classId")).longValue();
        Long selectedSubjectId = ((Number) selected.get("subjectId")).longValue();
        result.put("requiresSelection", false);
        result.put("classId", selectedClassId);
        result.put("className", selected.get("className"));
        result.put("gradeId", selected.get("gradeId"));
        result.put("gradeName", selected.get("gradeName"));
        result.put("subjectId", selectedSubjectId);
        result.put("subjectName", selected.get("subjectName"));
        result.put("analysis", getTeacherClassAnalysis(selectedClassId, selectedSubjectId));
        return result;
    }

    public List<EduExamScoreDO> getTeacherStudentScores(Long classId, Long studentId, Long subjectId) {
        requireTeacherStudentScope(classId, studentId, subjectId);
        return getTeacherClassScores(classId, subjectId).stream()
                .filter(item -> Objects.equals(item.getStudentId(), studentId)).toList();
    }

    /**
     * 移动端教师查看某个学生时的统一边界校验。
     * <p>
     * 不能仅按学生 ID 读取成长档案：调用方必须同时具备该班级、该学科的有效任教关系，
     * 且目标学生当前仍属于该班级。成绩、成长记录等学生详情接口复用此校验，避免出现
     * 一个入口收紧、另一个入口绕过的横向越权问题。
     */
    public void requireTeacherStudentScope(Long classId, Long studentId, Long subjectId) {
        if (studentId == null || subjectId == null || !getTeacherSubjectIds(classId).contains(subjectId)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduStudentDO student = studentMapper.selectById(studentId);
        if (student == null || !Objects.equals(student.getClassId(), classId)) throw exception(DATA_SCOPE_DENIED);
    }

    private Set<Long> getTeacherSubjectIds(Long classId) {
        Set<Long> subjectIds = identityService.getActiveTeacherAssignments().stream()
                .filter(item -> Objects.equals(item.getClassId(), classId))
                .map(EduTeachingAssignmentDO::getSubjectId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (subjectIds.isEmpty()) throw exception(DATA_SCOPE_DENIED);
        return subjectIds;
    }
}
