package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardAssetPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardAssetSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetKnowledgeRelDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardAssetKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardAssetMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.WHITEBOARD_ASSET_INVALID;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.WHITEBOARD_ASSET_NOT_EXISTS;

/** 白板学科组件素材库；查询和写入都在服务端执行教育数据范围校验。 */
@Service
public class EduWhiteboardAssetService {

    private static final String PUBLIC_ASSET_MAINTAIN_PERMISSION = "edu:whiteboard:template-manage";
    private static final Set<String> SUPPORTED_COMPONENT_TYPES = Set.of(
            "function-graph", "knowledge-card", "parallel-text", "history-timeline",
            "physics-formula-card", "physics-circuit-card", "chemistry-equation-card",
            "chemistry-apparatus-card", "biology-process-card", "biology-diagram-card",
            "geography-concept-card", "geography-map-card");

    @Resource private EduWhiteboardAssetMapper assetMapper;
    @Resource private EduWhiteboardAssetKnowledgeRelMapper relationMapper;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;
    @Resource private EduWhiteboardService whiteboardService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private EduManagementService managementService;
    @Resource private PermissionApi permissionApi;

    public PageResult<EduWhiteboardAssetDO> getPage(EduWhiteboardAssetPageReqVO reqVO) {
        EduDataScope scope = requireContentScope();
        PageResult<EduWhiteboardAssetDO> result = assetMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), SecurityFrameworkUtils.getLoginUserId(), scope);
        enrich(result.getList());
        return result;
    }

    public EduWhiteboardAssetDO get(Long id) {
        EduWhiteboardAssetDO asset = validateReadable(id);
        enrich(List.of(asset));
        return asset;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long save(EduWhiteboardAssetSaveReqVO reqVO) {
        EduDataScope scope = requireContentScope();
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardDO sourceBoard = whiteboardService.getEditableForIntelligence(reqVO.getSourceWhiteboardId());
        validateSourceScope(reqVO, sourceBoard, scope);
        validateElement(reqVO);
        List<EduKnowledgePointDO> points = validateKnowledgePoints(reqVO);

        EduWhiteboardAssetDO asset;
        if (reqVO.getId() == null) {
            if (Objects.equals(reqVO.getAssetType(), 1)) requirePublicMaintainPermission();
            asset = new EduWhiteboardAssetDO();
            asset.setTenantId(TenantContextHolder.getRequiredTenantId());
            asset.setSchoolId(managementService.getCurrentSchoolId());
            asset.setOwnerUserId(userId);
            asset.setUseCount(0);
        } else {
            asset = validateReadable(reqVO.getId());
            requireWritable(asset);
            if (!Objects.equals(asset.getAssetType(), reqVO.getAssetType())
                    && Objects.equals(reqVO.getAssetType(), 1)) requirePublicMaintainPermission();
        }
        copy(reqVO, asset);
        if (reqVO.getStatus() == null) asset.setStatus(0);
        if (reqVO.getId() == null) assetMapper.insert(asset); else assetMapper.updateById(asset);
        replaceKnowledgeRelations(asset.getId(), points);
        return asset.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        EduWhiteboardAssetDO asset = validateReadable(id);
        requireWritable(asset);
        relationMapper.deleteByAssetId(asset.getId(), TenantContextHolder.getRequiredTenantId());
        assetMapper.deleteById(asset.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardAssetDO use(Long id) {
        EduWhiteboardAssetDO asset = validateReadable(id);
        if (!Objects.equals(asset.getStatus(), 0)) throw exception(WHITEBOARD_ASSET_NOT_EXISTS);
        assetMapper.incrementUseCount(asset.getId(), TenantContextHolder.getRequiredTenantId());
        asset.setUseCount((asset.getUseCount() == null ? 0 : asset.getUseCount()) + 1);
        enrich(List.of(asset));
        return asset;
    }

    private EduDataScope requireContentScope() {
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isContentManagementAllowed()) throw exception(DATA_SCOPE_DENIED);
        return scope;
    }

    private void validateSourceScope(EduWhiteboardAssetSaveReqVO reqVO, EduWhiteboardDO board,
                                     EduDataScope scope) {
        if (!Objects.equals(board.getSubjectId(), reqVO.getSubjectId())
                || !Objects.equals(board.getGradeId(), reqVO.getGradeId())
                || !Objects.equals(board.getSemester(), reqVO.getSemester())) {
            throw exception(WHITEBOARD_ASSET_INVALID, "素材学科、年级和学期必须与来源白板一致");
        }
        if (!scope.permitsTeachingContent(reqVO.getSubjectId(), reqVO.getGradeId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
    }

    private void validateElement(EduWhiteboardAssetSaveReqVO reqVO) {
        if (!SUPPORTED_COMPONENT_TYPES.contains(reqVO.getComponentType())) {
            throw exception(WHITEBOARD_ASSET_INVALID, "只允许保存可编辑的学科组件");
        }
        Object parsed;
        try {
            parsed = JsonUtils.parseObject(reqVO.getElementJson(), Object.class);
        } catch (RuntimeException exception) {
            throw exception(WHITEBOARD_ASSET_INVALID, "组件 JSON 格式错误");
        }
        List<?> elements = parsed instanceof List<?> list ? list : List.of(parsed);
        if (elements.isEmpty() || elements.size() > 20 || elements.stream().anyMatch(item -> !(item instanceof Map))) {
            throw exception(WHITEBOARD_ASSET_INVALID, "组件包必须包含 1 到 20 个白板元素");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> maps = (List<Map<String, Object>>) (List<?>) elements;
        boolean componentFound = maps.stream().anyMatch(element ->
                Objects.equals(reqVO.getComponentType(), element.get("type")));
        if (!componentFound) {
            throw exception(WHITEBOARD_ASSET_INVALID, "组件类型与内容不一致");
        }
        boolean invalidId = maps.stream().map(element -> element.get("id"))
                .anyMatch(id -> !(id instanceof String value) || StrUtil.isBlank(value));
        if (invalidId) {
            throw exception(WHITEBOARD_ASSET_INVALID, "组件缺少元素编号");
        }
    }

    private List<EduKnowledgePointDO> validateKnowledgePoints(EduWhiteboardAssetSaveReqVO reqVO) {
        List<Long> ids = reqVO.getKnowledgePointIds() == null ? List.of()
                : new ArrayList<>(new LinkedHashSet<>(reqVO.getKnowledgePointIds()));
        if (ids.isEmpty()) return List.of();
        List<EduKnowledgePointDO> points = knowledgePointMapper.selectBatchIds(ids);
        if (points.size() != ids.size()) throw exception(WHITEBOARD_ASSET_INVALID, "存在无权访问的知识点");
        Long schoolId = managementService.getCurrentSchoolId();
        for (EduKnowledgePointDO point : points) {
            if (!Objects.equals(point.getSchoolId(), schoolId)
                    || !Objects.equals(point.getSubjectId(), reqVO.getSubjectId())
                    || !Objects.equals(point.getGradeId(), reqVO.getGradeId())
                    || !Objects.equals(point.getSemester(), reqVO.getSemester())) {
                throw exception(WHITEBOARD_ASSET_INVALID, "知识点必须与素材属于相同学科、年级和学期");
            }
        }
        return points;
    }

    private EduWhiteboardAssetDO validateReadable(Long id) {
        EduWhiteboardAssetDO asset = id == null ? null : assetMapper.selectById(id);
        if (asset == null || !Objects.equals(asset.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(WHITEBOARD_ASSET_NOT_EXISTS);
        }
        EduDataScope scope = requireContentScope();
        boolean owner = Objects.equals(asset.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId());
        boolean publicAndInScope = Objects.equals(asset.getAssetType(), 1)
                && scope.permitsTeachingContent(asset.getSubjectId(), asset.getGradeId());
        if (!scope.isAllSchool() && !owner && !publicAndInScope) {
            throw exception(WHITEBOARD_ASSET_NOT_EXISTS);
        }
        return asset;
    }

    private void requireWritable(EduWhiteboardAssetDO asset) {
        if (Objects.equals(asset.getAssetType(), 1)) {
            requirePublicMaintainPermission();
        } else if (!Objects.equals(asset.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId())) {
            throw exception(WHITEBOARD_ASSET_NOT_EXISTS);
        }
    }

    private void requirePublicMaintainPermission() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduDataScope scope = dataScopeService.resolveCurrent();
        if (!scope.isAllSchool() && (userId == null
                || !permissionApi.hasAnyPermissions(userId, PUBLIC_ASSET_MAINTAIN_PERMISSION))) {
            throw exception(DATA_SCOPE_DENIED);
        }
    }

    private void replaceKnowledgeRelations(Long assetId, List<EduKnowledgePointDO> points) {
        relationMapper.deleteByAssetId(assetId, TenantContextHolder.getRequiredTenantId());
        for (EduKnowledgePointDO point : points) {
            EduWhiteboardAssetKnowledgeRelDO relation = new EduWhiteboardAssetKnowledgeRelDO();
            relation.setTenantId(TenantContextHolder.getRequiredTenantId());
            relation.setAssetId(assetId);
            relation.setKnowledgePointId(point.getId());
            relationMapper.insert(relation);
        }
    }

    private void enrich(List<EduWhiteboardAssetDO> assets) {
        if (CollUtil.isEmpty(assets)) return;
        List<Long> assetIds = assets.stream().map(EduWhiteboardAssetDO::getId).toList();
        List<EduWhiteboardAssetKnowledgeRelDO> relations = relationMapper.selectListByAssetIds(assetIds);
        Set<Long> pointIds = relations.stream().map(EduWhiteboardAssetKnowledgeRelDO::getKnowledgePointId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, EduKnowledgePointDO> pointMap = pointIds.isEmpty() ? Map.of()
                : knowledgePointMapper.selectBatchIds(pointIds).stream()
                .collect(Collectors.toMap(EduKnowledgePointDO::getId, Function.identity()));
        Map<Long, List<Long>> relationMap = relations.stream().collect(Collectors.groupingBy(
                EduWhiteboardAssetKnowledgeRelDO::getAssetId, LinkedHashMap::new,
                Collectors.mapping(EduWhiteboardAssetKnowledgeRelDO::getKnowledgePointId, Collectors.toList())));
        for (EduWhiteboardAssetDO asset : assets) {
            List<Long> ids = relationMap.getOrDefault(asset.getId(), List.of());
            asset.setKnowledgePointIds(ids);
            asset.setKnowledgePointNames(ids.stream().map(pointMap::get).filter(Objects::nonNull)
                    .map(EduKnowledgePointDO::getName).toList());
            asset.setEditable(Objects.equals(asset.getAssetType(), 1) ? canMaintainPublic()
                    : Objects.equals(asset.getOwnerUserId(), SecurityFrameworkUtils.getLoginUserId()));
        }
    }

    private boolean canMaintainPublic() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduDataScope scope = dataScopeService.resolveCurrent();
        return scope.isAllSchool() || userId != null
                && permissionApi.hasAnyPermissions(userId, PUBLIC_ASSET_MAINTAIN_PERMISSION);
    }

    private void copy(EduWhiteboardAssetSaveReqVO source, EduWhiteboardAssetDO target) {
        target.setAssetType(source.getAssetType());
        target.setName(source.getName().trim());
        target.setComponentType(source.getComponentType());
        target.setSubjectId(source.getSubjectId());
        target.setGradeId(source.getGradeId());
        target.setSemester(source.getSemester());
        target.setTextbookVersion(StrUtil.nullToEmpty(source.getTextbookVersion()));
        target.setVolume(StrUtil.nullToEmpty(source.getVolume()));
        target.setUnitName(StrUtil.nullToEmpty(source.getUnitName()));
        target.setLessonName(StrUtil.nullToEmpty(source.getLessonName()));
        target.setSourceWhiteboardId(source.getSourceWhiteboardId());
        target.setSourcePageNo(source.getSourcePageNo());
        target.setElementJson(source.getElementJson());
        target.setStatus(source.getStatus() == null ? 0 : source.getStatus());
        target.setRemark(StrUtil.nullToEmpty(source.getRemark()));
    }
}
