package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class EduExamSeatGenerateRespVO {
    private int roomCount;
    private int arrangedCount;
    private int remainingCapacity;
}
