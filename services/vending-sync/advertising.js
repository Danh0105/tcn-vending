'use strict';

const defaults = () => ({ revision: 0, enabled: true, idleSeconds: 60,
  prompt: 'Chạm để chọn sản phẩm', videos: [] });
function fail(message, status = 400) { throw Object.assign(new Error(message), { status }); }
function config(value) {
  if (!value || typeof value.enabled !== 'boolean' || !Number.isInteger(value.idleSeconds) ||
      value.idleSeconds < 15 || value.idleSeconds > 600 || typeof value.prompt !== 'string' ||
      !value.prompt.trim() || value.prompt.trim().length > 80 || !Array.isArray(value.videos) || value.videos.length > 4) {
    fail('Cấu hình không hợp lệ: thời gian chờ 15–600 giây, tối đa 4 video.');
  }
  const videos = value.videos.map(v => {
    if (!v || typeof v.title !== 'string' || !v.title.trim() || v.title.length > 80 || typeof v.url !== 'string' || v.url.length > 2048) fail('Tên hoặc đường dẫn video không hợp lệ.');
    let url; try { url = new URL(v.url); } catch { fail('Đường dẫn video không hợp lệ.'); }
    if (url.protocol !== 'https:' || url.username || url.password || url.hash || !/\.mp4$/i.test(url.pathname)) fail('Dùng liên kết HTTPS trực tiếp tới tệp .mp4.');
    return { title: v.title.trim(), url: url.href };
  });
  if (new Set(videos.map(v => v.url)).size !== videos.length) fail('Danh sách có video trùng lặp.');
  return { enabled: value.enabled, idleSeconds: value.idleSeconds, prompt: value.prompt.trim(), videos };
}
function get(store, id) {
  if (!Object.hasOwn(store.data.devices, id)) fail('Không tìm thấy máy.', 404);
  const device = store.data.devices[id];
  return { config: device.advertising || defaults(), receipt: device.advertisingReceipt || null };
}
function save(store, id, input) {
  const current = get(store, id).config;
  if (input?.expectedRevision !== current.revision) fail('Cấu hình đã thay đổi. Tải lại trước khi lưu.', 409);
  const value = { ...config(input.config), revision: current.revision + 1, updatedAt: Date.now() };
  const next = structuredClone(store.data);
  next.devices[id].advertising = value;
  store.save(next);
  return get(store, id);
}
function receipt(value, now) {
  if (value == null) return null;
  if (!Number.isSafeInteger(value.revision) || value.revision < 0 ||
      !Number.isInteger(value.readyVideos) || value.readyVideos < 0 || value.readyVideos > 4 ||
      !['READY', 'DOWNLOADING', 'ERROR'].includes(value.status)) fail('Invalid advertising receipt');
  return { revision: value.revision, readyVideos: value.readyVideos, status: value.status, receivedAt: now };
}
module.exports = { defaults, config, get, save, receipt };
