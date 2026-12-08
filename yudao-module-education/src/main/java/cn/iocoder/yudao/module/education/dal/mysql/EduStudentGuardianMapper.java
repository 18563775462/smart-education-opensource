package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentGuardianDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduStudentGuardianMapper extends BaseMapperX<EduStudentGuardianDO> {
    default List<EduStudentGuardianDO> selectListByStudentId(Long studentId) {
        return selectList(EduStudentGuardianDO::getStudentId, studentId);
    }
    default List<EduStudentGuardianDO> selectListByStudentIds(Collection<Long> studentIds) {
        return selectList(EduStudentGuardianDO::getStudentId, studentIds);
    }
    default List<EduStudentGuardianDO> selectListByGuardianId(Long guardianId) {
        return selectList(EduStudentGuardianDO::getGuardianId, guardianId);
    }
    default EduStudentGuardianDO selectByStudentIdAndGuardianId(Long studentId, Long guardianId) {
        return selectOne(new LambdaQueryWrapperX<EduStudentGuardianDO>()
                .eq(EduStudentGuardianDO::getStudentId, studentId)
                .eq(EduStudentGuardianDO::getGuardianId, guardianId));
    }
}
