<template>
  <div class="heatmap">
    <div class="heatmap-header">
      <span class="heatmap-icon">📈</span>
      <span class="heatmap-title">证候可信度热力图</span>
      <span v-if="dimensionHint" class="heatmap-hint">{{ dimensionHint }}</span>
    </div>

    <div ref="chartRef" class="chart"></div>

    <div v-if="isEmpty" class="empty">
      <span class="empty-icon">⏳</span>
      <span>请选择症状并开始问诊，系统将为您分析可能的证候</span>
    </div>

    <div class="legend-row">
      <span class="legend-item high">高可信 ≥70%</span>
      <span class="legend-item mid">中等 40-70%</span>
      <span class="legend-item low">低可信 &lt;40%</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import * as echarts from "echarts";

export type HeatmapItem = { label: string; confidence: number };

export interface HeatmapCell {
  symptom: string;
  syndrome: string;
  confidence: number;
}

const props = defineProps<{
  items?: HeatmapItem[];
  cells?: HeatmapCell[];
  title?: string;
}>();

const chartRef = ref<HTMLDivElement | null>(null);
let chartInstance: echarts.ECharts | null = null;

const isEmpty = computed(() => {
  const hasItems = props.items && props.items.length > 0;
  const hasCells = props.cells && props.cells.length > 0;
  return !hasItems && !hasCells;
});

const dimensionHint = computed(() => {
  if (isEmpty.value) return "";
  if (props.cells && props.cells.length > 0) {
    const sx = [...new Set(props.cells.map((c) => c.symptom))];
    const sy = [...new Set(props.cells.map((c) => c.syndrome))];
    return `${sx.length} 症状 × ${sy.length} 证候`;
  }
  if (props.items && props.items.length > 0) {
    return `${props.items.length} 个证候`;
  }
  return "";
});

function buildHeatmapOption() {
  let xData: string[] = [];
  let yData: string[] = [];
  let data: [number, number, number][] = [];

  if (props.cells && props.cells.length > 0) {
    xData = [...new Set(props.cells.map((c) => c.symptom))];
    yData = [...new Set(props.cells.map((c) => c.syndrome))];

    const xIdx = new Map(xData.map((v, i) => [v, i]));
    const yIdx = new Map(yData.map((v, i) => [v, i]));

    data = props.cells.map((c) => [
      xIdx.get(c.symptom)!,
      yIdx.get(c.syndrome)!,
      Math.round(c.confidence * 1000) / 10,
    ]);
  } else if (props.items && props.items.length > 0) {
    const sorted = [...props.items]
      .filter((x) => Number.isFinite(x.confidence))
      .sort((a, b) => b.confidence - a.confidence)
      .slice(0, 20);

    yData = sorted.map((t) => t.label);
    xData = ["证候置信度"];

    data = sorted.map((t, i) => [
      0,
      i,
      Math.round(t.confidence * 1000) / 10,
    ]);
  }

  if (data.length === 0) return null;

  const maxVal = Math.max(...data.map((d) => d[2]), 100);

  const option: echarts.EChartsOption = {
    tooltip: {
      position: "top",
      backgroundColor: "rgba(15,23,42,0.92)",
      borderColor: "transparent",
      textStyle: { color: "#f1f5f9", fontSize: 13 },
      formatter: (params: any) => {
        const d = params.data as [number, number, number];
        const sx = xData[d[0]] ?? "";
        const sy = yData[d[1]] ?? "";
        const val = d[2];
        const pct = val.toFixed(1);
        const level = val >= 70 ? "高可信" : val >= 40 ? "中等可信" : "低可信";
        return `<strong>${sx}</strong> → <strong>${sy}</strong><br/>
                置信度: <span style="color:#22c55e;font-weight:bold">${pct}%</span>
                <span style="margin-left:8px;font-size:11px;color:#94a3b8">${level}</span>`;
      },
    },
    grid: {
      left: yData.length > 0 ? Math.max(80, Math.min(140, Math.max(...yData.map((s) => s.length)) * 9)) : 80,
      right: 30,
      top: 30,
      bottom: xData[0]?.length ? Math.max(60, Math.max(...xData.map((s) => s.length)) * 8) : 50,
    },
    xAxis: {
      type: "category",
      data: xData,
      splitArea: { show: false },
      axisLabel: {
        fontSize: 12,
        fontWeight: 600,
        color: "#334155",
        rotate: xData.length > 1 ? 30 : 0,
      },
      axisLine: { lineStyle: { color: "#e2e8f0" } },
      axisTick: { show: false },
      position: xData.length === 1 ? "top" : "bottom",
    },
    yAxis: {
      type: "category",
      data: yData,
      inverse: true,
      splitArea: { show: false },
      axisLabel: {
        fontSize: 12,
        fontWeight: 500,
        color: "#475569",
        width: 80,
        overflow: "truncate",
      },
      axisLine: { show: false },
      axisTick: { show: false },
    },
    visualMap: {
      min: 0,
      max: maxVal,
      calculable: false,
      orient: "horizontal",
      left: "center",
      bottom: 0,
      itemWidth: 14,
      itemHeight: 100,
      textStyle: { color: "#64748b", fontSize: 11 },
      inRange: {
        color: [
          "#64748b", "#94a3b8", "#cbd5e1",
          "#d97706", "#f59e0b", "#fbbf24", "#fde68a",
          "#16a34a", "#22c55e", "#4ade80",
        ],
      },
      pieces: [
        { min: 70, max: 100, color: "#22c55e", label: "≥70%" },
        { min: 40, max: 70, color: "#f59e0b", label: "40-70%" },
        { min: 0, max: 40, color: "#94a3b8", label: "<40%" },
      ],
      show: false,
    },
    series: [
      {
        type: "heatmap",
        data,
        label: {
          show: data.length <= 30,
          fontSize: 11,
          fontWeight: 600,
          formatter: (p: any) => `${(p.data as number[])[2].toFixed(0)}%`,
        },
        emphasis: {
          itemStyle: {
            shadowBlur: 10,
            shadowColor: "rgba(0, 0, 0, 0.3)",
            borderColor: "#1e293b",
            borderWidth: 2,
          },
        },
        itemStyle: {
          borderColor: "#ffffff",
          borderWidth: 2,
          borderRadius: 4,
        },
        animationDuration: 600,
        animationEasing: "cubicOut",
      },
    ],
  };

  return option;
}

