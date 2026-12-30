'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { pipeline } = require('node:stream/promises');
const { Transform } = require('node:stream');
const LIMIT = 80 * 1024 * 1024;
let uploads = 0;
function fail(message, status = 400) { throw Object.assign(new Error(message), { status }); }
async function upload(req, directory, origin) {
  if (uploads >= 2) fail('Đang tải video khác. Vui lòng thử lại.', 429);
  if (req.headers['content-type']?.split(';')[0] !== 'video/mp4') fail('Chỉ nhận video MP4.');
  const length = Number(req.headers['content-length']);
  if (!Number.isSafeInteger(length) || length < 12 || length > LIMIT) fail('Video phải có dung lượng từ 12 byte đến 80 MB.', 413);
  uploads++;
  const id = randomUUID() + '.mp4', file = path.join(directory, id), part = file + '.part';
  try {
    fs.mkdirSync(directory, { recursive: true, mode: 0o700 });
    let size = 0;
    await pipeline(req, new Transform({ transform(chunk, _, done) {
      size += chunk.length;
      done(size > LIMIT ? Object.assign(new Error('Video quá lớn.'), { status: 413 }) : null, chunk);
    } }), fs.createWriteStream(part, { flags: 'wx', mode: 0o600 }));
    const fd = fs.openSync(part, 'r'), header = Buffer.alloc(12);
    try { fs.readSync(fd, header, 0, 12, 0); } finally { fs.closeSync(fd); }
    if (size !== length || header.toString('ascii', 4, 8) !== 'ftyp') fail('Tệp không phải video MP4 hợp lệ.');
    fs.renameSync(part, file);
    return { url: origin + '/api/sync/media/' + id, bytes: size };
  } finally { uploads--; fs.rmSync(part, { force: true }); }
}
function serve(req, res, directory, name) {
  const file = path.join(directory, name);
  let size;
  try { size = fs.statSync(file).size; } catch (e) { if (e.code === 'ENOENT') fail('Không tìm thấy video.', 404); throw e; }
  const headers = { 'Content-Type': 'video/mp4', 'X-Content-Type-Options': 'nosniff', 'Accept-Ranges': 'bytes', 'Cache-Control': 'public, max-age=31536000, immutable' };
  let start = 0, end = size - 1, status = 200;
  if (req.headers.range) {
    const match = /^bytes=(\d*)-(\d*)$/.exec(req.headers.range);
    if (!match || !match[1] && !match[2]) { res.writeHead(416, { ...headers, 'Content-Range': `bytes */${size}` }); return res.end(); }
    start = match[1] ? Number(match[1]) : Math.max(0, size - Number(match[2]));
    end = match[1] && match[2] ? Math.min(Number(match[2]), size - 1) : size - 1;
    if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start > end || start >= size) { res.writeHead(416, { ...headers, 'Content-Range': `bytes */${size}` }); return res.end(); }
    status = 206; headers['Content-Range'] = `bytes ${start}-${end}/${size}`;
  }
  res.writeHead(status, { ...headers, 'Content-Length': end - start + 1 });
  if (req.method === 'HEAD') return res.end();
  const stream = fs.createReadStream(file, { start, end });
  stream.on('error', () => res.destroy()); res.on('close', () => stream.destroy()); stream.pipe(res);
}
module.exports = { upload, serve };
