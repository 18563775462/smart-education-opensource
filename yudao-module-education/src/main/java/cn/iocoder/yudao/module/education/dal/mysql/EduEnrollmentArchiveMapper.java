package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduEnrollmentArchiveDO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduEnrollmentArchiveMapper extends BaseMapperX<EduEnrollmentArchiveDO> {

    default PageResult<EduEnrollmentArchiveDO> selectPage(EduPageReqVO reqVO, Long schoolId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduEnrollmentArchiveDO>()
                .eq(EduEnrollmentArchiveDO::getSchoolId, schoolId)
                .eqIfPresent(EduEnrollmentArchiveDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduEnrollmentArchiveDO::getStatus, reqVO.getStatus())
                .likeIfPresent(EduEnrollmentArchiveDO::getArchiveNo, reqVO.getKeyword())
                .orderByDesc(EduEnrollmentArchiveDO::getId));
    }

    default EduEnrollmentArchiveDO selectByStudent(Long schoolId, Long studentId) {
        return selectOne(new LambdaQueryWrapperX<EduEnrollmentArchiveDO>()
                .eq(EduEnrollmentArchiveDO::getSchoolId, schoolId)
                .eq(EduEnrollmentArchiveDO::getStudentId, studentId)
                .last("LIMIT 1"));
    }

    /** 学生唯一键需可重建，删除采用物理删除，避免历史记录占用唯一键。 */
    @Delete("DELETE FROM edu_enrollment_archive WHERE id = #{id}")
    void physicalDeleteById(Long id);
}
