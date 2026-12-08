package cn.iocoder.yudao.module.hrm.controller.admin.employee.vo.employee;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.Set;

/** 为已建档教职工按需开通后台账号。 */
@Data
public class HrmEmployeeOpenAccountReqVO {
    @NotNull private Long employeeId;
    @NotBlank
    @Pattern(regexp = "^[a-zA-Z0-9]{4,30}$", message = "用户账号由数字、字母组成")
    private String username;
    @NotBlank @Length(min = 4, max = 16)
    private String password;
    private Set<Long> postIds;
    private Set<Long> roleIds;
}
