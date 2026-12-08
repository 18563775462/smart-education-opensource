<script lang="ts" setup>
import type { EchartsUIType } from '@vben/plugins/echarts';

import type { AgentChartSpec } from '../agent-message';

import { computed, onMounted, ref, watch } from 'vue';

import { IconifyIcon } from '@vben/icons';
import { EchartsUI, useEcharts } from '@vben/plugins/echarts';

import katex from 'katex';

import 'katex/dist/katex.min.css';

import { compileMath, normalizeMath } from '#/utils/whiteboard-math';

const props = defineProps<{ spec: AgentChartSpec }>();

const chartRef = ref<EchartsUIType>();
const { renderEcharts } = useEcharts(chartRef);
const error = ref('');
const chartKey = computed(
  () => `${props.spec.title}|${JSON.stringify(props.spec.series)}|${props.spec.domain.join(',')}`,
);

function toLatex(source: string) {
  let value = String(source || '').trim();
  if (!value || value.length > 120 || /[\u4E00-\u9FFF]/.test(value)) return '';
  if (/\\[a-zA-Z]+/.test(value)) return value;
  value = value.replace(
    /\b(sin|cos|tan|cot|sec|csc|log|ln|exp|sqrt|abs)\s*\(/g,
    '\\$1(',
  );
  value = value.replace(/\^(\d+(?:\.\d+)?)/g, '^{$1}');
  value = value.replace(/\*/g, ' \\cdot ');
  value = value.replace(/\bpi\b/g, '\\pi');
  return value;
}

const formulaHtml = computed(() => {
  const source =
    props.spec.series.length === 1
      ? props.spec.series[0]!.name
      : props.spec.title;
  const tex = toLatex(source);
  if (!tex) return '';
  try {
    return katex.renderToString(tex, {
      displayMode: false,
      strict: 'ignore',
      throwOnError: false,
      trust: false,
    });
  } catch {
    return '';
  }
});

const colors = ['#4d6bfe', '#f59e0b'];

function buildPoints(series: AgentChartSpec['series'][number], count: number) {
  const fn = compileMath(normalizeMath(series.expression));
  const [start, end] = props.spec.domain;
  const raw: Array<[number, null | number]> = [];
  const values: number[] = [];
  for (let index = 0; index < count; index += 1) {
    const x = start + (index * (end - start)) / (count - 1);
    let y = Number.NaN;
    try {
      y = fn({ t: 0, theta: 0, x, y: 0 });
    } catch {
      y = Number.NaN;
    }
    if (Number.isFinite(y) && Math.abs(y) <= 1e6) {
      raw.push([x, y]);
      values.push(y);
    } else {
      raw.push([x, null]);
    }
  }
  return { raw, values };
}

function quantile(sorted: number[], ratio: number) {
  return sorted[Math.min(sorted.length - 1, Math.floor((sorted.length - 1) * ratio))]!;
}

async function renderChart() {
  error.value = '';
  try {
    const count = Math.max(81, Math.min(601, props.spec.samples || 401));
    const sampled = props.spec.series.map((item) => ({
      ...item,
      ...buildPoints(item, count),
    }));
    const values = sampled.flatMap((item) => item.values).sort((a, b) => a - b);
    if (!values.length) throw new Error('函数在所选区间内没有可绘制的实数点');
    // 渐近线附近会出现极大的有限值；用四分位距剔除离群点，避免整张图被压扁。
    const q1 = quantile(values, 0.25);
    const q3 = quantile(values, 0.75);
    const iqr = q3 - q1;
    const lowerFence = q1 - 1.5 * iqr;
    const upperFence = q3 + 1.5 * iqr;
    const hasOutliers =
      iqr > 1e-9 &&
      (values[0]! < lowerFence || values[values.length - 1]! > upperFence);
    let min = hasOutliers ? lowerFence : values[0]!;
    let max = hasOutliers ? upperFence : values[values.length - 1]!;
    let range = max - min;
    if (!Number.isFinite(range) || range <= 1e-9) {
      const pad = Math.max(1, Math.abs(min) * 0.1);
      min -= pad;
      max += pad;
    } else {
      min -= range * 0.15;
      max += range * 0.15;
    }
    range = max - min;
    const lowerClip = min - range * 1.5;
    const upperClip = max + range * 1.5;
    const series = sampled.map((item, index) => ({
      clip: true,
      connectNulls: false,
      data: item.raw.map(([x, y]) =>
        y === null || y < lowerClip || y > upperClip ? [x, null] : [x, y],
      ),
      emphasis: { focus: 'series' },
      itemStyle: { color: colors[index % colors.length] },
      lineStyle: { width: 2.4 },
      name: item.name,
      showSymbol: false,
      smooth: false,
      type: 'line',
    }));
    await renderEcharts({
      animation: false,
      grid: { bottom: 38, left: 54, right: 26, top: 34 },
      legend: {
        show: series.length > 1,
        textStyle: { color: 'var(--el-text-color-secondary)', fontSize: 11 },
        top: 0,
      },
      series: series as any,
      tooltip: {
        axisPointer: { type: 'cross' },
        formatter: (params: any) => {
          const list = Array.isArray(params) ? params : [params];
          return list
            .filter((item: any) => item.value?.[1] !== null && item.value?.[1] !== undefined)
            .map(
              (item: any) =>
                `${item.marker} ${item.seriesName}<br/>x = ${Number(item.value[0]).toFixed(3)}<br/>y = ${Number(item.value[1]).toFixed(4)}`,
            )
            .join('<br/><br/>');
        },
        trigger: 'axis',
      },
      xAxis: {
        axisLabel: {
          fontSize: 11,
          formatter: (value: number) => String(Number(Number(value).toPrecision(4))),
        },
        axisLine: { lineStyle: { color: '#cbd5e1' } },
        min: props.spec.domain[0],
        max: props.spec.domain[1],
        name: props.spec.xLabel,
        nameGap: 26,
        nameLocation: 'end',
        splitLine: { lineStyle: { color: '#eef2f7' } },
        type: 'value',
      },
      yAxis: {
        axisLabel: {
          fontSize: 11,
          formatter: (value: number) => String(Number(Number(value).toPrecision(4))),
        },
        axisLine: { show: false },
        max,
        min,
        name: props.spec.yLabel,
        nameGap: 18,
        nameLocation: 'end',
        splitLine: { lineStyle: { color: '#eef2f7' } },
        type: 'value',
      },
    });
  } catch {
    error.value = '图像暂时无法绘制，请稍后重试或换一种函数写法。';
  }
}

onMounted(renderChart);
watch(chartKey, renderChart);
</script>

<template>
  <figure class="agent-chart">
    <figcaption>
      <span class="agent-chart-label">
        <IconifyIcon icon="lucide:chart-line" />
        函数图像
      </span>
      <span
        v-if="formulaHtml"
        class="agent-chart-formula"
        v-html="formulaHtml"
      ></span>
      <strong v-else>{{ spec.title }}</strong>
      <small>x ∈ [{{ spec.domain[0] }}, {{ spec.domain[1] }}]</small>
    </figcaption>
    <EchartsUI ref="chartRef" class="agent-chart-canvas" />
    <p v-if="error" class="agent-chart-error">{{ error }}</p>
  </figure>
</template>

<style scoped>
.agent-chart {
  margin: 14px 0 4px;
  padding: 12px 14px 4px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 14px;
  background: var(--el-bg-color);
  white-space: normal;
}

.agent-chart figcaption {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 2px;
}

.agent-chart-label {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 9px;
  border-radius: 999px;
  color: var(--el-color-primary);
  background: color-mix(in srgb, var(--el-color-primary) 9%, transparent);
  font-size: 11px;
  font-weight: 600;
}

.agent-chart-label svg {
  width: 13px;
  height: 13px;
}

.agent-chart figcaption strong {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.agent-chart-formula {
  display: inline-flex;
  align-items: center;
  color: var(--el-text-color-primary);
  font-size: 13px;
}

.agent-chart-formula :deep(.katex) {
  font-size: 1.02em;
}

.agent-chart figcaption small {
  color: var(--el-text-color-placeholder);
  font-size: 11px;
}

.agent-chart-canvas {
  height: 292px;
}

.agent-chart-error {
  margin: 6px 0 10px;
  color: var(--el-color-warning);
  font-size: 12px;
}
</style>
