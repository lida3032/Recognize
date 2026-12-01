/**
 * 命中配色：每个识别词固定一种颜色，设置页与覆盖层用同一套色板。
 * 顺序即"启用列表里的序号"，后端 colorIndex 直接取这里的下标。
 */
export const PALETTE = [
  '#ff4d4f',
  '#1677ff',
  '#52c41a',
  '#faad14',
  '#eb2f96',
  '#13c2c2',
  '#722ed1',
  '#fa8c16',
  '#2f54eb',
  '#a0d911',
  '#f5222d',
  '#8c8c8c',
];

export function colorFor(index) {
  if (!Number.isInteger(index) || index < 0) {
    return PALETTE[0];
  }
  return PALETTE[index % PALETTE.length];
}
