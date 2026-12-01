<template>
  <div class="page">
    <header class="head">
      <div class="head-left">
        <div class="title">我在识别 · 设置</div>
        <div class="sub">改完保存就生效，不用重启；两种模式互斥，热键共用</div>
      </div>
      <el-tag :type="online ? 'success' : 'danger'" size="small" effect="plain" round>
        {{ online ? '后端已连接' : '后端未连接' }}
      </el-tag>
    </header>

    <el-alert
      v-if="!online"
      class="alert"
      type="error"
      :closable="false"
      show-icon
      :title="`连不上 127.0.0.1:8080（${errorText}）——可以继续填，但保存会失败`"
    />

    <el-form label-width="88px" label-position="left" class="form" @submit.prevent>
      <el-form-item label="识别模式">
        <div class="mode-row">
          <el-radio-group v-model="form.mode">
            <el-radio-button value="TEXT">文字识别</el-radio-button>
            <el-radio-button value="IMAGE">图片识别</el-radio-button>
          </el-radio-group>
          <span class="mode-tip">{{ modeTip }}</span>
        </div>
      </el-form-item>

      <template v-if="form.mode === 'TEXT'">
        <el-form-item label="识别内容">
          <KeywordList v-model="form.keywords" :match-type="form.matchType" />
        </el-form-item>

        <el-form-item label="匹配方式">
          <el-select v-model="form.matchType" class="full">
            <el-option label="关键词（包含即命中）" value="KEYWORD" />
            <el-option label="正则表达式" value="REGEX" />
          </el-select>
        </el-form-item>

        <el-form-item label="大小写">
          <el-radio-group v-model="form.caseInsensitive">
            <el-radio :value="true">不区分大小写</el-radio>
            <el-radio :value="false">区分大小写</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="字位微调">
          <div class="adjust-box">
            <div class="adjust-row">
              <span class="adjust-label">左右偏移</span>
              <el-input-number v-model="form.offsetX" :min="-40" :max="40" :step="1" size="small" controls-position="right" class="num" />
              <span class="adjust-unit">px</span>
              <span class="adjust-label">上下偏移</span>
              <el-input-number v-model="form.offsetY" :min="-40" :max="40" :step="1" size="small" controls-position="right" class="num" />
              <span class="adjust-unit">px</span>
              <span class="adjust-label">横向系数</span>
              <el-input-number v-model="form.scaleX" :min="0.85" :max="1.15" :step="0.01" :precision="2" size="small" controls-position="right" class="num" />
            </div>
            <div class="slider-tip">只影响"只框词"的框：偏左就加左右偏移，偏高就加上下偏移（负数反向）；越靠行尾偏得越多再调系数（默认 0 / 0 / 1.00）</div>
          </div>
        </el-form-item>
      </template>

      <template v-else>
        <el-form-item label="模板图">
          <TemplateList v-model="form.templates" />
        </el-form-item>

        <el-form-item label="相似度">
          <div class="slider-box">
            <el-slider v-model="form.threshold" :min="0.6" :max="0.95" :step="0.01" show-input :show-input-controls="false" />
            <div class="slider-tip">越高越严：0.6 会标出勉强像的，0.95 只认几乎一模一样的</div>
          </div>
        </el-form-item>
      </template>

      <el-form-item label="触发热键">
        <HotkeyInput v-model="form.hotkey" :presets="presets" />
      </el-form-item>
    </el-form>

    <div class="current">
      <span class="current-label">当前生效</span>
      <span class="current-value">{{ savedText }}</span>
    </div>

    <footer class="foot">
      <span class="tip">{{ tip }}</span>
      <div class="actions">
        <el-button :disabled="saving || loading" @click="reload(false)">重新读取</el-button>
        <el-button type="primary" :loading="saving" :disabled="loading" @click="save">保存</el-button>
      </div>
    </footer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import KeywordList from './components/KeywordList.vue';
import TemplateList from './components/TemplateList.vue';
import HotkeyInput from './components/HotkeyInput.vue';

const MAX_ITEMS = 12;
const MAX_TEMPLATES = 6;

