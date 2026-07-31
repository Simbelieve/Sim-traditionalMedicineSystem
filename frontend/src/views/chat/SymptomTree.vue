<template>
  <div class="symptom-tree">
    <div class="tree-header">
      <h3 class="tree-title">
        <span class="tree-icon">🌡️</span>
        症状选择
      </h3>
      <span class="tree-desc">请点选您的症状，支持多选末级症状</span>
    </div>

    <div v-if="searchable" class="tree-search">
      <input
        v-model="searchText"
        type="text"
        class="search-input"
        placeholder="搜索症状..."
      />
      <span v-if="!searchText" class="search-icon">🔍</span>
      <span v-else class="search-clear" @click="searchText = ''">✕</span>
    </div>

    <div class="tree-body">
      <div class="tree-stats">
        <span class="stats-selected">
          已选择 <strong>{{ leafCount }}</strong> 项症状
        </span>
        <button
          v-if="leafCount > 0"
          class="stats-clear"
          @click="clearAll"
        >
          清空
        </button>
      </div>

      <div class="tree-scroll">
        <div v-if="filteredTree.length === 0" class="tree-empty">
          <span class="empty-icon">🔍</span>
          <span>未找到匹配的症状</span>
        </div>
        <TreeNode
          v-for="node in filteredTree"
          :key="node.key"
          :node="node"
          :selection="selectedSet"
          :expanded-keys="expandedKeys"
          :search-text="searchText"
          @toggle="onToggleLeaf"
          @expand="onExpand"
          @collapse="onCollapse"
        />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import TreeNode from "./TreeNode.vue";

export interface SymptomNode {
  key: string;
  label: string;
  children?: SymptomNode[];
}

const props = withDefaults(
  defineProps<{
    modelValue: string[];
    treeData?: SymptomNode[];
    searchable?: boolean;
  }>(),
  {
    modelValue: () => [],
    searchable: true,
  }
);

const emit = defineEmits<{
  (e: "update:modelValue", value: string[]): void;
}>();

const searchText = ref("");

const manuallyExpanded = ref<Set<string>>(new Set());
const searchExpanded = ref<Set<string>>(new Set());

const selectedSet = computed(() => new Set(props.modelValue));

const expandedKeys = computed(() =>
  searchText.value ? searchExpanded.value : manuallyExpanded.value
);

function collectAllLeafLabels(nodes: SymptomNode[]): string[] {
  const labels: string[] = [];
  function walk(list: SymptomNode[]) {
    for (const n of list) {
      if (!n.children?.length) {
        labels.push(n.label);
      } else {
        walk(n.children);
      }
    }
  }
  walk(nodes);
  return labels;
}

const allLeafLabels = computed(() => collectAllLeafLabels(treeDataInternal.value));
const leafCount = computed(
  () => props.modelValue.filter((v) => allLeafLabels.value.includes(v)).length
);

/* ---- default hierarchical tree data (3 levels) ---- */

