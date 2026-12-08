"""Resolve score filters from user-supplied references and authorized directories."""

import re
import unicodedata
from collections.abc import Awaitable, Callable

from education_agent_v2.domain import Audience
from education_agent_v2.tools.catalog import MAX_SCHEMA_INTEGER

ScoreTarget = tuple[str, int | str]

_LABELS = {"classId": "班级", "subjectId": "学科", "examId": "考试", "studentId": "学生"}
_ID_REFERENCE = re.compile(
    r"(?<![A-Za-z])(?P<field>examId|classId|subjectId|studentId)\s*[:=#]?\s*"
    r"(?P<field_id>[+-]?[0-9]+(?:\.[0-9]+)?)(?![.\w-])"
    r"|(?P<label>考试|班级|学科|科目|学生)\s*(?:编号|ID|#)\s*(?:为|是)?\s*[:=#]?\s*"
    r"(?P<label_id>[+-]?[0-9]+(?:\.[0-9]+)?)(?![.\w-])",
    re.IGNORECASE | re.ASCII,
)
_NAME_REFERENCE = re.compile(
    r"(?P<label>考试|班级|学科|科目|学生)(?:名称|姓名)?\s*[:=]?\s*"
    r"(?:[“「『\"《](?P<quoted>[^”」』\"》\n]{1,80})[”」』\"》]"
    r"|[:=]\s*(?P<bare>[^，。！？；,;\n]{1,80}?)(?=\s*(?:的(?:成绩|分数|学情)|[，。！？；,;\n]|$)))"
)
_EXAM_TITLE = re.compile(r"[《“「]([^》”」\n]{1,75}考试)[》”」]")
_SUBJECT = re.compile(
    r"(语文|数学|英语|物理|化学|生物|历史|地理|政治|思想政治|道德与法治|科学|信息技术)"
    r"(?=\s*(?:的)?(?:成绩|分数|学情))"
)
_KEYS = {label: key for key, label in _LABELS.items()} | {"科目": "subjectId"}
_FIELDS = {key.lower(): key for key in _LABELS}
_PAGE_SIZE = 20
_TEACHER_CLASS_SCORE = re.compile(
    r"(?:请)?(?:帮我)?(?:查询|查一下|查|查看|看看|分析|统计|汇总)"
    r"(?:本班|我班|我们班)(?:的)?(?:成绩(?:情况|分析)?|学情|平均分|平均成绩|成绩分布)"
    r"(?:，班级编号为 (?P<class_id>[1-9][0-9]{0,9})，学科编号为 (?P<subject_id>[1-9][0-9]{0,9}))?"
    r"[。！!？?]*"
)


def teacher_class_score_query(question: str) -> dict[str, int] | None:
    match = _TEACHER_CLASS_SCORE.fullmatch(question.strip())
    if match is None:
        return None
    if match["class_id"] is None:
        return {}
    filters = {"classId": int(match["class_id"]), "subjectId": int(match["subject_id"])}
    return filters if max(filters.values()) <= MAX_SCHEMA_INTEGER else None


def score_targets(question: str) -> tuple[ScoreTarget, ...]:
    text = unicodedata.normalize("NFKC", question)
    references: list[ScoreTarget] = []
    for match in _ID_REFERENCE.finditer(text):
        raw = match["field_id"] or match["label_id"]
        # Zero and out-of-range IDs must stay in the plan so they cannot become unfiltered reads.
        digits = raw.lstrip("0") or "0"
        number = int(digits) if digits.isdecimal() and len(digits) <= 10 else 0
        key = _FIELDS[match["field"].lower()] if match["field"] else _KEYS[match["label"]]
        references.append((key, number))
    for match in _NAME_REFERENCE.finditer(text):
        references.append((_KEYS[match["label"]], (match["quoted"] or match["bare"]).strip()))
    references.extend(("examId", title.strip()) for title in _EXAM_TITLE.findall(text))
    if references and not any(key == "subjectId" for key, _ in references):
        references.extend(("subjectId", name) for name in _SUBJECT.findall(text))
    return tuple(dict.fromkeys(references))


