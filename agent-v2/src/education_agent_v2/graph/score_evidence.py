"""Render score claims from authorized tool results, without a model presentation pass."""

from collections import defaultdict
from dataclasses import dataclass, field
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP
import json
import re

from education_agent_v2.graph.orchestrator import SCORE_DATA_TOOLS, ToolOutcome


SCORE_ROW_TOOLS = frozenset({"education_query_exam_scores", "education_query_my_scores"})
SCORE_STATISTICS = (
    "统计", "分析", "平均", "均分", "标准差", "及格", "通过率", "得分率",
    "最高", "最低", "偏科", "汇总", "对比", "趋势",
)
_DETAIL_LIMIT = 20


def _number(value) -> Decimal | None:
    if isinstance(value, bool) or not isinstance(value, (Decimal, int, float, str)) or len(str(value)) > 40:
        return None
    try:
        number = Decimal(str(value))
    except InvalidOperation:
        return None
    return number if number.is_finite() and 0 <= number <= 1_000_000_000 else None


def _format(number: Decimal) -> str:
    rounded = number.quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
    return format(rounded.normalize(), "f")


def _label(value, fallback: str = "") -> str:
    if not isinstance(value, str) or not value.strip():
        return fallback
    return re.sub(r"([\\`*_{}\[\]<>|])", r"\\\1", " ".join(value.split())[:100])


def _id(value) -> int | None:
    if isinstance(value, str) and len(value) <= 19 and value.isascii() and value.isdecimal():
        value = int(value)
    return value if type(value) is int and value > 0 else None


def _absent(row: dict) -> bool:
    return row.get("absentFlag") is True or _id(row.get("scoreStatus")) in (1, 2)


def _valid_row(row: dict) -> bool:
    score = _number(row.get("score"))
    full = _number(row.get("fullScore"))
    return _absent(row) or (
        (row.get("scoreStatus") is None or type(row["scoreStatus"]) is int and row["scoreStatus"] == 0)
        and score is not None and (row.get("fullScore") is None or full is not None and 0 < full and score <= full)
    )


def _matches_scope(row: dict, args: dict, *, require_values: bool = False) -> bool:
    return all(
        args.get(key) is None
        or (row.get(key) is None and not require_values)
        or _id(row.get(key)) == _id(args[key])
        for key in ("examId", "subjectId", "studentId", "classId")
    )


def _objects(value) -> list[dict]:
    return [row for row in value if isinstance(row, dict)] if isinstance(value, list) else []


def _score_line(row: dict) -> str:
    exam = _label(row.get("examName"), f"考试 #{row['examId']}" if _id(row.get("examId")) else "")
    subject = _label(row.get("subjectName"), f"学科 #{row['subjectId']}" if _id(row.get("subjectId")) else "")
    student = _label(row.get("studentName")) or _label(row.get("studentNo"))
    prefix = " · ".join(filter(None, (exam, subject, student)))
    if _absent(row):
        detail = "免考" if _id(row.get("scoreStatus")) == 2 else "缺考"
    else:
        detail = f"{_format(_number(row['score']))} 分"
        if (full := _number(row.get("fullScore"))) is not None:
            detail += f"（满分 {_format(full)}）"
        for scope, rank_key, total_key, aliases in (
            ("班级", "rankNo", "rankTotal", ("classRank", "classRankTotal")),
            ("年级", "gradeRankNo", "gradeRankTotal", ("gradeRank", "gradeRankTotal")),
        ):
            rank = _id(row.get(rank_key)) or _id(row.get(aliases[0]))
            total = _id(row.get(total_key)) or _id(row.get(aliases[1]))
            if rank is not None and (total is None or rank <= total):
                detail += f"，{scope}第 {rank} 名" + (f"（共 {total} 人）" if total else "")
    return f"- {prefix}：{detail}" if prefix else f"- {detail}"


