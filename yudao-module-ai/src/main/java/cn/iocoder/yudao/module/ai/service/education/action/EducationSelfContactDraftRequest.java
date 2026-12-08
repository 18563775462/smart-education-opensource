package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/** 学生或家长仅修改本人联系电话；目标档案由服务端登录身份确定。 */
@Data
public class EducationSelfContactDraftRequest {
    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1\\d{10}$", message = "手机号格式不正确")
    private String mobile;
}
