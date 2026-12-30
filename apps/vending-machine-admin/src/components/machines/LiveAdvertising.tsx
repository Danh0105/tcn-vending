import { useCallback, useEffect, useRef, useState } from 'react'
import { Alert, Button, Card, Form, Input, InputNumber, Space, Spin, Switch, Tag, Typography } from 'antd'
import { ArrowDownOutlined, ArrowUpOutlined, DeleteOutlined, PlayCircleOutlined, PlusOutlined } from '@ant-design/icons'

type AdConfig = { revision: number; enabled: boolean; idleSeconds: number; prompt: string; videos: { title: string; url: string }[] }
type AdResponse = { config: AdConfig; receipt: null | { revision: number; status: string; readyVideos: number; receivedAt: number } }
type Props = { deviceId: string; api: <T>(path: string, options?: RequestInit) => Promise<T> }
export function LiveAdvertising({ deviceId, api }: Props) {
  const [form] = Form.useForm<AdConfig>()
  const [saved, setSaved] = useState<AdResponse>()
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [uploading, setUploading] = useState(false)
  // A background poll must not change the revision attached to an unsaved draft.
  const draftRevision = useRef(0)
  const preview = useRef<HTMLIFrameElement>(null)
  const path = '/devices/' + encodeURIComponent(deviceId) + '/advertising'
  const load = useCallback(async (reset: boolean) => {
    try {
      const data = await api<AdResponse>(path)
      setSaved(data)
      if (reset) { draftRevision.current = data.config.revision; form.setFieldsValue(data.config); setError(''); setNotice('') }
    } catch (e) { setError(e instanceof Error ? e.message : 'Không tải được quảng cáo.') }
    finally { if (reset) setLoading(false) }
  }, [api, form, path])
  useEffect(() => {
    const initial = window.setTimeout(() => void load(true), 0)
    const timer = window.setInterval(() => void load(false), 15000)
    return () => { clearTimeout(initial); clearInterval(timer) }
  }, [load])
  const sendPreview = () => {
    const config = form.getFieldsValue(true) as AdConfig
    preview.current?.contentWindow?.postMessage({ type: 'kido-ad-preview', config: { ...config, enabled: true, videos: (config.videos || []).filter(v => /^https:\/\//.test(v?.url || '')) } }, location.origin)
  }
  if (loading) return <Card><Spin /></Card>
  return <div className="ad-admin-grid">
    <Card title="Màn hình quảng cáo" extra={<Tag color="green">KIDO · Xanh mint</Tag>}>
      <Typography.Paragraph type="secondary">Video phát theo thứ tự khi máy rảnh. Khách chạm màn hình để chọn sản phẩm.</Typography.Paragraph>
      {error && <Alert type="error" showIcon title={error} action={<Button onClick={() => void load(true)}>Tải lại</Button>} />}
      {notice && <Alert type="success" showIcon title={notice} />}
      {saved && <div className="ad-receipt"><Tag color={saved.receipt?.revision === saved.config.revision && saved.receipt?.status === 'READY' ? 'green' : 'orange'}>
        {saved.receipt?.revision !== saved.config.revision ? 'Chờ máy nhận cấu hình' : saved.receipt?.status === 'READY' ? 'Máy đã lưu cấu hình' : saved.receipt?.status === 'ERROR' ? 'Máy chưa tải đủ video' : 'Máy đang tải video'}
      </Tag><Typography.Text type="secondary">{saved.receipt ? `${saved.receipt.readyVideos} video đã tải · ${new Date(saved.receipt.receivedAt).toLocaleString('vi-VN')}` : 'Chưa có xác nhận từ máy'}</Typography.Text></div>}
      <Form form={form} layout="vertical" disabled={busy || uploading || !saved} onFinish={async values => {
        setBusy(true); setError(''); setNotice('')
        try {
          const data = await api<AdResponse>(path, { method: 'PUT', body: JSON.stringify({ expectedRevision: draftRevision.current, config: values }) })
          setSaved(data); draftRevision.current = data.config.revision; form.setFieldsValue(data.config)
          setNotice('Đã lưu. Cấu hình sẽ được gửi khi máy kết nối đồng bộ.')
        } catch (e) { setError(e instanceof Error ? e.message : 'Không lưu được cấu hình.') }
        finally { setBusy(false) }
      }}>
        <Form.Item name="revision" hidden><Input /></Form.Item>
        <Space size={30} wrap><Form.Item name="enabled" label="Quảng cáo khi máy rảnh" valuePropName="checked"><Switch /></Form.Item><Form.Item name="idleSeconds" label="Thời gian chờ (giây)" rules={[{ required: true, type: 'number', min: 15, max: 600 }]}><InputNumber min={15} max={600} /></Form.Item></Space>
        <Form.Item name="prompt" label="Lời nhắc trên màn hình" rules={[{ required: true, whitespace: true, max: 80 }]}><Input maxLength={80} /></Form.Item>
        <Form.List name="videos">{(fields, { add, remove, move }) => <>
          {fields.map((field, index) => <div className="ad-video-row" key={field.key}>
            <div className="ad-video-heading"><strong>Video {index + 1}</strong><Space><Button aria-label={'Đưa video ' + (index + 1) + ' lên'} icon={<ArrowUpOutlined />} disabled={busy || index === 0} onClick={() => move(index, index - 1)} /><Button aria-label={'Đưa video ' + (index + 1) + ' xuống'} icon={<ArrowDownOutlined />} disabled={busy || index === fields.length - 1} onClick={() => move(index, index + 1)} /><Button danger aria-label={'Xóa video ' + (index + 1)} icon={<DeleteOutlined />} onClick={() => remove(field.name)} /></Space></div>
            <Form.Item name={[field.name, 'title']} label="Tên video" rules={[{ required: true, whitespace: true, max: 80 }]}><Input placeholder="Ví dụ: Chào ngày mới cùng KIDO" maxLength={80} /></Form.Item>
            <Form.Item name={[field.name, 'url']} label="Liên kết video MP4" rules={[{ required: true }, { validator: (_, value: string) => { try { const url = new URL(value); if (url.protocol === 'https:' && !url.username && !url.password && !url.hash && /\.mp4$/i.test(url.pathname) && value.length <= 2048) return Promise.resolve() } catch { /* Form validation */ } return Promise.reject(new Error('Nhập liên kết HTTPS trực tiếp tới tệp .mp4.')) } }]}><Input placeholder="https://media.example.com/kido.mp4" inputMode="url" /></Form.Item>
          </div>)}
          <Button icon={<PlusOutlined />} onClick={() => add({ title: '', url: '' })} disabled={busy || fields.length >= 4}>Thêm video</Button>
        </>}</Form.List>
        <Typography.Paragraph type="secondary" style={{ marginTop: 16 }}>Tối đa 4 video, 80 MB/video. Dùng MP4 H.264, tối đa 720p cho máy INBOX310. Video phát không tiếng và được lưu tại máy. Khi chưa có video hoặc phát lỗi, máy hiển thị màn hình chào KIDO.</Typography.Paragraph>
        <Form.Item label="Hoặc tải video từ máy tính" extra="Video được tải lên máy chủ. Bấm Lưu và gửi đến máy để áp dụng danh sách.">
          <input type="file" accept="video/mp4,.mp4" aria-label="Tải video MP4" disabled={busy || uploading || !saved} onChange={async event => {
            const file = event.target.files?.[0]; event.target.value = ''
            if (!file) return
            const current = (form.getFieldValue('videos') || []) as AdConfig['videos']
            if (current.length >= 4) { setError('Tối đa 4 video. Gỡ một video trước khi tải thêm.'); return }
            if (!/\.mp4$/i.test(file.name) || file.size > 80 * 1024 * 1024 || file.size < 12) { setError('Chọn tệp MP4, tối đa 80 MB.'); return }
            setUploading(true); setError(''); setNotice('')
            try {
              const result = await api<{ url: string }>('/media', { method: 'POST', headers: { 'Content-Type': 'video/mp4' }, body: file })
              form.setFieldValue('videos', [...current, { title: file.name.replace(/\.mp4$/i, '').slice(0, 80), url: result.url }])
              setNotice('Đã tải video. Bấm Lưu và gửi đến máy để áp dụng.')
            } catch (e) { setError(e instanceof Error ? e.message : 'Không tải được video.') }
            finally { setUploading(false) }
          }} />{uploading && <Typography.Text type="secondary"> Đang tải video…</Typography.Text>}
        </Form.Item>
        <Space wrap><Button type="primary" htmlType="submit" loading={busy} disabled={uploading}>Lưu và gửi đến máy</Button><Button icon={<PlayCircleOutlined />} onClick={sendPreview}>Xem thử nội dung</Button><Button href="/kiosk/index.html?preview=1" target="_blank">Mở giao diện mua hàng ↗</Button></Space>
      </Form>
    </Card>
    <Card title="Xem trước màn hình" className="ad-preview-card"><iframe ref={preview} title="Xem trước quảng cáo KIDO" src="/kiosk/index.html?preview=1&screen=ad" onLoad={sendPreview} /><Typography.Paragraph type="secondary">Bản xem trước. Chạm vào màn hình để thử chọn sản phẩm.</Typography.Paragraph></Card>
  </div>
}