@dataclass
class ScoreQuery:
    pages: dict[int, tuple[ToolOutcome, list[dict], bool]] = field(default_factory=dict)

    def rows(self) -> tuple[list[dict], bool]:
        records = []
        seen = {}
        conflicting = set()
        last = max(self.pages)
        totals = {item[0].page_total for item in self.pages.values()}
        partial = len(self.pages) != last or len(totals) != 1 or None in totals
        for number in sorted(self.pages):
            outcome, rows, invalid = self.pages[number]
            partial |= invalid or outcome.truncated or outcome.has_more and number == last
            for row in rows:
                identifiers = tuple(_id(row.get(key)) for key in ("examId", "subjectId", "studentId"))
                key = identifiers if all(identifiers) else _id(row.get("id"))
                if key is not None and key in seen:
                    partial = True
                    if any(row.get(field) != seen[key].get(field)
                           for field in ("score", "fullScore", "passScore", "scoreStatus", "absentFlag")):
                        conflicting.add(key)
                    continue
                if key is not None:
                    seen[key] = row
                records.append((key, row))
        verified = [row for key, row in records if key not in conflicting]
        partial |= totals != {len(verified)}
        return verified, partial


def _row_statistics(rows: list[dict], question: str) -> list[str]:
    groups = defaultdict(list)
    for row in rows:
        subject = _id(row.get("subjectId")) or _label(row.get("subjectName"))
        groups[(_id(row.get("examId")), subject, _id(row.get("classId")))].append(row)
    lines = []
    wants_pass_rate = any(term in question for term in ("及格", "通过率"))
    for group in groups.values():
        first = group[0]
        exam = _label(first.get("examName"), f"考试 #{first['examId']}" if _id(first.get("examId")) else "")
        subject = _label(first.get("subjectName"), f"学科 #{first['subjectId']}" if _id(first.get("subjectId")) else "")
        scope = " · ".join(filter(None, (exam, subject, f"班级 #{first['classId']}" if _id(first.get("classId")) else "")))
        valid = [row for row in group if not _absent(row)]
        values = [_number(row["score"]) for row in valid]
        full_scores = {_number(row.get("fullScore")) for row in valid}
        facts = [f"有效成绩 {len(valid)} 条", f"缺考或免考 {len(group) - len(valid)} 条"]
        subject_identified = bool(_id(first.get("subjectId")) or _label(first.get("subjectName")))
        if len(valid) > 1 and (not subject_identified or not _id(first.get("examId"))):
            facts.append("缺少统一的考试或学科口径，无法汇总分数")
        elif valid and len(full_scores) == 1:
            average = sum(values) / len(values)
            facts += [f"平均分 {_format(average)} 分",
                      f"最高 {_format(max(values))} 分", f"最低 {_format(min(values))} 分"]
            if "标准差" in question:
                sample = "样本" in question
                divisor = len(values) - int(sample)
                if divisor:
                    variance = sum((value - average) ** 2 for value in values) / divisor
                    kind = "样本" if sample else "总体"
                    facts.append(f"{kind}标准差 {_format(variance.sqrt())} 分")
                else:
                    facts.append("样本标准差至少需要两条有效成绩")
            if (full := next(iter(full_scores))) is not None and full > 0:
                facts.append(f"平均得分率 {_format(sum(values) * 100 / (full * len(values)))}%")
        elif valid:
            facts.append("满分口径不同，无法汇总原始分数")
        if wants_pass_rate and valid:
            thresholds = [_number(row.get("passScore")) for row in valid]
            if any(
                threshold is None or (full := _number(row.get("fullScore"))) is not None and threshold > full
                for threshold, row in zip(thresholds, valid, strict=True)
            ):
                facts.append("缺少考试及格线，无法核算及格率")
            else:
                passed = sum(score >= threshold for score, threshold in zip(values, thresholds, strict=True))
                facts.append(f"及格率 {_format(Decimal(passed * 100) / len(valid))}%（{passed}/{len(valid)}）")
        lines.append("- " + (f"{scope}：" if scope else "") + "，".join(facts))
    return lines