async def resolve_score_filters(
    targets: tuple[ScoreTarget, ...],
    audience: Audience,
    lookup: Callable[[str, dict], Awaitable[dict]],
    *,
    selected_student_id: int | None = None,
) -> tuple[dict[str, int], str, tuple[str, ...]]:
    filters: dict[str, int] = {}
    unresolved: dict[str, str] = {}
    for key, label in _LABELS.items():
        values = [value for field, value in targets if field == key]
        if not values:
            continue
        ids = [value for value in values if type(value) is int]
        names = [value for value in values if isinstance(value, str)]
        if len(ids) > 1 or len(names) > 1 or (ids and not 1 <= ids[0] <= MAX_SCHEMA_INTEGER):
            return {}, f"请确认具体的{label}编号，或将多个{label}分别查询。", ()
        if ids:
            filters[key] = ids[0]
        if names:
            unresolved[key] = names[0]
    if selected_student_id and "studentId" not in unresolved:
        filters.setdefault("studentId", selected_student_id)

    # For parent accounts resolve a named child before reading that child's scores.
    for key in ("studentId", "classId", "subjectId", "examId") if audience != Audience.STAFF else _LABELS:
        if key not in unresolved:
            continue
        name = unresolved[key]
        label = _LABELS[key]
        id_field, name_field = "id", "name"
        if audience == Audience.PARENT and key == "studentId":
            tool, arguments = "education_parent_list_my_children", {}
        elif audience == Audience.STAFF:
            arguments = {"keyword": name, "pageNo": 1, "pageSize": _PAGE_SIZE}
            if key in {"subjectId", "classId"}:
                tool = "education_query_catalog"
                arguments["type"] = "subject" if key == "subjectId" else "class"
            else:
                tool = "education_query_exams" if key == "examId" else "education_query_students"
                arguments.update({field: filters[field] for field in ("classId", "subjectId")
                                  if field in filters and (key == "examId" or field == "classId")})
        elif key in {"examId", "subjectId"}:
            tool = "education_query_my_scores"
            arguments = {field: filters[field] for field in ("studentId", "examId", "subjectId")
                         if field in filters}
            arguments["pageSize"] = _PAGE_SIZE
            id_field = key
            name_field = "examName" if key == "examId" else "subjectName"
        else:
            return {}, f"当前账号无法按名称核对{label}，请提供具体编号。", ()
        payload = await lookup(tool, arguments)
        data = payload.get("data")
        rows = data.get("list") if isinstance(data, dict) else data
        meta = payload.get("resultMeta") or {}
        if payload.get("success") is False or not isinstance(rows, list):
            return {}, f"当前无法核对{label}名称，请提供具体编号或稍后重试。", ()
        if (payload.get("truncated") or meta.get("truncated") or meta.get("hasMore")
                or (arguments and "hasMore" not in meta and len(rows) >= _PAGE_SIZE)):
            return {}, f"{label}候选未完整返回，请提供具体编号。", ()
        matches = {
            row[id_field] for row in rows
            if isinstance(row, dict) and type(row.get(id_field)) is int
            and 0 < row[id_field] <= MAX_SCHEMA_INTEGER
            and (key not in filters or row[id_field] == filters[key])
            and unicodedata.normalize("NFKC", str(row.get(name_field) or "")).strip() == name
        }
        if len(matches) != 1:
            if not matches:
                return {}, f"在可查询范围内没有找到与指定条件一致的{label}，请核对名称和编号。", ()
            ids = sorted(matches)[:4]
            candidates = "、".join(map(str, ids))
            return (
                {},
                f"找到多个同名{label}，可选编号为 {candidates}。请选择要查询的记录。",
                tuple(f"{label}编号为 {item_id}" for item_id in ids),
            )
        filters[key] = next(iter(matches))
    return filters, "", ()
