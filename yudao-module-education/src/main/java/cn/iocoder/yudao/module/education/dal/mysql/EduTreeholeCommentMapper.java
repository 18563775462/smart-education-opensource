package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeCommentPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTreeholeCommentDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduTreeholeCommentMapper extends BaseMapperX<EduTreeholeCommentDO> {
    default PageResult<EduTreeholeCommentDO> selectVisiblePage(EduTreeholeCommentPageReqVO reqVO,
                                                               Long schoolId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduTreeholeCommentDO>()
                .eq(EduTreeholeCommentDO::getSchoolId, schoolId)
                .eq(EduTreeholeCommentDO::getPostId, reqVO.getPostId())
                .eq(EduTreeholeCommentDO::getStatus, 1)
                .orderByAsc(EduTreeholeCommentDO::getCreateTime));
    }

    default EduTreeholeCommentDO selectLatestByStudent(Long postId, Long studentId) {
        return selectOne(new LambdaQueryWrapperX<EduTreeholeCommentDO>()
                .eq(EduTreeholeCommentDO::getPostId, postId)
                .eq(EduTreeholeCommentDO::getStudentId, studentId)
                .orderByDesc(EduTreeholeCommentDO::getId)
                .last("LIMIT 1"));
    }
}
