<template>
  <div class="kw">
    <div v-for="(item, index) in items" :key="index" class="kw-row">
      <span
        class="dot"
        :style="{ background: colorFor(index), opacity: item.enabled ? 1 : 0.35 }"
        :title="`识别命中时用这个颜色框出`"
      ></span>
      <el-checkbox v-model="item.enabled" @change="notify" />
      <el-input
        v-model="item.text"
        class="kw-input"
        maxlength="100"
        :placeholder="placeholder"
        @change="notify"
      />
      <el-select v-model="item.scope" class="kw-scope" size="small" @change="notify">
        <el-option label="整行" value="LINE" />
        <el-option label="只框词" value="WORD" />
      </el-select>
      <el-button link type="danger" :disabled="items.length === 1" @click="remove(index)">删除</el-button>
    </div>

    <div class="kw-foot">
      <el-button size="small" :disabled="items.length >= MAX" @click="add">+ 添加一项</el-button>
      <span class="kw-tip">
        已启用 {{ enabledCount }} 项 / 共 {{ items.length }} 项 · 最多 {{ MAX }} 项
      </span>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue';
import { colorFor } from '../lib/colors';

const MAX = 12;

const props = defineProps({
  modelValue: { type: Array, default: () => [] },
  matchType: { type: String, default: 'KEYWORD' },
});

const emit = defineEmits(['update:modelValue']);

const items = computed(() => props.modelValue || []);

const enabledCount = computed(() => items.value.filter((item) => item && item.enabled).length);

const placeholder = computed(() =>
  props.matchType === 'REGEX' ? '正则，例如 \\d{6,} 或 N/?A' : '要标出来的字，例如 N/A、订单号'
);

function notify() {
  emit('update:modelValue', [...items.value]);
}

function add() {
  if (items.value.length >= MAX) {
    return;
  }
  emit('update:modelValue', [...items.value, { text: '', enabled: true, scope: 'LINE' }]);
}

function remove(index) {
  if (items.value.length === 1) {
    return;
  }
  const next = items.value.filter((_, i) => i !== index);
  emit('update:modelValue', next);
}
</script>

<style scoped>
.kw {
  width: 100%;
}

.kw-row {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
}

.dot {
  flex: none;
  width: 10px;
  height: 10px;
  border-radius: 2px;
}

.kw-input {
  flex: 1;
}

.kw-scope {
  flex: none;
  width: 92px;
}

.kw-foot {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 2px;
}

.kw-tip {
  font-size: 12px;
  color: #8a9099;
}
</style>
