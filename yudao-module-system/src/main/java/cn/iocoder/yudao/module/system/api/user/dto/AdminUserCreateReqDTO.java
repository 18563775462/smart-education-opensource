package cn.iocoder.yudao.module.system.api.user.dto;

import lombok.Data;

import java.util.Set;

/** 跨模块按需开通后台账号参数。 */
@Data
public class AdminUserCreateReqDTO {
    private String username;
    private String password;
    private String nickname;
    private Long deptId;
    private Set<Long> postIds;
    private Set<Long> roleIds;
    private String mobile;
    private String email;
    private Integer sex;
    private String remark;
}