const online = ref(false);
const loading = ref(false);
const saving = ref(false);
const errorText = ref('');
const presets = ref([]);

const form = reactive({
  mode: 'TEXT',
  keywords: [{ text: 'N/A', enabled: true, scope: 'LINE' }],
  matchType: 'KEYWORD',
  caseInsensitive: true,
  hotkey: 'Control+1',
  threshold: 0.8,
  offsetX: 0,
  offsetY: 0,
  scaleX: 1,
  templates: [],
});

const saved = reactive({
  mode: 'TEXT',
  keywords: [{ text: 'N/A', enabled: true, scope: 'LINE' }],
  matchType: 'KEYWORD',
  caseInsensitive: true,
  hotkey: 'Control+1',
  threshold: 0.8,
  offsetX: 0,
  offsetY: 0,
  scaleX: 1,
  templates: [],
});

// 内部统一 Control+1，界面给人看的是 Ctrl+1
function toDisplay(accelerator) {
  return String(accelerator || '').replace(/^Control\+/, 'Ctrl+');
}

function toAccelerator(display) {
  return String(display || '').replace(/^Ctrl\+/, 'Control+');
}

function enabledWords(items) {
  return (items || []).filter((item) => item && item.enabled && item.text && item.text.trim()).map((item) => item.text.trim());
}

const savedText = computed(() => {
  const hotkeyText = toDisplay(saved.hotkey);
  if (saved.mode === 'IMAGE') {
    return `图片识别｜模板 ${saved.templates.length} 张｜阈值 ${Number(saved.threshold).toFixed(2)}｜${hotkeyText}`;
  }
  const words = enabledWords(saved.keywords);
  const wordPart = words.length ? `${words.join('、')}（${words.length} 项）` : '未启用任何项';
  const mode = saved.matchType === 'REGEX' ? '正则' : '关键词';
  const caseText = saved.caseInsensitive ? '不区分大小写' : '区分大小写';
  const ox = Number(saved.offsetX);
  const oy = Number(saved.offsetY);
  const adjust = (ox !== 0 || oy !== 0 || Math.abs(Number(saved.scaleX) - 1) > 0.001)
    ? `｜微调 ${ox > 0 ? '+' : ''}${ox}/${oy > 0 ? '+' : ''}${oy}px × ${Number(saved.scaleX).toFixed(2)}`
    : '';
  return `${wordPart}｜${mode}｜${caseText}${adjust}｜${hotkeyText}`;
});

const tip = computed(() => {
  if (saved.mode === 'IMAGE') {
    return saved.templates.length ? `图片识别：${saved.templates.length} 张模板，阈值 ${Number(saved.threshold).toFixed(2)}` : '图片模式还没选模板';
  }
  const words = enabledWords(saved.keywords);
  return words.length ? `正在识别 ${words.length} 项` : '尚未读取到配置';
});

const modeTip = computed(() => (form.mode === 'IMAGE'
  ? '框选后按模板找相似位置，不识别文字'
  : '框选后识别文字，按识别内容画框'));

/** 后端返回 keywords 就用它；只有旧字段时降级成一条。scope 只认 WORD/LINE，缺省整行。 */
function normalizeKeywords(data) {
  if (Array.isArray(data.keywords) && data.keywords.length) {
    return data.keywords.map((item) => ({
      text: item.text || '',
      enabled: !!item.enabled,
      scope: item.scope === 'WORD' ? 'WORD' : 'LINE',
    }));
  }
  if (data.keyword) {
    return [{ text: data.keyword, enabled: true, scope: 'LINE' }];
  }
  return [{ text: '', enabled: true, scope: 'LINE' }];
}

function normalizeTemplates(list) {
  return (Array.isArray(list) ? list : []).map((item, index) => ({
    name: item.name || `模板${index + 1}`,
    image: item.image || '',
    colorIndex: index,
    text: item.text || '',
  }));
}

