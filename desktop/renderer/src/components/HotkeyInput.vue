<template>
  <div class="hotkey">
    <!-- 只有明确的按钮点击才进入监听：窗口显示时不能因为任何偶然事件抢键盘 -->
    <el-input
      readonly
      :model-value="capturing ? '请按下组合键…' : display"
      :class="['key-input', { capturing }]"
    >
      <template #append>
        <el-button :type="capturing ? 'primary' : 'default'" @click.stop="startCapture">
          {{ capturing ? '等待按键' : '按下新组合' }}
        </el-button>
      </template>
    </el-input>

    <div class="presets">
      <span class="label">常用</span>
      <el-tag
        v-for="preset in presets"
        :key="preset"
        size="small"
        :effect="preset === modelValue ? 'dark' : 'plain'"
        class="tag"
        @click="$emit('update:modelValue', preset)"
      >
        {{ toDisplay(preset) }}
      </el-tag>
    </div>

    <div class="hint">{{ hint }}</div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue';

const props = defineProps({
  modelValue: { type: String, default: '' },
  presets: { type: Array, default: () => [] },
});
const emit = defineEmits(['update:modelValue']);

const capturing = ref(false);
const hint = ref('至少带一个修饰键（Ctrl / Alt / Shift），按 Esc 取消');

const display = computed(() => toDisplay(props.modelValue));

function toDisplay(accelerator) {
  return String(accelerator || '').replace(/^Control\+/, 'Ctrl+');
}

function startCapture() {
  if (capturing.value) {
    return;
  }
  capturing.value = true;
  hint.value = '正在监听，请直接按下新的组合键…（Esc 取消）';
  window.addEventListener('keydown', onKeydown, true);
}

function stopCapture() {
  capturing.value = false;
  hint.value = '至少带一个修饰键（Ctrl / Alt / Shift），按 Esc 取消';
  window.removeEventListener('keydown', onKeydown, true);
}

/** 把 KeyboardEvent 转成 Electron accelerator 的主键名，转不了返回 null。 */
function toKeyName(event) {
  const code = event.code;
  if (/^Key[A-Z]$/.test(code)) {
    return code.slice(3);
  }
  if (/^Digit[0-9]$/.test(code)) {
    return code.slice(5);
  }
  if (/^F([1-9]|1[0-9]|2[0-4])$/.test(code)) {
    return code;
  }
  const map = {
    Space: 'Space',
    Tab: 'Tab',
    Backspace: 'Backspace',
    Delete: 'Delete',
    Insert: 'Insert',
    Home: 'Home',
    End: 'End',
    PageUp: 'PageUp',
    PageDown: 'PageDown',
    ArrowUp: 'Up',
    ArrowDown: 'Down',
    ArrowLeft: 'Left',
    ArrowRight: 'Right',
    Enter: 'Return',
    Minus: '-',
    Equal: '=',
    BracketLeft: '[',
    BracketRight: ']',
    Backslash: '\\',
    Semicolon: ';',
    Quote: "'",
    Comma: ',',
    Period: '.',
    Slash: '/',
    Backquote: '`',
  };
  return map[code] || null;
}

function onKeydown(event) {
  if (!capturing.value) {
    return;
  }
  event.preventDefault();
  event.stopPropagation();

  if (event.key === 'Escape') {
    stopCapture();
    return;
  }

  const modifiers = [];
  if (event.ctrlKey) modifiers.push('Control');
  if (event.altKey) modifiers.push('Alt');
  if (event.shiftKey) modifiers.push('Shift');
  if (event.metaKey) modifiers.push('Meta');

  const key = toKeyName(event);
  if (!key) {
    // 只按了修饰键，继续等主键
    return;
  }
  if (!modifiers.length) {
    hint.value = '必须至少带一个修饰键（Ctrl / Alt / Shift）';
    return;
  }

  emit('update:modelValue', [...modifiers, key].join('+'));
  stopCapture();
}

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown, true);
});
</script>

<style scoped>
.hotkey {
  width: 100%;
}

.key-input {
  width: 100%;
}

.capturing :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px #409eff inset;
}

.presets {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.label {
  font-size: 12px;
  color: #8a9099;
}

.tag {
  cursor: pointer;
}

.hint {
  margin-top: 6px;
  font-size: 12px;
  color: #8a9099;
  line-height: 1.5;
}
</style>