const defaultTreeData: SymptomNode[] = [
  {
    key: "general", label: "全身症状",
    children: [
      {
        key: "general_temp", label: "体温异常",
        children: [
          { key: "fever", label: "发热" },
          { key: "aversion_cold", label: "恶寒" },
          { key: "aversion_wind", label: "恶风" },
          { key: "chill", label: "畏寒" },
          { key: "low_fever", label: "低热" },
          { key: "high_fever", label: "高热" },
        ],
      },
      {
        key: "general_sweat", label: "汗出异常",
        children: [
          { key: "spontaneous_sweat", label: "自汗" },
          { key: "night_sweat", label: "盗汗" },
          { key: "profuse_sweat", label: "汗多" },
          { key: "scanty_sweat", label: "汗少" },
        ],
      },
      {
        key: "general_fatigue", label: "体力精神",
        children: [
          { key: "fatigue", label: "乏力" },
          { key: "fatigue_tired", label: "疲劳" },
          { key: "lassitude", label: "倦怠" },
          { key: "drowsy", label: "困倦" },
          { key: "lethargy", label: "嗜睡" },
          { key: "low_spirit", label: "精神不振" },
        ],
      },
      {
        key: "general_sleep", label: "睡眠障碍",
        children: [
          { key: "insomnia", label: "失眠" },
          { key: "dreamful", label: "多梦" },
          { key: "light_sleep", label: "易醒" },
          { key: "forgetful", label: "健忘" },
        ],
      },
      {
        key: "general_mood", label: "情志异常",
        children: [
          { key: "irritable", label: "烦躁" },
          { key: "anger", label: "易怒" },
          { key: "depressed", label: "抑郁" },
          { key: "anxious", label: "焦虑" },
          { key: "fearful", label: "恐惧" },
          { key: "startled", label: "惊悸" },
        ],
      },
      {
        key: "general_weight", label: "体重与水肿",
        children: [
          { key: "weight_loss", label: "体重下降" },
          { key: "weight_gain", label: "体重增加" },
          { key: "edema", label: "水肿" },
          { key: "local_edema", label: "局部水肿" },
          { key: "whole_body_edema", label: "全身浮肿" },
        ],
      },
    ],
  },
  {
    key: "head_face", label: "头面部",
    children: [
      {
        key: "head", label: "头部",
        children: [
          { key: "headache", label: "头痛" },
          { key: "dizziness", label: "头晕" },
          { key: "head_distention", label: "头胀" },
          { key: "head_heaviness", label: "头重" },
          { key: "vertigo", label: "眩晕" },
          { key: "migraine", label: "偏头痛" },
          { key: "scalp_numb", label: "头皮麻木" },
        ],
      },
      {
        key: "eye", label: "眼部",
        children: [
          { key: "dry_eye", label: "眼干" },
          { key: "astringent_eye", label: "眼涩" },
          { key: "distended_eye", label: "眼胀" },
          { key: "eye_pain", label: "眼痛" },
          { key: "blurred_vision", label: "视物模糊" },
          { key: "dim_vision", label: "视物昏花" },
          { key: "red_eye", label: "目赤" },
          { key: "itchy_eye", label: "目痒" },
          { key: "tearing", label: "流泪" },
        ],
      },
      {
        key: "ear", label: "耳部",
        children: [
          { key: "tinnitus", label: "耳鸣" },
          { key: "deafness", label: "耳聋" },
          { key: "ear_distention", label: "耳胀" },
          { key: "ear_pain", label: "耳痛" },
        ],
      },
      {
        key: "nose", label: "鼻部",
        children: [
          { key: "nasal_congestion", label: "鼻塞" },
          { key: "dry_nose", label: "鼻干" },
          { key: "epistaxis", label: "鼻衄" },
          { key: "hyposmia", label: "嗅觉减退" },
        ],
      },
      {
        key: "mouth", label: "口腔",
        children: [
          { key: "dry_mouth", label: "口干" },
          { key: "bitter_mouth", label: "口苦" },
          { key: "sticky_mouth", label: "口粘" },
          { key: "oral_ulcer", label: "口腔溃疡" },
          { key: "toothache", label: "牙痛" },
          { key: "gum_bleeding", label: "牙龈出血" },
          { key: "thick_coating", label: "舌苔厚" },
        ],
      },
      {
        key: "face", label: "面色",
        children: [
          { key: "pale_face", label: "面色苍白" },
          { key: "sallow_face", label: "面色萎黄" },
          { key: "flushed_face", label: "面色潮红" },
          { key: "facial_swelling", label: "面浮" },
        ],
      },
    ],
  },
  {
    key: "chest", label: "胸部",
    children: [
      {
        key: "chest_discomfort", label: "胸部不适",
        children: [
          { key: "chest_oppression", label: "胸闷" },
          { key: "chest_pain", label: "胸痛" },
          { key: "chest_distention", label: "胸胀" },
          { key: "hypochondriac", label: "胸胁胀痛" },
        ],
      },
      {
        key: "heart", label: "心悸",
        children: [
          { key: "palpitation", label: "心悸" },
          { key: "flustered", label: "心慌" },
        ],
      },
      {
        key: "breathing", label: "呼吸症状",
        children: [
          { key: "short_breath", label: "气短" },
          { key: "rapid_breath", label: "气促" },
          { key: "dyspnea", label: "呼吸困难" },
          { key: "wheezing", label: "喘息" },
        ],
      },
      {
        key: "cough", label: "咳嗽咳痰",
        children: [
          { key: "cough_symptom", label: "咳嗽" },
          { key: "dry_cough", label: "干咳" },
          { key: "expectoration", label: "咳痰" },
          { key: "much_sputum", label: "痰多" },
          { key: "little_sputum", label: "痰少" },
          { key: "sticky_sputum", label: "痰粘" },
          { key: "white_sputum", label: "痰白" },
          { key: "yellow_sputum", label: "痰黄" },
          { key: "bloody_sputum", label: "痰中带血" },
        ],
      },
    ],
  },
  {
    key: "abdomen", label: "腹部",
    children: [
      {
        key: "stomach", label: "胃脘",
        children: [
          { key: "epigastric_pain", label: "胃脘痛" },
          { key: "gastric_distention", label: "胃胀" },
          { key: "belching", label: "嗳气" },
          { key: "acid_reflux", label: "反酸" },
          { key: "heartburn", label: "烧心" },
          { key: "nausea", label: "恶心" },
          { key: "vomiting", label: "呕吐" },
        ],
      },
      {
        key: "appetite", label: "饮食",
        children: [
          { key: "poor_appetite", label: "食欲不振" },
          { key: "indigestion", label: "消化不良" },
        ],
      },
      {
        key: "abdominal", label: "腹部不适",
        children: [
          { key: "abdominal_distention", label: "腹胀" },
          { key: "abdominal_pain", label: "腹痛" },
          { key: "borborygmus", label: "肠鸣" },
        ],
      },
      {
        key: "bowel", label: "大便异常",
        children: [
          { key: "diarrhea", label: "腹泻" },
          { key: "constipation", label: "便秘" },
          { key: "dry_stool", label: "大便干结" },
          { key: "loose_stool", label: "大便稀溏" },
          { key: "bloody_stool", label: "大便带血" },
          { key: "tenesmus", label: "里急后重" },
        ],
      },
    ],
  },
  {
    key: "limbs", label: "四肢",
    children: [
      {
        key: "joint", label: "关节",
        children: [
          { key: "joint_pain", label: "关节痛" },
          { key: "joint_swelling", label: "关节肿胀" },
          { key: "joint_soreness", label: "关节酸痛" },
          { key: "limited_mobility", label: "活动不利" },
        ],
      },
      {
        key: "muscle_limb", label: "肌肉与肢体",
        children: [
          { key: "muscle_soreness", label: "肌肉酸痛" },
          { key: "muscle_numbness", label: "肌肉麻木" },
          { key: "limb_numbness", label: "四肢麻木" },
          { key: "cold_limbs", label: "四肢不温" },
          { key: "palm_heat", label: "手足心热" },
          { key: "limb_heaviness", label: "肢体困重" },
          { key: "limb_fatigue", label: "肢体倦怠" },
          { key: "muscle_spasm", label: "筋脉拘急" },
        ],
      },
    ],
  },
  {
    key: "skin", label: "皮肤",
    children: [
      {
        key: "skin_lesion", label: "皮损",
        children: [
          { key: "rash", label: "皮疹" },
          { key: "papule", label: "丘疹" },
          { key: "blister", label: "疱疹" },
          { key: "nodule", label: "皮下结节" },
        ],
      },
      {
        key: "skin_sensation", label: "感觉与外观",
        children: [
          { key: "pruritus", label: "瘙痒" },
          { key: "swelling", label: "红肿" },
          { key: "desquamation", label: "脱屑" },
          { key: "dry_skin", label: "干燥" },
          { key: "discoloration", label: "肤色改变" },
          { key: "ulceration", label: "皮肤破溃" },
        ],
      },
    ],
  },
  {
    key: "urination", label: "二便",
    children: [
      {
        key: "urine_volume", label: "尿量异常",
        children: [
          { key: "oliguria", label: "尿少" },
          { key: "clear_urine", label: "小便清长" },
          { key: "scanty_dark", label: "小便短赤" },
          { key: "yellow_urine", label: "小便黄" },
          { key: "nocturia", label: "夜尿多" },
        ],
      },
      {
        key: "urination_symptoms", label: "排尿异常",
        children: [
          { key: "frequent_urination", label: "尿频" },
          { key: "urgent_urination", label: "尿急" },
          { key: "painful_urination", label: "尿痛" },
          { key: "incomplete_urination", label: "尿不尽" },
          { key: "hematuria", label: "尿血" },
        ],
      },
    ],
  },
  {
    key: "menstruation", label: "月经",
    children: [
      {
        key: "menstrual_cycle", label: "周期异常",
        children: [
          { key: "early_menses", label: "月经提前" },
          { key: "late_menses", label: "月经推迟" },
          { key: "irregular_menses", label: "月经紊乱" },
          { key: "amenorrhea", label: "闭经" },
        ],
      },
      {
        key: "menstrual_volume", label: "经量异常",
        children: [
          { key: "heavy_menses", label: "月经量多" },
          { key: "scanty_menses", label: "月经量少" },
        ],
      },
      {
        key: "menstrual_pain", label: "痛经",
        children: [
          { key: "dysmenorrhea", label: "痛经" },
          { key: "premenstrual_pain", label: "经前腹痛" },
          { key: "blood_clots", label: "血块" },
        ],
      },
      {
        key: "menstrual_other", label: "其他",
        children: [
          { key: "leukorrhea", label: "白带异常" },
          { key: "menstrual_irregular", label: "月经不调" },
        ],
      },
    ],
  },
  {
    key: "other", label: "其他",
    children: [
      {
        key: "male", label: "男科",
        children: [
          { key: "impotence", label: "阳痿" },
          { key: "premature_ejaculation", label: "早泄" },
          { key: "nocturnal_emission", label: "遗精" },
        ],
      },
      {
        key: "neuro", label: "神经系统",
        children: [
          { key: "poor_concentration", label: "注意力不集中" },
          { key: "slurred_speech", label: "言语不利" },
          { key: "facial_paralysis", label: "口眼歪斜" },
          { key: "hemiplegia", label: "半身不遂" },
        ],
      },
      {
        key: "misc", label: "其他病症",
        children: [
          { key: "breast_distention", label: "乳房胀痛" },
          { key: "hemorrhoid", label: "痔疮" },
          { key: "anal_prolapse", label: "肛门坠胀" },
        ],
      },
    ],
  },
];

