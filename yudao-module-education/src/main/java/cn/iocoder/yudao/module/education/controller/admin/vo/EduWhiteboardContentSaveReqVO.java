package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduWhiteboardContentSaveReqVO {
    @NotNull private Long whiteboardId;
    @NotNull @Min(1) private Integer currentPageNo;
    @Min(0) @Max(2) private Integer saveType;
    @Size(max = 255) private String versionRemark;
    @Valid @NotEmpty @Size(max = 100) private List<Page> pages;

    @Data
    public static class Page {
        @NotNull @Min(1) private Integer pageNo;
        @Size(max = 100) private String title;
        @NotNull @Min(0) @Max(3) private Integer backgroundType;
        @Size(max = 500) private String backgroundValue;
        @NotNull @Size(max = 2_000_000) private String contentJson;
        @Size(max = 500) private String thumbnailUrl;
    }
}
