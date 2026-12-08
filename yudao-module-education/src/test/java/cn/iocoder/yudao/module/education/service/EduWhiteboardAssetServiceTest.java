package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardAssetDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardAssetKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardAssetMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class EduWhiteboardAssetServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduWhiteboardAssetService service;
    @Mock private EduWhiteboardAssetMapper assetMapper;
    @Mock private EduWhiteboardAssetKnowledgeRelMapper relationMapper;
    @Mock private EduKnowledgePointMapper knowledgePointMapper;
    @Mock private EduWhiteboardService whiteboardService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduManagementService managementService;
    @Mock private PermissionApi permissionApi;

    @Test
    void otherTeachersPersonalAssetIsNotReadableEvenInsideTeachingScope() {
        EduWhiteboardAssetDO asset = asset(0, 22L);
        EduDataScope scope = teacherScope();
        when(assetMapper.selectById(1L)).thenReturn(asset);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(11L);
            assertThrows(RuntimeException.class, () -> service.get(1L));
        }
    }

    @Test
    void matchingPublicAssetIsReadableButNotEditableByOrdinaryTeacher() {
        EduWhiteboardAssetDO asset = asset(1, 22L);
        EduDataScope scope = teacherScope();
        when(assetMapper.selectById(1L)).thenReturn(asset);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(relationMapper.selectListByAssetIds(List.of(1L))).thenReturn(List.of());
        when(permissionApi.hasAnyPermissions(11L, "edu:whiteboard:template-manage")).thenReturn(false);

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(11L);
            EduWhiteboardAssetDO result = service.get(1L);
            assertEquals(1L, result.getId());
            assertEquals(false, result.getEditable());
        }
    }

    @Test
    void ordinaryTeacherCannotDeletePublicAsset() {
        EduWhiteboardAssetDO asset = asset(1, 22L);
        EduDataScope scope = teacherScope();
        when(assetMapper.selectById(1L)).thenReturn(asset);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(permissionApi.hasAnyPermissions(11L, "edu:whiteboard:template-manage")).thenReturn(false);

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(11L);
            assertThrows(RuntimeException.class, () -> service.delete(1L));
        }
    }

    private EduWhiteboardAssetDO asset(Integer assetType, Long ownerUserId) {
        return new EduWhiteboardAssetDO().setId(1L).setSchoolId(7L).setOwnerUserId(ownerUserId)
                .setAssetType(assetType).setSubjectId(31L).setGradeId(41L).setSemester(1)
                .setStatus(0).setUseCount(0).setName("串联电路");
    }

    private EduDataScope teacherScope() {
        EduDataScope scope = new EduDataScope().setUserId(11L).setContentManagementAllowed(true);
        scope.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(31L, 41L));
        return scope;
    }
}