function renderChart() {
  if (!chartRef.value) return;
  if (isEmpty.value) {
    chartInstance?.clear();
    return;
  }

  if (!chartInstance) {
    chartInstance = echarts.init(chartRef.value);
  }

  const option = buildHeatmapOption();
  if (option) {
    chartInstance.setOption(option, true);
  } else {
    chartInstance.clear();
  }
}

onMounted(() => {
  renderChart();
  window.addEventListener("resize", handleResize);
});

onUnmounted(() => {
  window.removeEventListener("resize", handleResize);
  chartInstance?.dispose();
  chartInstance = null;
});

function handleResize() {
  chartInstance?.resize();
}

watch(
  () => [props.items, props.cells],
  () => renderChart(),
  { deep: true }
);
</script>

<style scoped>
.heatmap {
  margin: 20px;
  background: linear-gradient(135deg, #ffffff 0%, #f8fafc 100%);
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  padding: 16px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.05);
}

.heatmap-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  padding-bottom: 12px;
  border-bottom: 2px solid #e2e8f0;
}

.heatmap-icon {
  font-size: 18px;
}

.heatmap-title {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}

.heatmap-hint {
  margin-left: auto;
  font-size: 12px;
  color: #94a3b8;
  background: #f1f5f9;
  padding: 3px 10px;
  border-radius: 20px;
}

.chart {
  width: 100%;
  height: 380px;
}

.empty {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  margin-top: 20px;
  padding: 30px;
  background: #f8fafc;
  border-radius: 12px;
  color: #64748b;
  font-size: 14px;
}

.empty-icon {
  font-size: 24px;
}

.legend-row {
  display: flex;
  justify-content: center;
  gap: 24px;
  margin-top: 14px;
  padding-top: 10px;
  border-top: 1px solid #f1f5f9;
}

.legend-item {
  font-size: 12px;
  padding: 4px 12px;
  border-radius: 20px;
  font-weight: 500;
}

.legend-item.high {
  background: #dcfce7;
  color: #166534;
}

.legend-item.mid {
  background: #fef3c7;
  color: #92400e;
}

.legend-item.low {
  background: #f1f5f9;
  color: #475569;
}
</style>