def _metrics(row: dict, fields: tuple[tuple[str, str, str], ...]) -> str:
    return "，".join(
        f"{name} {_format(value)}{unit}" for key, name, unit in fields
        if (value := _number(row.get(key))) is not None and (unit != "%" or value <= 100)
    )


_RATES = (("averageRate", "平均得分率", "%"), ("passRate", "及格率", "%"),
          ("excellentRate", "优秀率", "%"))


def _render_analysis(data: dict, question: str, *, truncated: bool) -> str:
    overview = data["overview"]
    facts = _metrics(overview, (("scoreCount", "成绩记录", " 条"), ("absentCount", "缺考或无有效成绩", " 条"),
                                ("studentCount", "涉及学生", " 人"), ("examCount", "涉及考试", " 场")))
    if overview["scoreCount"] > (overview.get("absentCount") or 0):
        rates = _metrics(overview, _RATES)
        facts = "，".join(filter(None, (facts, rates)))
    else:
        facts += "。当前范围没有有效成绩可用于比较"
    lines = [f"{_label(data.get('scopeName'), '当前授权范围')}的成绩分析", "", facts + "。"]
    subjects = [row for row in _objects(data.get("subjects")) if _id(row.get("scoreCount"))]
    subject_lines = [
        f"- {_label(row.get('subjectName'), '未命名学科')}：" + _metrics(row, (
            ("scoreCount", "有效成绩", " 条"), ("averageScore", "平均分", " 分"), *_RATES,
        )) for row in subjects[:_DETAIL_LIMIT]
    ]
    if subject_lines:
        lines.extend(("", "各科表现", *subject_lines))
    if not truncated and any(term in question for term in ("偏科", "薄弱", "优势", "各科对比")):
        comparable = sorted(
            (rate, _label(row.get("subjectName"), "未命名学科"))
            for row in subjects if (rate := _number(row.get("averageRate"))) is not None and rate <= 100
        )
        if len(comparable) < 2:
            lines.append("当前范围缺少两个可比较的学科，无法判断跨学科差异。")
        else:
            low, high = comparable[0], comparable[-1]
            if low[0] != high[0]:
                lines.append(f"在已查询范围内，{high[1]}与{low[1]}的平均得分率相差 {_format(high[0] - low[0])} 个百分点。")
            else:
                lines.append("在已查询范围内，各可比学科的平均得分率相同。")
    if any(term in question for term in ("趋势", "变化", "进步", "下降")):
        trends = [row for row in _objects(data.get("trends")) if _id(row.get("scoreCount"))]
        if trends:
            lines.extend(("", "已返回的考试得分率", *(
                f"- {_label(row.get('examDate'))} {_label(row.get('label'))} "
                f"{_label(row.get('subjectName'))} {_metrics(row, _RATES[:1])}".strip()
                for row in trends[-_DETAIL_LIMIT:]
            )))
    if "分布" in question:
        distribution = _objects(data.get("distribution"))
        if distribution:
            lines.extend(("", "成绩分布", *(
                f"- {_label(row.get('label'))}：" + _metrics(row, (("count", "记录", " 条"), ("rate", "占比", "%")))
                for row in distribution[:_DETAIL_LIMIT]
            )))
    if len(subjects) > _DETAIL_LIMIT:
        lines.append(f"明细最多展示 {_DETAIL_LIMIT} 个学科，可按学科缩小范围。")
    return "\n".join(lines)