const treeDataInternal = computed(() => props.treeData ?? defaultTreeData);

/* ---- search filtering ---- */

function filterTree(
  nodes: SymptomNode[],
  search: string
): { filtered: SymptomNode[]; expandedKeys: string[] } {
  if (!search) return { filtered: nodes, expandedKeys: [] };

  const expandedKeys: string[] = [];
  const lower = search.toLowerCase();

  function filter(list: SymptomNode[]): SymptomNode[] {
    const result: SymptomNode[] = [];
    for (const node of list) {
      if (!node.children?.length) {
        if (node.label.toLowerCase().includes(lower)) {
          result.push(node);
        }
      } else {
        const filteredChildren = filter(node.children);
        if (filteredChildren.length > 0) {
          expandedKeys.push(node.key);
          result.push({ ...node, children: filteredChildren });
        } else if (node.label.toLowerCase().includes(lower)) {
          expandedKeys.push(node.key);
          result.push({ ...node });
        }
      }
    }
    return result;
  }

  return { filtered: filter(nodes), expandedKeys };
}

const filteredTree = computed(() => {
  const { filtered, expandedKeys } = filterTree(
    treeDataInternal.value,
    searchText.value
  );
  if (searchText.value) {
    searchExpanded.value = new Set(expandedKeys);
  }
  return filtered;
});

