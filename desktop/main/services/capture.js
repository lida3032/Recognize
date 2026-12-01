const { desktopCapturer, screen } = require('electron');

/**
 * 业务层：抓主屏整屏。
 * 返回的 image 是物理像素图，bounds 是 DIP，两者比例即缩放系数。
 * E1 已定：只抓主屏，多屏不在本期。
 */
async function capturePrimary() {
  const display = screen.getPrimaryDisplay();
  const scale = display.scaleFactor;
  const width = Math.round(display.bounds.width * scale);
  const height = Math.round(display.bounds.height * scale);

  const sources = await desktopCapturer.getSources({
    types: ['screen'],
    thumbnailSize: { width, height },
  });
  if (!sources.length) {
    throw new Error('没有拿到屏幕源，无法截屏');
  }

  const matched = sources.find((s) => String(s.display_id) === String(display.id));
  const source = matched || sources[0];
  const image = source.thumbnail;
  const size = image.getSize();

  return {
    image,
    display,
    dataUrl: image.toDataURL(),
    pixelWidth: size.width,
    pixelHeight: size.height,
  };
}

module.exports = { capturePrimary };
