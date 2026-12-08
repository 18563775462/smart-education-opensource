package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduBureauDO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduBureauMapper extends BaseMapperX<EduBureauDO> {

    default PageResult<EduBureauDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduBureauDO>()
                .likeIfPresent(EduBureauDO::getBureauName, reqVO.getKeyword())
                .eqIfPresent(EduBureauDO::getStatus, reqVO.getStatus())
                .orderByAsc(EduBureauDO::getId));
    }

    default EduBureauDO selectByCode(String bureauCode) {
        return selectOne(new LambdaQueryWrapperX<EduBureauDO>()
                .eq(EduBureauDO::getBureauCode, bureauCode).last("LIMIT 1"));
    }

    /** 教育局编码需可复用，删除采用物理删除，避免唯一键被历史记录占用。 */
    @Delete("DELETE FROM edu_bureau WHERE id = #{id}")
    void physicalDeleteById(Long id);
}
