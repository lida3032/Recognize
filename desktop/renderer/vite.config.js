import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

// base 必须是相对路径：产物由 Electron 用 file:// 加载，绝对路径会 404。
export default defineConfig({
  base: './',
  plugins: [vue()],
  build: {
    outDir: 'dist',
    emptyOutDir: true,
  },
});
