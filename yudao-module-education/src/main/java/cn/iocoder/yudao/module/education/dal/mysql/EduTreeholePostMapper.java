package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholePageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTreeholePostDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface EduTreeholePostMapper extends BaseMapperX<EduTreeholePostDO> {
    default PageResult<EduTreeholePostDO> selectStudentPage(EduTreeholePageReqVO reqVO, Long schoolId,
                                                            Long currentStudentId) {
        var query = new LambdaQueryWrapperX<EduTreeholePostDO>()
                .eq(EduTreeholePostDO::getSchoolId, schoolId)
                .eqIfPresent(EduTreeholePostDO::getCategory, reqVO.getCategory())
                .orderByDesc(EduTreeholePostDO::getPostedTime);
        if (Boolean.TRUE.equals(reqVO.getMine())) {
            query.eq(EduTreeholePostDO::getStudentId, currentStudentId);
        } else {
            query.eq(EduTreeholePostDO::getShareMode, 2)
                    .eq(EduTreeholePostDO::getShareStatus, 1)
                    .eq(EduTreeholePostDO::getAuditStatus, 1)
                    .eq(EduTreeholePostDO::getVisibleFlag, true);
        }
        return selectPage(reqVO, query);
    }

    @Update("UPDATE edu_treehole_post SET comment_count = GREATEST(0, comment_count + #{delta}) " +
            "WHERE id = #{postId} AND tenant_id = #{tenantId} AND deleted = b'0'")
    int changeCommentCount(@Param("postId") Long postId, @Param("tenantId") Long tenantId,
                           @Param("delta") int delta);
}
