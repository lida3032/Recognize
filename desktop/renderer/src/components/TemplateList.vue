<template>
  <div class="tpl">
    <div v-if="modelValue.length" class="tpl-list">
      <div v-for="(item, index) in modelValue" :key="index" class="tpl-item">
        <span class="dot" :style="{ background: colorFor(index) }" />
        <img class="thumb" :src="dataUrl(item)" alt="" />
        <span class="name">{{ item.name || `模板${index + 1}` }}</span>
        <span class="meta">{{ sizeText(item) }}</span>
        <el-button link type="danger" @click="remove(index)">删除</el-button>
      </div>
    </div>

    <div class="tpl-add">
      <el-button :disabled="modelValue.length >= MAX" @click="pick">+ 添加模板图</el-button>
      <span class="hint">已选 {{ modelValue.length }} / {{ MAX }} 张，每张一种颜色</span>
    </div>
    <div class="note">模板请用屏幕上实际显示大小的截图：尺寸差超过 ±10% 不会命中。模板只在本次运行内有效，关掉程序要重选。</div>

    <input ref="fileInput" class="file" type="file" accept="image/png,image/jpeg" multiple @change="onPick" />
  </div>
</template>

<script setup>
import { ref } from 'vue';
import { ElMessage } from 'element-plus';

const MAX = 6;
const PALETTE = [
  '#ff4d4f', '#1677ff', '#52c41a', '#faad14', '#eb2f96', '#13c2c2',
  '#722ed1', '#fa8c16', '#2f54eb', '#a0d911', '#f5222d', '#8c8c8c',
];

const props = defineProps({
  modelValue: { type: Array, default: () => [] },
});
const emit = defineEmits(['update:modelValue']);

const fileInput = ref(null);

function colorFor(index) {
  return PALETTE[index % PALETTE.length];
}

function dataUrl(item) {
  const raw = String((item && item.image) || '');
  if (!raw) {
    return '';
  }
  return raw.startsWith('data:') ? raw : `data:image/png;base64,${raw}`;
}

function sizeText(item) {
  return item && item.text ? item.text : '';
}

function pick() {
  if (fileInput.value) {
    fileInput.value.click();
  }
}

function remove(index) {
  const next = props.modelValue.slice();
  next.splice(index, 1);
  emit('update:modelValue', next.map((it, i) => ({ ...it, colorIndex: i })));
}

function readFile(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ''));
    reader.onerror = () => reject(new Error('读图失败'));
    reader.readAsDataURL(file);
  });
}

async function onPick(event) {
  const files = Array.from((event.target && event.target.files) || []);
  if (event.target) {
    event.target.value = '';
  }
  if (!files.length) {
    return;
  }

  const list = props.modelValue.slice();
  for (const file of files) {
    if (list.length >= MAX) {
      ElMessage.warning(`最多 ${MAX} 张模板`);
      break;
    }
    if (!/^image\/(png|jpeg)$/.test(file.type)) {
      ElMessage.warning(`${file.name} 不是 PNG/JPEG，已跳过`);
      continue;
    }
    if (file.size > 4 * 1024 * 1024) {
      ElMessage.warning(`${file.name} 超过 4MB，已跳过`);
      continue;
    }
    let raw = '';
    try {
      raw = await readFile(file);
    } catch (err) {
      ElMessage.warning(`${file.name}：${err.message}`);
      continue;
    }
    const base64 = raw.includes(',') ? raw.slice(raw.indexOf(',') + 1) : raw;
    const info = await readSize(file);
    list.push({
      name: file.name.replace(/\.[^.]+$/, ''),
      image: base64,
      text: info,
      colorIndex: list.length,
    });
  }
  emit('update:modelValue', list);
}

/** 只用来显示尺寸，模板本身不缩放。 */
function readSize(file) {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      resolve(`${img.naturalWidth}×${img.naturalHeight}`);
      URL.revokeObjectURL(url);
    };
    img.onerror = () => {
      resolve('');
      URL.revokeObjectURL(url);
    };
    img.src = url;
  });
}
</script>

<style scoped>
.tpl {
  width: 100%;
}

.tpl-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 8px;
}

.tpl-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border: 1px solid #e5e6eb;
  border-radius: 6px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex: none;
}

.thumb {
  width: 40px;
  height: 40px;
  object-fit: contain;
  background: #f6f7f9;
  border-radius: 4px;
  flex: none;
}

.name {
  flex: 1;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.meta {
  font-size: 12px;
  color: #8a9099;
  flex: none;
}

.tpl-add {
  display: flex;
  align-items: center;
  gap: 10px;
}

.hint {
  font-size: 12px;
  color: #8a9099;
}

.note {
  margin-top: 6px;
  font-size: 12px;
  color: #8a9099;
  line-height: 1.5;
}

.file {
  display: none;
}
</style>
