package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.URL;
import lombok.Data;

@Data
public class EduMobileProfileContactReqVO {
    @Pattern(regexp = "^$|^1\\d{10}$", message = "手机号格式不正确")
    private String mobile;
    @Email private String email;
    @URL private String avatar;
}
