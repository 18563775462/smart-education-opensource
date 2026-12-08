export interface AgentChartSeries {
  expression: string;
  name: string;
}

export interface AgentChartSpec {
  domain: [number, number];
  samples: number;
  series: AgentChartSeries[];
  title: string;
  xLabel: string;
  yLabel: string;
}

export interface AgentMessageParts {
  charts: AgentChartSpec[];
  options: string[];
  text: string;
}

const OPTIONS_PATTERN = /<!--edu-agent-options:\s*(\[[\s\S]*?\])-->/g;
const CHART_PATTERN = /<!--edu-agent-chart:\s*(\{[\s\S]*?\})-->/g;
// 历史回复可能在正文没有要求选择时也附带了选项标记。
const CHOICE_REQUEST_PATTERN =
  /(?:请(?:你)?(?:选择|选出|从.{1,32}中选)|请(?:指定|确认)(?:其中|一[个项]|[^。！？?!\n]{0,20}哪)|或选择|选择一项|任选一项)/;
const CHOICE_QUESTION_PATTERN =
  /(?:以下哪|哪(?:一)?[个场位名门次条项种套类]|还是)[^。！？?!\n]*[？?]/;
// 流式输出时标记尚未闭合，先隐藏半截标记，避免正文闪出原始 JSON。
const PARTIAL_PATTERN = /\n*<!--[\s\S]*$/;
const DEV_RECORD_MARKERS = [
  '白板联调',
  '练习闭环',
  '快照回归',
  '复练证据',
  '联调测试',
  '测试题库',
  '自主测试',
  '内部联调',
  '联调数据',
  '联调记录',
];
const DEV_RECORD_ASCII_MARKERS = [
  'tmp',
  'temp',
  'demo',
  'debug',
  'dummy',
  'fixture',
  'mock',
  'smoke',
];
const DEV_FIELD_PATTERN =
  /\b(?:traceId|requestId|dataScope|hasMore|pageNo|pageSize|examId|classId|studentId|bankId|knowledgePointId|tenantId|schoolId|subjectId|gradeId|attachmentId|scanTaskId|homeworkId|submissionId|recordId|paperQuestionId|snapshotStatus|masterStatus|canEdit|editable)\b/i;
const LONG_ID_PATTERN =
  /(?:(?<![A-Za-z])ID|编号)\s*[:：=#]?\s*\d{3,}\b|#\d{3,}\b/i;
const HASH_SUFFIX_PATTERN = /…[0-9a-f]{6}\b/i;

export function isDeveloperRecord(value: string) {
  const text = String(value || '');
  if (DEV_RECORD_MARKERS.some((marker) => text.includes(marker))) return true;
  const lowered = text.toLowerCase();
  if (
    DEV_RECORD_ASCII_MARKERS.some((marker) =>
      new RegExp(`\\b${marker}\\b`, 'i').test(lowered),
    )
  ) {
    return true;
  }
  return HASH_SUFFIX_PATTERN.test(text);
}

function sanitizeUserFacingText(value: string) {
  return String(value || '')
    .split('\n')
    .filter(
      (line) =>
        !isDeveloperRecord(line) &&
        !DEV_FIELD_PATTERN.test(line) &&
        !LONG_ID_PATTERN.test(line),
    )
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trimEnd();
}

function asRecord(value: unknown): Record<string, unknown> | undefined {
  return value && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : undefined;
}

function parseOptions(raw: string): string[] {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .filter((item): item is string => typeof item === 'string')
      .map((item) => item.replace(/\s+/g, ' ').trim().slice(0, 60))
      .filter((item, index, values) => Boolean(item) && values.indexOf(item) === index)
      .slice(0, 4);
  } catch {
    return [];
  }
}

function parseChart(raw: string): AgentChartSpec | null {
  try {
    const parsed = asRecord(JSON.parse(raw));
    if (!parsed) return null;
    const series = (Array.isArray(parsed.series) ? parsed.series : [])
      .slice(0, 2)
      .flatMap((item): AgentChartSeries[] => {
        if (typeof item === 'string') {
          const expression = item.trim();
          return expression && expression.length <= 300
            ? [{ expression, name: expression.slice(0, 48) }]
            : [];
        }
        const entry = asRecord(item);
        const expression = String(
          entry?.expression ?? entry?.formula ?? '',
        ).trim();
        if (!expression || expression.length > 300) return [];
        const name = String(entry?.name ?? expression).trim().slice(0, 48);
        return [{ expression, name: name || expression }];
      });
    if (!series.length) return null;

    let [start, end] = [-6.28, 6.28];
    if (Array.isArray(parsed.domain) && parsed.domain.length === 2) {
      const nextStart = Number(parsed.domain[0]);
      const nextEnd = Number(parsed.domain[1]);
      if (
        Number.isFinite(nextStart) &&
        Number.isFinite(nextEnd) &&
        nextStart < nextEnd &&
        Math.abs(nextStart) <= 1e6 &&
        Math.abs(nextEnd) <= 1e6 &&
        nextEnd - nextStart <= 1e5
      ) {
        [start, end] = [nextStart, nextEnd];
      }
    }
    const samplesValue = Number(parsed.samples);
    const samples = Number.isFinite(samplesValue)
      ? Math.max(81, Math.min(601, Math.round(samplesValue)))
      : 401;
    return {
      domain: [start, end],
      samples,
      series,
      title: String(parsed.title ?? series[0]!.name).trim().slice(0, 80),
      xLabel: String(parsed.xLabel ?? 'x').trim().slice(0, 24) || 'x',
      yLabel: String(parsed.yLabel ?? 'y').trim().slice(0, 24) || 'y',
    };
  } catch {
    return null;
  }
}

/** 拆出回答正文、可点击选项和函数图像；历史消息和通知只使用 text。 */
export function splitAgentMessage(content: string): AgentMessageParts {
  let text = String(content || '');
  let options: string[] = [];
  for (const match of text.matchAll(OPTIONS_PATTERN)) {
    const parsed = parseOptions(match[1] ?? '[]');
    if (parsed.length >= 2) options = parsed;
  }
  text = text.replace(OPTIONS_PATTERN, '');

  const charts: AgentChartSpec[] = [];
  for (const match of text.matchAll(CHART_PATTERN)) {
    const chart = parseChart(match[1] ?? '{}');
    if (chart) charts.push(chart);
  }
  text = text.replace(CHART_PATTERN, '');
  text = sanitizeUserFacingText(text.replace(PARTIAL_PATTERN, '').trimEnd());

  const asksForChoice =
    CHOICE_REQUEST_PATTERN.test(text) || CHOICE_QUESTION_PATTERN.test(text);
  return { charts: charts.slice(0, 2), options: asksForChoice ? options : [], text };
}

export function stripAgentMarkers(content: string): string {
  return splitAgentMessage(content).text;
}