class ScoreEvidence:
    def __init__(self, scope: dict[str, int] | None = None) -> None:
        self.scope = scope or {}
        self.scope_conflict = False
        self.queries: dict[str, ScoreQuery] = {}
        self.analyses: dict[str, tuple[dict, bool]] = {}
        self.options: list[dict] = []

    def observe(self, query: str, call: dict, payload: str, outcome: ToolOutcome) -> bool:
        if outcome.tool not in SCORE_DATA_TOOLS or not outcome.success:
            return False
        data = json.loads(payload, parse_float=Decimal).get("data")
        if not isinstance(data, dict):
            return False
        if outcome.tool in SCORE_ROW_TOOLS:
            raw_rows = data.get("list")
            if not isinstance(raw_rows, list):
                return False
            args = call["args"]
            scoped_rows = [
                row for row in raw_rows if isinstance(row, dict)
                and _matches_scope(row, self.scope, require_values=True)
            ]
            self.scope_conflict |= bool(self.scope) and len(scoped_rows) != len(raw_rows)
            rows = [
                row for row in scoped_rows
                if _valid_row(row) and _matches_scope(row, args)
            ]
            scope = self.queries.setdefault(query, ScoreQuery())
            filters = {key: args[key] for key in ("examId", "subjectId", "classId", "studentId") if _id(args.get(key))}
            for index, row in enumerate(rows):
                rows[index] = {**filters, **{key: value for key, value in row.items() if value is not None}}
            scope.pages[int(args.get("pageNo") or 1)] = (outcome, rows, len(rows) != len(raw_rows))
            return bool(rows)
        if data.get("requiresSelection") is True:
            self.options = _objects(data.get("options"))
            return False
        analysis = data.get("analysis", data)
        overview = analysis.get("overview") if isinstance(analysis, dict) else None
        if not isinstance(overview, dict) or type(overview.get("scoreCount")) is not int or overview["scoreCount"] <= 0:
            return False
        if not _matches_scope(data, call["args"]):
            self.scope_conflict |= bool(self.scope)
            return False
        scope_key = {"CLASS": "classId", "SELF": "studentId"}.get(analysis.get("scopeType"))
        requested_scope = _id(call["args"].get(scope_key)) if scope_key else None
        if requested_scope is not None and _id(analysis.get("scopeId")) != requested_scope:
            self.scope_conflict |= bool(self.scope)
            return False
        if "subjectId" in self.scope and any(
            _id(row.get("subjectId")) != self.scope["subjectId"]
            for row in _objects(analysis.get("subjects"))
        ):
            self.scope_conflict = True
            return False
        self.analyses[query] = (analysis, outcome.truncated)
        return True

    def selection(self) -> str:
        if not self.options:
            return ""
        choices = [" · ".join(filter(None, (_label(row.get("className")), _label(row.get("subjectName")))))
                   for row in self.options[:_DETAIL_LIMIT]]
        return "请选择要分析的任教班级和学科。\n\n" + "\n".join(f"- {choice}" for choice in choices if choice)

    def incomplete(self) -> bool:
        return any(query.rows()[1] for query in self.queries.values()) or any(
            truncated for _, truncated in self.analyses.values()
        )

    def render(self, question: str) -> str:
        sections = []
        statistics = any(term in question for term in SCORE_STATISTICS)
        for query in self.queries.values():
            rows, partial = query.rows()
            if not rows:
                continue
            heading = f"本次查询已核对 {len(rows)} 条授权成绩记录。"
            if partial:
                heading += "结果仅含已核对的记录，无法计算全量统计。"
            lines = [heading]
            if not partial and statistics:
                group_stats = _row_statistics(rows, question)
                lines.extend(("", *group_stats[:_DETAIL_LIMIT]))
                if len(group_stats) > _DETAIL_LIMIT:
                    lines.append(f"统计仅展示前 {_DETAIL_LIMIT} 组，可按考试或学科缩小范围。")
            if len(rows) <= _DETAIL_LIMIT or partial or not statistics:
                lines.extend(("", *(_score_line(row) for row in rows[:_DETAIL_LIMIT])))
            if len(rows) > _DETAIL_LIMIT:
                lines.append(f"可按考试、学科或学生缩小范围，查看最多 {_DETAIL_LIMIT} 条成绩明细。")
            sections.append("\n".join(lines))
        for analysis, truncated in self.analyses.values():
            text = _render_analysis(analysis, question, truncated=truncated)
            sections.append(text + ("\n\n部分分析明细未完整返回。" if truncated else ""))
        return "\n\n".join(dict.fromkeys(sections))
