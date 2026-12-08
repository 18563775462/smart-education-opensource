from typing import Any


def _object(properties: dict[str, Any], required: tuple[str, ...]) -> dict[str, Any]:
    return {
        "type": "object",
        "properties": properties,
        "required": list(required),
        "additionalProperties": False,
    }


def _integer(description: str, minimum: int | None = None) -> dict[str, Any]:
    value: dict[str, Any] = {"type": "integer", "description": description}
    if minimum is not None:
        value["minimum"] = minimum
    return value


def _number(description: str, exclusive_minimum: int | None = None) -> dict[str, Any]:
    value: dict[str, Any] = {"type": "number", "description": description}
    if exclusive_minimum is not None:
        value["exclusiveMinimum"] = exclusive_minimum
    return value


def _string(description: str, fmt: str | None = None) -> dict[str, Any]:
    value: dict[str, Any] = {"type": "string", "description": description}
    if fmt:
        value["format"] = fmt
    return value


STUDENT_FIELDS = {
    "id": _integer("学生档案 ID；新增时不传"),
    "userId": _integer("按需关联的系统用户 ID"),
    "campusId": _integer("校区 ID"),
    "academicYearId": _integer("学年 ID"),
    "gradeId": _integer("年级 ID"),
    "classId": _integer("班级 ID"),
    "studentNo": _string("学号"),
    "name": _string("学生姓名"),
    "sex": _integer("性别字典值"),
    "mobile": _string("手机号"),
    "idNumber": _string("证件号码"),
    "enrollmentDate": _string("入学日期，格式 YYYY-MM-DD", "date"),
    "status": _integer("状态：0 启用，1 停用"),
}

EXAM_FIELDS = {
    "id": _integer("考试 ID；新增时不传"),
    "code": _string("考试编码"),
    "name": _string("考试名称"),
    "type": _integer("考试类型字典值"),
    "academicYearId": _integer("学年 ID"),
    "semester": _integer("学期"),
    "campusId": _integer("校区 ID"),
    "gradeId": _integer("年级 ID"),
    "classId": _integer("班级 ID；可先用 education_query_catalog 查询该年级的班级"),
    "subjectId": _integer("学科 ID"),
    "startTime": _string("开始时间，ISO-8601 本地日期时间", "date-time"),
    "endTime": _string("结束时间，ISO-8601 本地日期时间", "date-time"),
    "organizer": _string("组织单位"),
    "remark": _string("备注"),
    "status": _integer("状态：0 启用，1 停用"),
}

BANK_FIELDS = {
    "id": _integer("题库 ID；新增时不传"),
    "name": _string("题库名称"),
    "subjectId": _integer("学科 ID"),
    "gradeId": _integer("年级 ID"),
    "bankType": {
        "type": "integer",
        "enum": [1, 2, 3],
        "description": "题库类型：1 学校公共题库、2 教师个人题库（推荐）、3 全校题库",
    },
    "status": _integer("状态：0 启用，1 停用"),
    "remark": _string("备注"),
}

ROOM_FIELDS = {
    "id": _integer("考场 ID；新增时不传"),
    "examId": _integer("考试 ID"),
    "name": _string("考场名称"),
    "building": _string("楼栋或位置"),
    "capacity": _integer("容量", 1),
    "sort": _integer("排序值", 0),
    "status": _integer("状态：0 启用，1 停用"),
    "remark": _string("备注"),
}


