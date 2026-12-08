package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardPageDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionDO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduWhiteboardReplayRespVO {
    private EduWhiteboardSessionDO session;
    private String whiteboardTitle;
    private Boolean snapshotCaptured;
    private Integer initialPageNo;
    private List<EduWhiteboardPageDO> pages;
    private List<ReplayEvent> events;

    @Data
    public static class ReplayEvent {
        private String eventId;
        private String source;
        private String eventType;
        private String payloadJson;
        private LocalDateTime eventTime;
        private Long operatorUserId;
        private Long studentId;
        private String studentName;
    }
}