function applySaved(data, templates) {
  saved.keywords = normalizeKeywords(data);
  saved.matchType = data.matchType || 'KEYWORD';
  saved.caseInsensitive = !!data.caseInsensitive;
  saved.hotkey = toAccelerator(data.hotkey || 'Control+1');
  saved.mode = data.mode === 'IMAGE' ? 'IMAGE' : 'TEXT';
  saved.threshold = typeof data.threshold === 'number' ? data.threshold : 0.8;
  saved.offsetX = typeof data.offsetX === 'number' ? data.offsetX : 0;
  saved.offsetY = typeof data.offsetY === 'number' ? data.offsetY : 0;
  saved.scaleX = typeof data.scaleX === 'number' ? data.scaleX : 1;
  saved.templates = normalizeTemplates(templates);

  form.keywords = saved.keywords.map((item) => ({ ...item }));
  form.matchType = saved.matchType;
  form.caseInsensitive = saved.caseInsensitive;
  form.hotkey = saved.hotkey;
  form.mode = saved.mode;
  form.threshold = saved.threshold;
  form.offsetX = saved.offsetX;
  form.offsetY = saved.offsetY;
  form.scaleX = saved.scaleX;
  form.templates = saved.templates.map((item) => ({ ...item }));
}

/** 模板只在主进程内存里（Q1-A），所以从 IPC 拿，不从后端配置拿。 */
async function loadTemplates() {
  try {
    const res = await window.wozaiSettings.templates();
    if (res && res.ok && Array.isArray(res.data)) {
      return res.data;
    }
  } catch {
    // 拿不到就按空处理
  }
  return [];
}

async function reload(verbose = true) {
  loading.value = true;
  let res = null;
  try {
    res = await window.wozaiSettings.getConfig();
  } catch (err) {
    res = { ok: false, message: err.message };
  }
  const templates = await loadTemplates();
  loading.value = false;

  if (!res || !res.ok) {
    online.value = false;
    errorText.value = (res && res.message) || '读取失败';
    if (verbose) {
      ElMessage.error(`读取失败：${errorText.value}`);
    }
    return false;
  }

  online.value = true;
  errorText.value = '';
  applySaved(res.data || {}, templates);
  return true;
}

/** 保存前的本地校验：文字模式查关键词，图片模式查模板。 */
function validate() {
  if (form.mode === 'IMAGE') {
    if (!form.templates.length) {
      return '图片模式至少要选一张模板图';
    }
    if (form.templates.length > MAX_TEMPLATES) {
      return `最多 ${MAX_TEMPLATES} 张模板`;
    }
    return '';
  }

  const items = form.keywords || [];
  if (!items.length) {
    return '至少要有一条识别内容';
  }
  if (items.length > MAX_ITEMS) {
    return `最多 ${MAX_ITEMS} 条识别内容`;
  }
  for (let i = 0; i < items.length; i++) {
    if (!items[i] || !items[i].text || !items[i].text.trim()) {
      return `第 ${i + 1} 条识别内容为空`;
    }
  }
  if (!enabledWords(items).length) {
    return '至少要勾选一项参与识别';
  }
  if (form.matchType === 'REGEX') {
    for (let i = 0; i < items.length; i++) {
      if (!items[i].enabled) {
        continue;
      }
      try {
        new RegExp(items[i].text.trim());
      } catch (err) {
        return `第 ${i + 1} 条正则不合法：${err.message}`;
      }
    }
  }
  return '';
}

