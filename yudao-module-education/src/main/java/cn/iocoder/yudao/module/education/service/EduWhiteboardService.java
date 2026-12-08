package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/** 教学白板第一阶段：元数据、多页画布和精确任课权限。 */
@Service
public class EduWhiteboardService {

    private static final String PUBLIC_WHITEBOARD_MAINTAIN_PERMISSION =
            "edu:whiteboard:template-manage";

    @Resource private EduWhiteboardMapper whiteboardMapper;
    @Resource private EduWhiteboardPageMapper pageMapper;
    @Resource private EduWhiteboardVersionMapper versionMapper;
    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduTeachingAssignmentMapper assignmentMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduSubjectMapper subjectMapper;
    @Resource private EduAcademicYearMapper academicYearMapper;
    @Resource private EduSemesterMapper semesterMapper;
    @Resource private PermissionApi permissionApi;

    public PageResult<EduWhiteboardDO> getPage(EduWhiteboardPageReqVO reqVO) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isContentManagementAllowed()) throw exception(DATA_SCOPE_DENIED);
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        PageResult<EduWhiteboardDO> result = whiteboardMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), userId, scope);
        result.getList().forEach(item -> item.setEditable(canEdit(item)));
        return result;
    }

    public EduWhiteboardDetailRespVO getDetail(Long id) {
        EduWhiteboardDO whiteboard = validateAccessible(id);
        boolean editable = canEdit(whiteboard);
        whiteboard.setEditable(editable);
        return new EduWhiteboardDetailRespVO(whiteboard,
                pageMapper.selectListByWhiteboardId(id), editable);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(EduWhiteboardSaveReqVO reqVO) {
        validateReferencesAndScope(reqVO);
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (reqVO.getId() == null) {
            EduWhiteboardDO whiteboard = toEntity(reqVO);
            whiteboard.setSchoolId(managementService.getCurrentSchoolId());
            whiteboard.setOwnerUserId(userId);
            EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
            whiteboard.setOwnerTeacherId(teacher == null ? null : teacher.getId());
            // 新建白板一律从草稿开始。发布/归档必须经过独立的 status 接口，
            // 避免只有 create 权限的用户借助保存接口绕过 publish 权限。
            whiteboard.setStatus(0);
            whiteboard.setWhiteboardType(0);
            whiteboard.setSemesterId(resolveSemesterId(reqVO));
            whiteboard.setPageCount(1);
            whiteboard.setCurrentPageNo(1);
            whiteboard.setVersion(1);
            whiteboard.setLastSavedTime(LocalDateTime.now());
            whiteboardMapper.insert(whiteboard);
            EduWhiteboardPageDO firstPage = new EduWhiteboardPageDO();
            firstPage.setTenantId(TenantContextHolder.getRequiredTenantId());
            firstPage.setWhiteboardId(whiteboard.getId());
            firstPage.setPageNo(1);
            firstPage.setTitle("第 1 页");
            firstPage.setBackgroundType(0);
            firstPage.setBackgroundValue("");
            firstPage.setContentJson("[]");
            firstPage.setThumbnailUrl("");
            firstPage.setVersion(1);
            pageMapper.insert(firstPage);
            createVersion(whiteboard.getId(), 1, 1, List.of(toSnapshotPage(firstPage)), 1, "创建白板");
            return whiteboard.getId();
        }
        EduWhiteboardDO old = validateEditable(reqVO.getId());
        EduWhiteboardDO update = toEntity(reqVO);
        update.setSemesterId(resolveSemesterId(reqVO));
        update.setOwnerUserId(null);
        update.setOwnerTeacherId(null);
        update.setPageCount(null);
        update.setCurrentPageNo(null);
        update.setVersion(null);
        // 元数据保存不负责状态流转，状态只能由 updateStatus 修改。
        update.setStatus(null);
        update.setLastSavedTime(old.getLastSavedTime());
        whiteboardMapper.updateById(update);
        return old.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void saveContent(EduWhiteboardContentSaveReqVO reqVO) {
        EduWhiteboardDO whiteboard = validateEditable(reqVO.getWhiteboardId());
        HashSet<Integer> pageNumbers = new HashSet<>();
        for (EduWhiteboardContentSaveReqVO.Page page : reqVO.getPages()) {
            if (!pageNumbers.add(page.getPageNo())) {
                throw exception(WHITEBOARD_CONTENT_INVALID, "页码不能重复");
            }
            try {
                Object value = JsonUtils.parseObject(page.getContentJson(), Object.class);
                if (!(value instanceof List<?>)) {
                    throw new IllegalArgumentException("画布内容必须是元素数组");
                }
            } catch (RuntimeException ex) {
                throw exception(WHITEBOARD_CONTENT_INVALID, "第 " + page.getPageNo() + " 页内容不是有效 JSON");
            }
        }
        if (!pageNumbers.contains(reqVO.getCurrentPageNo())) {
            throw exception(WHITEBOARD_CONTENT_INVALID, "当前页不存在");
        }
        pageMapper.deleteByWhiteboardId(whiteboard.getId(), TenantContextHolder.getRequiredTenantId());
        int nextVersion = whiteboard.getVersion() + 1;
        for (EduWhiteboardContentSaveReqVO.Page source : reqVO.getPages()) {
            EduWhiteboardPageDO page = new EduWhiteboardPageDO();
            page.setTenantId(TenantContextHolder.getRequiredTenantId());
            page.setWhiteboardId(whiteboard.getId());
            page.setPageNo(source.getPageNo());
            page.setTitle(StrUtil.blankToDefault(source.getTitle(), "第 " + source.getPageNo() + " 页"));
            page.setBackgroundType(source.getBackgroundType());
            page.setBackgroundValue(StrUtil.nullToEmpty(source.getBackgroundValue()));
            page.setContentJson(source.getContentJson());
            page.setThumbnailUrl(StrUtil.nullToEmpty(source.getThumbnailUrl()));
            page.setVersion(nextVersion);
            pageMapper.insert(page);
        }
        EduWhiteboardDO update = new EduWhiteboardDO();
        update.setId(whiteboard.getId());
        update.setPageCount(reqVO.getPages().size());
        update.setCurrentPageNo(reqVO.getCurrentPageNo());
        update.setVersion(nextVersion);
        update.setLastSavedTime(LocalDateTime.now());
        whiteboardMapper.updateById(update);
        createVersion(whiteboard.getId(), nextVersion, reqVO.getCurrentPageNo(), reqVO.getPages(),
                reqVO.getSaveType() == null ? 0 : reqVO.getSaveType(), reqVO.getVersionRemark());
    }

    public List<EduWhiteboardVersionRespVO> getVersionList(Long whiteboardId) {
        validateAccessible(whiteboardId);
        return versionMapper.selectRecentList(whiteboardId).stream().map(item -> {
            EduWhiteboardVersionRespVO result = new EduWhiteboardVersionRespVO();
            result.setId(item.getId());
            result.setVersionNo(item.getVersionNo());
            result.setPageCount(item.getPageCount());
            result.setSaveType(item.getSaveType());
            result.setRemark(item.getRemark());
            result.setCreateTime(item.getCreateTime());
            return result;
        }).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public void restoreVersion(Long whiteboardId, Long versionId) {
        validateEditable(whiteboardId);
        EduWhiteboardVersionDO version = versionMapper.selectById(versionId);
        if (version == null || !Objects.equals(version.getWhiteboardId(), whiteboardId)) {
            throw exception(WHITEBOARD_VERSION_NOT_EXISTS);
        }
        EduWhiteboardContentSaveReqVO snapshot = JsonUtils.parseObject(
                version.getSnapshotJson(), EduWhiteboardContentSaveReqVO.class);
        if (snapshot == null || snapshot.getPages() == null || snapshot.getPages().isEmpty()) {
            throw exception(WHITEBOARD_VERSION_NOT_EXISTS);
        }
        snapshot.setWhiteboardId(whiteboardId);
        snapshot.setSaveType(2);
        snapshot.setVersionRemark("恢复自版本 V" + version.getVersionNo());
        saveContent(snapshot);
    }

    public void updateStatus(EduWhiteboardStatusReqVO reqVO) {
        EduWhiteboardDO whiteboard = validateEditable(reqVO.getId());
        if (reqVO.getStatus() == 1 && whiteboard.getPageCount() < 1) {
            throw exception(WHITEBOARD_CONTENT_INVALID, "空白板不能发布");
        }
        EduWhiteboardDO update = new EduWhiteboardDO();
        update.setId(reqVO.getId());
        update.setStatus(reqVO.getStatus());
        whiteboardMapper.updateById(update);
    }

    /**
     * 个人白板共享为公共模板时，创建者可以主动共享；共享后只有公共模板维护者可继续修改。
     * 取消共享属于学校公共资产管理操作，只允许公共模板维护者执行。
     */
    public void updateType(EduWhiteboardTypeReqVO reqVO) {
        EduWhiteboardDO whiteboard = validateAccessible(reqVO.getId());
        if (Objects.equals(whiteboard.getWhiteboardType(), reqVO.getWhiteboardType())) return;
        boolean owner = Objects.equals(whiteboard.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId());
        boolean publicMaintainer = canMaintainPublicWhiteboard();
        if (Objects.equals(reqVO.getWhiteboardType(), 1)) {
            if (!owner && !publicMaintainer) throw exception(WHITEBOARD_EDIT_DENIED);
            if (!Objects.equals(whiteboard.getStatus(), 1)) {
                throw exception(WHITEBOARD_CONTENT_INVALID, "只有已发布白板才能共享到公共模板库");
            }
        } else if (!publicMaintainer) {
            throw exception(WHITEBOARD_EDIT_DENIED);
        }
        EduWhiteboardDO update = new EduWhiteboardDO();
        update.setId(whiteboard.getId());
        update.setWhiteboardType(reqVO.getWhiteboardType());
        whiteboardMapper.updateById(update);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long copy(Long id) {
        EduWhiteboardDO source = validateAccessible(id);
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardDO target = new EduWhiteboardDO();
        copyMetadata(source, target);
        target.setId(null);
        target.setTitle(source.getTitle() + " - 副本");
        target.setOwnerUserId(userId);
        EduTeacherDO teacher = teacherMapper.selectByUserId(userId);
        target.setOwnerTeacherId(teacher == null ? null : teacher.getId());
        target.setStatus(0);
        target.setVersion(1);
        target.setLastSavedTime(LocalDateTime.now());
        whiteboardMapper.insert(target);
        for (EduWhiteboardPageDO sourcePage : pageMapper.selectListByWhiteboardId(source.getId())) {
            EduWhiteboardPageDO page = new EduWhiteboardPageDO();
            page.setTenantId(TenantContextHolder.getRequiredTenantId());
            page.setWhiteboardId(target.getId());
            page.setPageNo(sourcePage.getPageNo());
            page.setTitle(sourcePage.getTitle());
            page.setBackgroundType(sourcePage.getBackgroundType());
            page.setBackgroundValue(sourcePage.getBackgroundValue());
            page.setContentJson(sourcePage.getContentJson());
            page.setThumbnailUrl(sourcePage.getThumbnailUrl());
            page.setVersion(1);
            pageMapper.insert(page);
        }
        createVersion(target.getId(), 1, target.getCurrentPageNo(),
                pageMapper.selectListByWhiteboardId(target.getId()).stream().map(this::toSnapshotPage).toList(),
                1, "复制自白板 " + source.getId());
        return target.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        validateEditable(id);
        pageMapper.deleteByWhiteboardId(id, TenantContextHolder.getRequiredTenantId());
        whiteboardMapper.deleteById(id);
    }

    private void validateReferencesAndScope(EduWhiteboardSaveReqVO reqVO) {
        Long schoolId = managementService.getCurrentSchoolId();
        if (reqVO.getAcademicYearId() != null) {
            EduAcademicYearDO year = academicYearMapper.selectById(reqVO.getAcademicYearId());
            if (year == null || !Objects.equals(year.getSchoolId(), schoolId)) throw exception(ACADEMIC_YEAR_NOT_EXISTS);
        }
        EduClassDO clazz = null;
        if (reqVO.getClassId() != null) {
            clazz = classMapper.selectById(reqVO.getClassId());
            if (clazz == null || !Objects.equals(clazz.getSchoolId(), schoolId)) throw exception(CLASS_NOT_EXISTS);
            if (reqVO.getCampusId() != null && !Objects.equals(clazz.getCampusId(), reqVO.getCampusId())
                    || reqVO.getGradeId() != null && !Objects.equals(clazz.getGradeId(), reqVO.getGradeId())) {
                throw exception(DATA_SCOPE_DENIED);
            }
        }
        if (reqVO.getSubjectId() != null) {
            EduSubjectDO subject = subjectMapper.selectById(reqVO.getSubjectId());
            if (subject == null || !Objects.equals(subject.getSchoolId(), schoolId)) throw exception(SUBJECT_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isContentManagementAllowed()) throw exception(DATA_SCOPE_DENIED);
        if (!scope.isAllSchool() && !scope.permitsTeachingClass(reqVO.getSubjectId(), reqVO.getClassId())
                && !scope.permitsTeachingContent(reqVO.getSubjectId(), reqVO.getGradeId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        if (reqVO.getTeachingAssignmentId() != null) {
            EduTeachingAssignmentDO assignment = assignmentMapper.selectById(reqVO.getTeachingAssignmentId());
            if (assignment == null || !Objects.equals(assignment.getSchoolId(), schoolId)
                    || reqVO.getClassId() != null && !Objects.equals(assignment.getClassId(), reqVO.getClassId())
                    || reqVO.getSubjectId() != null && !Objects.equals(assignment.getSubjectId(), reqVO.getSubjectId())) {
                throw exception(ASSIGNMENT_NOT_EXISTS);
            }
        }
    }

    EduWhiteboardDO validateAccessible(Long id) {
        EduWhiteboardDO whiteboard = id == null ? null : whiteboardMapper.selectById(id);
        if (whiteboard == null || !Objects.equals(whiteboard.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(WHITEBOARD_NOT_EXISTS);
        }
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!canAccess(whiteboard, scope, SecurityFrameworkUtils.getLoginUserId())) {
            // 对无权访问者也返回“不存在”，避免通过编号探测其他教师的备课草稿。
            throw exception(WHITEBOARD_NOT_EXISTS);
        }
        return whiteboard;
    }

    static boolean canAccess(EduWhiteboardDO whiteboard, EduDataScope scope, Long userId) {
        boolean owner = Objects.equals(whiteboard.getOwnerUserId(), userId);
        boolean organizationManager = scope.isBroadTeachingContent()
                && scope.permits(whiteboard.getCampusId(), whiteboard.getGradeId(), whiteboard.getClassId());
        boolean permittedPublicBoard = Objects.equals(whiteboard.getWhiteboardType(), 1)
                && (scope.permitsTeachingClass(whiteboard.getSubjectId(), whiteboard.getClassId())
                || scope.permitsTeachingContent(whiteboard.getSubjectId(), whiteboard.getGradeId()));
        return scope.isContentManagementAllowed()
                && (scope.isAllSchool() || owner || organizationManager || permittedPublicBoard);
    }

    private EduWhiteboardDO validateEditable(Long id) {
        EduWhiteboardDO whiteboard = validateAccessible(id);
        if (!canEdit(whiteboard)) throw exception(WHITEBOARD_EDIT_DENIED);
        return whiteboard;
    }

    /**
     * 供白板智能能力复用的统一可编辑性校验。
     * 智能接口不能因为通过 Agent V2 调用就绕过个人白板/公共模板规则。
     */
    public EduWhiteboardDO getEditableForIntelligence(Long id) {
        return validateEditable(id);
    }

    private boolean canEdit(EduWhiteboardDO whiteboard) {
        if (Objects.equals(whiteboard.getWhiteboardType(), 1)) {
            return canMaintainPublicWhiteboard();
        }
        // 数据范围只决定“能否查看/复制”，不能扩大为修改他人个人草稿。
        return Objects.equals(whiteboard.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId());
    }

    private boolean canMaintainPublicWhiteboard() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduDataScope scope = dataScopeService.resolveCurrent();
        return scope.isAllSchool() || userId != null
                && permissionApi.hasAnyPermissions(userId, PUBLIC_WHITEBOARD_MAINTAIN_PERMISSION);
    }

    private Long resolveSemesterId(EduWhiteboardSaveReqVO source) {
        if (source.getAcademicYearId() == null || source.getSemester() == null) return null;
        EduSemesterDO semester = semesterMapper.selectBySchoolYearAndNo(
                source.getAcademicYearId(), source.getSemester());
        if (semester == null) throw exception(SEMESTER_NOT_EXISTS);
        return semester.getId();
    }

    private EduWhiteboardContentSaveReqVO.Page toSnapshotPage(EduWhiteboardPageDO source) {
        EduWhiteboardContentSaveReqVO.Page target = new EduWhiteboardContentSaveReqVO.Page();
        target.setPageNo(source.getPageNo());
        target.setTitle(source.getTitle());
        target.setBackgroundType(source.getBackgroundType());
        target.setBackgroundValue(source.getBackgroundValue());
        target.setContentJson(source.getContentJson());
        target.setThumbnailUrl(source.getThumbnailUrl());
        return target;
    }

    private void createVersion(Long whiteboardId, Integer versionNo, Integer currentPageNo,
                               List<EduWhiteboardContentSaveReqVO.Page> pages,
                               Integer saveType, String remark) {
        EduWhiteboardContentSaveReqVO snapshot = new EduWhiteboardContentSaveReqVO();
        snapshot.setWhiteboardId(whiteboardId);
        snapshot.setCurrentPageNo(currentPageNo);
        snapshot.setPages(pages);
        EduWhiteboardVersionDO version = new EduWhiteboardVersionDO();
        version.setTenantId(TenantContextHolder.getRequiredTenantId());
        version.setWhiteboardId(whiteboardId);
        version.setVersionNo(versionNo);
        version.setPageCount(pages.size());
        version.setSnapshotJson(JsonUtils.toJsonString(snapshot));
        version.setSaveType(saveType);
        version.setRemark(StrUtil.nullToEmpty(remark));
        versionMapper.insert(version);
    }

    private EduWhiteboardDO toEntity(EduWhiteboardSaveReqVO source) {
        EduWhiteboardDO target = new EduWhiteboardDO();
        target.setId(source.getId());
        target.setTeachingAssignmentId(source.getTeachingAssignmentId());
        target.setAcademicYearId(source.getAcademicYearId());
        target.setSemester(source.getSemester());
        target.setCampusId(source.getCampusId());
        target.setGradeId(source.getGradeId());
        target.setClassId(source.getClassId());
        target.setSubjectId(source.getSubjectId());
        target.setTitle(StrUtil.trim(source.getTitle()));
        target.setDescription(StrUtil.nullToEmpty(source.getDescription()));
        target.setCoverUrl(StrUtil.nullToEmpty(source.getCoverUrl()));
        target.setStatus(source.getStatus());
        target.setRemark(StrUtil.nullToEmpty(source.getRemark()));
        return target;
    }

    private void copyMetadata(EduWhiteboardDO source, EduWhiteboardDO target) {
        target.setTenantId(TenantContextHolder.getRequiredTenantId());
        target.setSchoolId(source.getSchoolId());
        target.setTeachingAssignmentId(source.getTeachingAssignmentId());
        target.setAcademicYearId(source.getAcademicYearId());
        target.setSemesterId(source.getSemesterId());
        target.setSemester(source.getSemester());
        target.setCampusId(source.getCampusId());
        target.setGradeId(source.getGradeId());
        target.setClassId(source.getClassId());
        target.setSubjectId(source.getSubjectId());
        target.setTitle(source.getTitle());
        target.setDescription(source.getDescription());
        target.setCoverUrl(source.getCoverUrl());
        target.setWhiteboardType(source.getWhiteboardType());
        target.setPageCount(source.getPageCount());
        target.setCurrentPageNo(source.getCurrentPageNo());
        target.setRemark(source.getRemark());
    }
}
