package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduMobileNoticeSaveReqVO {
    private Long id;
    @NotBlank @Size(max = 200) private String title;
    @NotBlank @Size(max = 20000) private String content;
    @NotEmpty private List<Long> classIds;
    @Size(max = 5) private List<EduMobileHomeworkSaveReqVO.Attachment> attachments;
}