async function save() {
  const problem = validate();
  if (problem) {
    ElMessage.warning(problem);
    return;
  }

  const keywords = (form.keywords || []).map((item) => ({
    text: item.text.trim(),
    enabled: !!item.enabled,
    scope: item.scope === 'WORD' ? 'WORD' : 'LINE',
  }));
  const firstEnabled = enabledWords(keywords)[0];

  if (!keywords.length) {
    ElMessage.warning('至少要有一条识别内容');
    return;
  }

  saving.value = true;
  let res = null;
  try {
    res = await window.wozaiSettings.saveConfig({
      keyword: firstEnabled,
      keywords,
      matchType: form.matchType,
      caseInsensitive: form.caseInsensitive,
      hotkeyAccelerator: form.hotkey,
      mode: form.mode,
      threshold: Number(form.threshold),
      offsetX: Number(form.offsetX),
      offsetY: Number(form.offsetY),
      scaleX: Number(form.scaleX),
      templates: form.mode === 'IMAGE' ? form.templates.map((item, index) => ({
        name: item.name,
        image: item.image,
        colorIndex: index,
      })) : [],
    });
  } catch (err) {
    res = { ok: false, message: err.message };
  }
  saving.value = false;

  if (res && res.ok) {
    online.value = true;
    const data = res.data || {};
    saved.keywords = Array.isArray(data.keywords) && data.keywords.length
      ? data.keywords.map((item) => ({
        text: item.text || '',
        enabled: !!item.enabled,
        scope: item.scope === 'WORD' ? 'WORD' : 'LINE',
      }))
      : keywords;
    saved.matchType = data.matchType || form.matchType;
    saved.caseInsensitive = data.caseInsensitive !== undefined ? !!data.caseInsensitive : form.caseInsensitive;
    saved.hotkey = form.hotkey;
    saved.mode = data.mode === 'IMAGE' ? 'IMAGE' : 'TEXT';
    saved.threshold = typeof data.threshold === 'number' ? data.threshold : Number(form.threshold);
    saved.offsetX = typeof data.offsetX === 'number' ? data.offsetX : Number(form.offsetX);
    saved.offsetY = typeof data.offsetY === 'number' ? data.offsetY : Number(form.offsetY);
    saved.scaleX = typeof data.scaleX === 'number' ? data.scaleX : Number(form.scaleX);
    saved.templates = form.templates.map((item) => ({ ...item }));

    if (saved.mode === 'IMAGE') {
      ElMessage.success(`已保存：图片识别｜模板 ${saved.templates.length} 张｜阈值 ${Number(saved.threshold).toFixed(2)}｜${toDisplay(form.hotkey)}`);
    } else {
      ElMessage.success(`已保存：${enabledWords(saved.keywords).join('、')}｜${toDisplay(form.hotkey)}`);
    }
    return;
  }

  errorText.value = (res && res.message) || '保存失败';
  ElMessage.error(errorText.value);
  await reload(false);
  if (!online.value && res && res.hotkeyApplied) {
    errorText.value = `${errorText.value}（热键已在本机生效，但没写进后端）`;
  }
}

onMounted(async () => {
  try {
    presets.value = await window.wozaiSettings.presets();
  } catch {
    presets.value = [];
  }
  await reload(true);
});
</script>

<style scoped>
.page {
  box-sizing: border-box;
  height: 100%;
  padding: 16px 18px 14px;
  display: flex;
  flex-direction: column;
  overflow-y: auto;
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 12px;
}

.title {
  font-size: 16px;
  font-weight: 600;
  letter-spacing: 0.2px;
}

.sub {
  margin-top: 4px;
  font-size: 12px;
  color: #8a9099;
}

.alert {
  margin-bottom: 12px;
}

.form {
  flex: 1;
}

.full {
  width: 100%;
}

.mode-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.mode-tip {
  font-size: 12px;
  color: #8a9099;
}

.slider-box {
  width: 100%;
}

.adjust-box {
  width: 100%;
}

.adjust-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.adjust-label {
  font-size: 12px;
  color: #4e5969;
}

.adjust-unit {
  font-size: 12px;
  color: #8a9099;
  margin-right: 4px;
}

.num {
  width: 108px;
}

.slider-tip {
  font-size: 12px;
  color: #8a9099;
  margin-top: -2px;
}

.current {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  margin-bottom: 12px;
  font-size: 12px;
  background: #f6f7f9;
  border-radius: 6px;
  color: #4e5969;
}

.current-label {
  flex: none;
  color: #8a9099;
}

.current-value {
  word-break: break-all;
}

.foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 12px;
  border-top: 1px solid #eef0f3;
  position: sticky;
  bottom: 0;
  background: #fff;
  margin-top: auto;
}

.tip {
  font-size: 12px;
  color: #8a9099;
  max-width: 300px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.actions {
  flex: none;
}
</style>
