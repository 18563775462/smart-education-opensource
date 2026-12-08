package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardPageDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionDO;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;
import java.util.Map;

/** 学生当前课堂白板快照。用于首次进入及 WebSocket 断线重连后的状态恢复。 */
@Data
@AllArgsConstructor
public class EduWhiteboardLiveRespVO {

    private EduWhiteboardSessionDO session;
    private EduWhiteboardDO whiteboard;
    private List<EduWhiteboardPageDO> pages;
    /** 最近一个当前学生尚未作答的课堂问题，用于晚加入和 WebSocket 重连恢复。 */
    private Map<String, Object> activeQuestion;

}
