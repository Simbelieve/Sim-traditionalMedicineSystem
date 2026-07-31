<template>
  <div class="tree-node">
    <div
      class="node-row"
      :class="{
        'is-leaf': !hasChildren,
        'is-expanded': hasChildren && expanded,
        'is-intermediate': hasChildren && indeterminate,
        'is-selected': !hasChildren && selected,
      }"
      @click="handleClick"
    >
      <span v-if="hasChildren" class="node-arrow" :class="{ expanded }">▶</span>
      <span v-else class="node-leaf-bullet" :class="{ selected: selected }">●</span>

      <span class="node-label" :class="{ highlight: !!searchText && matchesSearch, selected: !hasChildren && selected }">
        {{ node.label }}
      </span>

      <span class="node-check">
        <span v-if="hasChildren">
          <span v-if="allSelected" class="check-icon checked">✓</span>
          <span v-else-if="indeterminate" class="check-icon intermediate">━</span>
          <span v-else class="check-icon unchecked">○</span>
        </span>
        <span v-else>
          <span v-if="selected" class="check-icon checked selected-leaf">✓</span>
          <span v-else class="check-icon unchecked">○</span>
        </span>
      </span>
    </div>

    <div v-if="hasChildren && expanded" class="node-children">
      <TreeNode
        v-for="child in node.children!"
        :key="child.key"
        :node="child"
        :selection="selection"
        :expanded-keys="expandedKeys"
        :search-text="searchText"
        @toggle="(k: string) => emit('toggle', k)"
        @expand="(k: string) => emit('expand', k)"
        @collapse="(k: string) => emit('collapse', k)"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { SymptomNode } from "./SymptomTree.vue";

const props = defineProps<{
  node: SymptomNode;
  selection: Set<string>;
  expandedKeys: Set<string>;
  searchText: string;
}>();

const emit = defineEmits<{
  (e: "toggle", key: string): void;
  (e: "expand", key: string): void;
  (e: "collapse", key: string): void;
}>();

const hasChildren = !!(props.node.children?.length);

const expanded = computed(() => props.expandedKeys.has(props.node.key));
const selected = computed(() => props.selection.has(props.node.label));

function isStringInChildren(n: SymptomNode): boolean {
  if (!n.children?.length) return props.selection.has(n.label);
  return n.children.every(isStringInChildren);
}

function anyInChildren(n: SymptomNode): boolean {
  if (!n.children?.length) return props.selection.has(n.label);
  return n.children.some(anyInChildren);
}

const allSelected = computed(
  () => hasChildren && isStringInChildren(props.node)
);
const indeterminate = computed(
  () =>
    hasChildren &&
    !allSelected.value &&
    anyInChildren(props.node)
);

const matchesSearch = computed(
  () =>
    !!(
      props.searchText &&
      props.node.label.toLowerCase().includes(props.searchText.toLowerCase())
    )
);

function handleClick() {
  if (!hasChildren) {
    emit("toggle", props.node.label);
  } else {
    if (expanded.value) {
      emit("collapse", props.node.key);
    } else {
      emit("expand", props.node.key);
    }
  }
}
</script>

<style scoped>
.tree-node {
  user-select: none;
}

.node-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 20px;
  cursor: pointer;
  transition: all 0.15s ease;
  border-left: 3px solid transparent;
}

.node-row:hover {
  background: #f0fdf4;
}

.node-row.is-leaf:hover {
  border-left-color: #86efac;
  background: #f0fdf4;
}

/* ------- 选中态：强视觉区分 ------- */

.node-row.is-selected {
  background: linear-gradient(135deg, #dcfce7 0%, #bbf7d0 100%);
  border-left: 3px solid #16a34a;
  padding: 11px 20px 11px 17px;
}

.node-row.is-selected:hover {
  background: linear-gradient(135deg, #bbf7d0 0%, #86efac 100%);
  border-left-color: #15803d;
}

.node-row:not(.is-leaf):hover {
  border-left-color: #86efac;
  background: #f9fafb;
}

.node-row.is-intermediate {
  background: #fffbeb;
}

.node-arrow {
  font-size: 10px;
  color: #9ca3af;
  width: 16px;
  text-align: center;
  transition: transform 0.2s ease;
  flex-shrink: 0;
  line-height: 1;
}

.node-arrow.expanded {
  transform: rotate(90deg);
}

.node-leaf-bullet {
  font-size: 6px;
  color: #d1d5db;
  width: 16px;
  text-align: center;
  flex-shrink: 0;
  transition: all 0.15s ease;
}

.node-leaf-bullet.selected {
  font-size: 8px;
  color: #16a34a;
}

.node-label {
  flex: 1;
  font-size: 14px;
  color: #64748b;
  font-weight: 400;
  transition: all 0.15s ease;
}

.node-row:not(.is-leaf) .node-label {
  font-weight: 600;
  color: #1e293b;
}

.node-label.selected {
  color: #166534;
  font-weight: 700;
  font-size: 15px;
}

.node-label.highlight {
  color: #2d8a6e;
  text-decoration: underline;
  text-decoration-color: #86efac;
}

.node-check {
  flex-shrink: 0;
  width: 22px;
  height: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.check-icon {
  font-size: 16px;
  transition: all 0.15s ease;
  font-weight: bold;
}

.check-icon.checked {
  color: #16a34a;
  font-size: 14px;
}

.check-icon.checked.selected-leaf {
  font-size: 18px;
  color: #15803d;
}

.check-icon.intermediate {
  color: #f59e0b;
  font-size: 14px;
}

.check-icon.unchecked {
  color: #d1d5db;
  font-size: 16px;
}

.node-row:hover .check-icon.unchecked {
  color: #9ca3af;
}

.node-children {
  padding-left: 0;
}
</style>