WRITE_SCHEMAS: dict[str, dict[str, Any]] = {
    "education_propose_learning_plan_create": _object(
        {
            "studentId": _integer("已查询确认且有权管理的学生 ID", 1),
            "targetSubjectId": _integer("本人任教或有权管理的学科 ID", 1),
            "planTitle": {**_string("计划标题"), "minLength": 1, "maxLength": 200},
            "planContent": {
                **_string("计划建议及依据；缺少逐题证据时不得断言具体知识点薄弱"),
                "minLength": 1,
                "maxLength": 4000,
            },
            "startDate": _string("开始日期 YYYY-MM-DD；未明确日期须先询问", "date"),
            "endDate": _string("结束日期 YYYY-MM-DD，不早于开始日期", "date"),
            "items": {
                "type": "array",
                "minItems": 1,
                "maxItems": 30,
                "items": _object(
                    {
                        "itemTitle": {
                            **_string("具体可执行的学习任务"),
                            "minLength": 1,
                            "maxLength": 200,
                        },
                        "expectedCount": {**_integer("目标完成次数", 1), "maximum": 1000},
                    },
                    ("itemTitle", "expectedCount"),
                ),
            },
        },
        (
            "studentId",
            "targetSubjectId",
            "planTitle",
            "planContent",
            "startDate",
            "endDate",
            "items",
        ),
    ),
    "education_propose_my_growth_record": _object(
        {
            "recordType": {
                "type": "integer",
                "enum": [3, 4, 6],
                "description": "3 实践活动、4 志愿服务、6 学生成长反思",
            },
            "recordTitle": _string("成长记录标题"),
            "recordContent": _string("学生本人的活动经历或成长反思"),
            "recordDate": _string("发生日期，格式 YYYY-MM-DD", "date"),
            "visibilityScope": {
                "type": "integer",
                "enum": [0, 1],
                "description": "0 仅本人、1 本人和已绑定家长可见",
            },
        },
        ("recordType", "recordTitle", "recordContent", "recordDate", "visibilityScope"),
    ),
    "education_propose_psych_consultation": _object(
        {
            "requestTitle": _string("咨询请求标题"),
            "requestContent": _string("学生本人希望获得帮助的内容"),
            "consultationChannel": _integer("咨询方式：1 线下、2 视频、3 电话、4 在线"),
            "privacyLevel": _integer("隐私等级：1 一般、2 私密、3 严格私密"),
        },
        ("requestTitle", "requestContent", "consultationChannel", "privacyLevel"),
    ),
    "education_propose_treehole_post": _object(
        {
            "category": _string("树洞内容分类"),
            "content": _string("学生本人树洞内容"),
            "shareMode": _integer("分享方式：1 仅自己可见、2 申请匿名分享"),
            "mediaFileIds": {
                "type": "array",
                "maxItems": 9,
                "items": _integer("当前学生本人已上传的树洞图片或视频文件 ID"),
            },
        },
        ("category", "content", "shareMode"),
    ),
    "education_propose_psych_assessment": _object(
        {
            "scaleId": _integer("已查询确认且处于启用状态的心理量表 ID"),
            "answers": {
                "type": "array",
                "minItems": 1,
                "maxItems": 200,
                "description": "学生在对话中逐题明确选择并最终确认的答案；不得猜测或代答",
                "items": _object(
                    {
                        "questionId": _integer("量表题目 ID"),
                        "optionId": _integer("学生明确选择的选项 ID"),
                    },
                    ("questionId", "optionId"),
                ),
            },
        },
        ("scaleId", "answers"),
    ),
    "education_propose_my_contact_update": _object(
        {"mobile": _string("当前学生或家长本人的新手机号")}, ("mobile",)
    ),
    "education_propose_my_learning_progress_update": _object(
        {
            "itemId": _integer("本人学习计划任务 ID"),
            "completedCount": _integer("新的完成数量", 0),
        },
        ("itemId", "completedCount"),
    ),
    "education_propose_course_schedule": _object(
        {
            "assignmentId": _integer("已查询确认的任课关系 ID"),
            "weekDay": _integer("星期，1 至 7"),
            "lessonNo": _integer("节次", 1),
            "startTime": _string("上课时间，格式 HH:mm:ss", "time"),
            "endTime": _string("下课时间，格式 HH:mm:ss", "time"),
            "startWeek": _integer("开始周", 1),
            "endWeek": _integer("结束周", 1),
            "weekType": _integer("周类型：0 每周、1 单周、2 双周"),
            "classroom": _string("教室"),
            "remark": _string("备注"),
        },
        (
            "assignmentId",
            "weekDay",
            "lessonNo",
            "startTime",
            "endTime",
            "startWeek",
            "endWeek",
            "weekType",
        ),
    ),
    "education_propose_teacher_create": _object(
        {
            "employeeId": _integer("已查询确认的 HRM 教职工 ID"),
            "campusId": _integer("校区 ID"),
            "teacherNo": _string("教师编号"),
            "qualificationNo": _string("教师资格证编号"),
            "qualificationExpireDate": _string("资格证到期日，格式 YYYY-MM-DD", "date"),
            "professionalTitle": _string("职称"),
            "specialty": _string("专业方向"),
            "status": _integer("状态：0 启用，1 停用"),
        },
        ("employeeId", "campusId", "teacherNo"),
    ),
    "education_propose_score_batch_save": _object(
        {
            "examId": _integer("考试 ID"),
            "scores": {
                "type": "array",
                "minItems": 1,
                "description": "待录入的学生成绩",
                "items": _object(
                    {
                        "studentId": _integer("学生 ID"),
                        "score": _number("成绩"),
                        "fullScore": _number("满分", 0),
                        "scoreStatus": _integer("0 正常、1 缺考、2 免考"),
                        "remark": _string("备注"),
                    },
                    ("studentId", "score", "fullScore"),
                ),
            },
        },
        ("examId", "scores"),
    ),
    "education_propose_student_create": _object(
        {key: value for key, value in STUDENT_FIELDS.items() if key != "id"},
        ("campusId", "academicYearId", "gradeId", "classId", "studentNo", "name", "enrollmentDate"),
    ),
    "education_propose_exam_create": _object(
        {key: value for key, value in EXAM_FIELDS.items() if key != "id"},
        (
            "code",
            "name",
            "type",
            "academicYearId",
            "semester",
            "campusId",
            "gradeId",
            "classId",
            "subjectId",
            "startTime",
            "endTime",
        ),
    ),
    "education_propose_question_bank_create": _object(
        {key: value for key, value in BANK_FIELDS.items() if key != "id"},
        ("name", "subjectId", "gradeId", "bankType"),
    ),
    "education_propose_exam_room_create": _object(
        {key: value for key, value in ROOM_FIELDS.items() if key != "id"},
        ("examId", "name", "capacity"),
    ),
    "education_propose_student_save": _object(
        STUDENT_FIELDS,
        ("campusId", "academicYearId", "gradeId", "classId", "studentNo", "name", "enrollmentDate"),
    ),
    "education_propose_exam_save": _object(
        EXAM_FIELDS,
        (
            "code",
            "name",
            "type",
            "academicYearId",
            "semester",
            "campusId",
            "gradeId",
            "classId",
            "subjectId",
            "startTime",
            "endTime",
        ),
    ),
    "education_propose_question_bank_save": _object(
        BANK_FIELDS, ("name", "subjectId", "gradeId", "bankType")
    ),
    "education_propose_question_save": _object(
        {
            "id": _integer("题目 ID；新增时不传"),
            "bankId": _integer("题库 ID"),
            "questionType": _integer("题型字典值"),
            "difficultyLevel": _integer("难度等级"),
            "stem": _string("题干富文本"),
            "optionsJson": _string("选择题选项 JSON"),
            "answer": _string("结构化答案 JSON 或文本答案"),
            "analysis": _string("答案解析富文本"),
            "defaultScore": _number("默认分值", 0),
            "sourceType": _integer("来源类型"),
            "sourceName": _string("来源名称"),
            "tags": _string("标签"),
            "status": _integer("状态：0 启用，1 停用"),
            "knowledgePointIds": {
                "type": "array",
                "items": _integer("知识点 ID"),
                "description": "同学科同年级的知识点 ID 列表",
            },
        },
        ("bankId", "questionType", "difficultyLevel", "stem", "answer", "defaultScore"),
    ),
    "education_propose_exam_paper_save": _object(
        {
            "id": _integer("试卷 ID；新增时不传"),
            "examId": _integer("考试 ID"),
            "name": _string("试卷名称"),
            "status": _integer("状态：0 启用，1 停用"),
            "remark": _string("备注"),
            "questions": {
                "type": "array",
                "minItems": 1,
                "items": _object(
                    {
                        "questionId": _integer("题目 ID"),
                        "questionNo": _string("题号"),
                        "sectionName": _string("题目分组名称"),
                        "score": _number("本卷题目分值", 0),
                        "sort": _integer("排序值", 0),
                    },
                    ("questionId", "questionNo", "score", "sort"),
                ),
            },
        },
        ("examId", "name", "questions"),
    ),
    "education_propose_exam_room_save": _object(ROOM_FIELDS, ("examId", "name", "capacity")),
    "education_propose_exam_seats_generate": _object(
        {
            "targetExamId": _integer("目标考试 ID"),
            "sourceExamId": _integer("用于排名的历史考试 ID"),
            "subjectId": _integer("排名学科 ID"),
            "ruleType": _integer("1 顺序填满、2 轮转均衡、3 高低名次交叉"),
        },
        ("targetExamId", "sourceExamId", "subjectId", "ruleType"),
    ),
    "education_propose_questions_batch_save": _object(
        {
            "sourceMessageId": _integer("题目来源的助手消息 ID，由会话服务确定"),
            "bankId": _integer(
                "目标题库 ID；录入已有题库时填写。新建题库时留空，并填写 bankName、"
                "subjectId、gradeId、bankType"
            ),
            "bankName": _string(
                "新建题库名称；仅在 bankId 留空时填写，例如“八年级一元二次方程应用题”"
            ),
            "subjectId": _integer("新建题库的学科 ID；仅在 bankId 留空时填写"),
            "gradeId": _integer("新建题库的年级 ID；仅在 bankId 留空时填写"),
            "bankType": {
                "type": "integer",
                "enum": [1, 2, 3],
                "description": (
                    "新建题库类型：1 学校公共题库、2 教师个人题库（推荐）、"
                    "3 全校题库；仅在 bankId 留空时填写"
                ),
            },
            "remark": _string("新建题库备注；可选"),
            "questions": {
                "type": "array",
                "minItems": 1,
                "maxItems": 60,
                "items": _object(
                    {
                        "questionType": _integer(
                            "题型：1 单选、2 多选、3 判断、4 填空、5 简答、6 计算、7 综合", 1
                        ),
                        "difficultyLevel": _integer("难度：1 易、2 中、3 难", 1),
                        "stem": {
                            **_string("题干，保留公式和必要换行"),
                            "minLength": 1,
                            "maxLength": 20000,
                        },
                        "optionsJson": _string("选择题的选项 JSON；非选择题可省略"),
                        "answer": {**_string("标准答案"), "minLength": 1, "maxLength": 10000},
                        "analysis": _string("答案解析"),
                        "defaultScore": _number("默认分值", 0),
                        "sourceType": _integer("来源类型；取值以题库接口返回为准"),
                        "sourceName": _string("来源名称，例如附件资料名"),
                        "tags": _string("标签"),
                        "status": _integer("状态：0 启用，1 停用；新题默认填 0"),
                        "knowledgePointIds": {
                            "type": "array",
                            "minItems": 1,
                            "items": _integer(
                                "知识点 ID；必须先用 education_query_knowledge_points 获取", 1
                            ),
                        },
                    },
                    (
                        "questionType",
                        "difficultyLevel",
                        "stem",
                        "answer",
                        "defaultScore",
                        "status",
                        "knowledgePointIds",
                    ),
                ),
            },
        },
        ("questions",),
    ),
    "education_propose_exam_paper_blueprint_generate": _object(
        {
            "examId": _integer("已存在且有权限的考试 ID", 1),
            "name": {**_string("试卷名称；留空时由服务端生成"), "maxLength": 200},
            "remark": {**_string("试卷备注"), "maxLength": 500},
            "bankIds": {
                "type": "array",
                "maxItems": 30,
                "items": _integer("来源题库 ID；留空表示全部可读题库", 1),
            },
            "randomSeed": _integer("随机种子，用于换一批时复现"),
            "sections": {
                "type": "array",
                "minItems": 1,
                "maxItems": 20,
                "items": _object(
                    {
                        "sectionName": {
                            **_string("大题名称，例如“一、单项选择题”"),
                            "minLength": 1,
                            "maxLength": 100,
                        },
                        "questionType": {**_integer("题型：1-7", 1), "maximum": 7},
                        "count": {**_integer("本大题题数", 1), "maximum": 200},
                        "score": {**_number("每题分值，最多两位小数"), "minimum": 0.01},
                        "easyCount": _integer("易题数量；与中等、难题合计须等于题数", 0),
                        "mediumCount": _integer("中等题数量", 0),
                        "hardCount": _integer("难题数量", 0),
                        "knowledgePointIds": {
                            "type": "array",
                            "maxItems": 30,
                            "items": _integer("限定知识点 ID；不从指定知识点以外补题", 1),
                        },
                    },
                    ("sectionName", "questionType", "count", "score"),
                ),
            },
        },
        ("examId", "sections"),
    ),
    "education_propose_grading_job_start": _object(
        {
            "scanTaskId": _integer("扫描原卷任务 ID；须先用 education_query_scan_tasks 获取", 1),
            "revision": _integer("扫描任务当前版本号，必须与查询结果一致", 0),
            "provider": {
                "type": "string",
                "enum": ["PADDLE", "TENCENT"],
                "description": "OCR 识别渠道；默认 PADDLE",
            },
        },
        ("scanTaskId", "revision"),
    ),
    "education_propose_homework_grade": _object(
        {
            "submissionId": _integer("作业提交 ID；须先用作业提交查询工具获取", 1),
            "score": _number("教师确认后的分数，不能超过作业满分", 0),
            "comment": {**_string("面向学生的评语"), "maxLength": 1000},
        },
        ("submissionId", "score"),
    ),
    "education_propose_delete": _object(
        {
            "resource": {
                "type": "string",
                "enum": ["whiteboard", "learning_plan"],
                "description": "删除资源类型：whiteboard=白板，learning_plan=学习计划",
            },
            "ids": {
                "type": "array",
                "minItems": 1,
                "maxItems": 20,
                "items": _integer("必须来自授权查询结果的业务 ID", 1),
                "description": "明确 ID 列表；不接受“全部”或筛选条件，单次最多 20 项",
            },
            "reason": _string("删除原因，最多 200 字；不能把用户未确认的内容写成已删除"),
        },
        ("resource", "ids"),
    ),
}