/* ---- events ---- */

function onToggleLeaf(key: string) {
  const set = new Set(props.modelValue);
  if (set.has(key)) {
    set.delete(key);
  } else {
    set.add(key);
  }
  emit("update:modelValue", Array.from(set));
}

function onExpand(key: string) {
  const set = new Set(manuallyExpanded.value);
  set.add(key);
  manuallyExpanded.value = set;
}

function onCollapse(key: string) {
  const set = new Set(manuallyExpanded.value);
  set.delete(key);
  manuallyExpanded.value = set;
}

function clearAll() {
  emit("update:modelValue", []);
}
</script>

<style scoped>
.symptom-tree {
  background: #ffffff;
  border-radius: 16px;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.08);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.tree-header {
  padding: 20px 24px;
  border-bottom: 1px solid #f0f0f0;
  background: linear-gradient(135deg, #fafbfc 0%, #f5f7fa 100%);
}

.tree-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: #1a1a2e;
}

.tree-icon {
  font-size: 20px;
}

.tree-desc {
  display: block;
  margin-top: 8px;
  font-size: 13px;
  color: #6b7280;
}

.tree-search {
  position: relative;
  padding: 16px 24px;
  border-bottom: 1px solid #f0f0f0;
}

.search-input {
  width: 100%;
  padding: 10px 40px 10px 16px;
  border: 2px solid #e5e7eb;
  border-radius: 12px;
  font-size: 14px;
  transition: all 0.3s ease;
  box-sizing: border-box;
}

.search-input:focus {
  outline: none;
  border-color: #2d8a6e;
  box-shadow: 0 0 0 4px rgba(45, 138, 110, 0.1);
}

.search-icon,
.search-clear {
  position: absolute;
  right: 36px;
  top: 50%;
  transform: translateY(-50%);
  font-size: 14px;
  color: #9ca3af;
}

.search-clear {
  cursor: pointer;
  color: #6b7280;
  font-weight: bold;
}

.search-clear:hover {
  color: #dc2626;
}

.tree-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}

.tree-stats {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 24px;
  background: #f9fafb;
  border-bottom: 1px solid #f0f0f0;
}

.stats-selected {
  font-size: 13px;
  color: #374151;
}

.stats-selected strong {
  color: #2d8a6e;
  font-size: 15px;
}

.stats-clear {
  padding: 5px 14px;
  background: #f3f4f6;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  color: #6b7280;
  font-size: 13px;
  cursor: pointer;
  transition: all 0.2s ease;
}

.stats-clear:hover {
  background: #fee2e2;
  color: #dc2626;
  border-color: #fca5a5;
}

.tree-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 8px 0;
  max-height: 480px;
}

.tree-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 48px 20px;
  color: #9ca3af;
  font-size: 14px;
}

.empty-icon {
  font-size: 32px;
  opacity: 0.5;
}
</style>
