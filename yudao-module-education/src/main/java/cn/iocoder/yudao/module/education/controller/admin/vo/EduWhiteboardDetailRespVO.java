package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardPageDO;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class EduWhiteboardDetailRespVO {
    private EduWhiteboardDO whiteboard;
    private List<EduWhiteboardPageDO> pages;
    private Boolean editable;
}
