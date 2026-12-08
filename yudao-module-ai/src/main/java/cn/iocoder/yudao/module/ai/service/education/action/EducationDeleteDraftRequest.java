package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * Agent V2 受控删除草案。只接受明确的资源类型和 ID，不接受“全部”或客户端数据范围。
 */
@Data
public class EducationDeleteDraftRequest {

    @NotBlank(message = "删除资源不能为空")
    private String resource;

    @NotEmpty(message = "删除目标不能为空")
    @Size(max = 20, message = "单次最多删除 20 项")
    private List<@NotNull(message = "删除目标 ID 不能为空")
            @Positive(message = "删除目标 ID 必须为正数") Long> ids;

    @Size(max = 200, message = "删除原因最多 200 字")
    private String reason;
}
