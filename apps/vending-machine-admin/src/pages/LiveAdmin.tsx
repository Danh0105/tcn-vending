import { useCallback, useEffect, useState } from 'react'
import { Alert, App, Button, Card, Col, Descriptions, Empty, Form, Input, InputNumber, Layout, Menu, Modal, Row, Select, Space, Spin, Statistic, Switch, Table, Tag, Typography } from 'antd'
import { DashboardOutlined, ShopOutlined, UnorderedListOutlined, SyncOutlined, LogoutOutlined } from '@ant-design/icons'
import '../css/live.css'

type Product = { slot: number; name: string; price: number; stock: number; enabled: boolean }
type Sale = { id: string; ts: number; slot: number; productName: string; price: number; received: number; changeDue: number; source: string; status: string }
type Command = { id: string; product: Product; status: string; createdAt: number }
type Device = { id: string; lastSeen: number; online: boolean; commands: Command[]; snapshot: {
  model: string; appVersion: string; deviceTime: number; firmware: string | null; products: Product[]; transactions: Sale[];
  totalTransactions: number; confirmedRevenue: number; boardBalance: null | { amount: string; fresh: boolean };
  flags: { localOnly: boolean; cashMaintenance: boolean; unresolvedReview: boolean }
} }
class ApiError extends Error { status: number; constructor(message: string, status: number) { super(message); this.status = status } }
async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch('/api/sync' + path, { ...options, credentials: 'same-origin', headers: { 'Content-Type': 'application/json', ...options.headers } })
  const data = await response.json()
  if (!response.ok) throw new ApiError(data.error || 'Không kết nối được máy chủ.', response.status)
  return data as T
}
const money = (value: number) => value.toLocaleString('vi-VN') + ' ₫'
const time = (value: number) => new Date(value).toLocaleString('vi-VN')
const commandNames: Record<string, string> = { PENDING: 'Chờ máy xác nhận', APPLIED: 'Đã áp dụng', CONFLICT: 'Dữ liệu đã đổi trên máy', REJECTED: 'Máy từ chối', EXPIRED: 'Hết hạn' }
const saleNames: Record<string, string> = { DELIVERED: 'Đã giao', PAID: 'Đã thanh toán', REVIEW_REQUIRED: 'Cần đối soát', CANCELLED: 'Đã hủy' }

export default function LiveAdmin() {
  const { message } = App.useApp()
  const [authenticated, setAuthenticated] = useState<boolean | null>(null)
  const [devices, setDevices] = useState<Device[]>([])
  const [deviceId, setDeviceId] = useState('')
  const [page, setPage] = useState('overview')
  const [error, setError] = useState('')
  const [loginBusy, setLoginBusy] = useState(false)
  const [saving, setSaving] = useState(false)
  const [editing, setEditing] = useState<{ deviceId: string; product: Product } | null>(null)
  const [form] = Form.useForm<Product>()
  const [clock, setClock] = useState(Date.now())
  const refresh = useCallback(async () => {
    try {
      const result = await api<{ devices: Device[] }>('/devices')
      setDevices(result.devices); setAuthenticated(true); setError(''); setClock(Date.now())
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) { setAuthenticated(false); setDevices([]); setEditing(null) }
      else setError(e instanceof Error ? e.message : 'Mất kết nối máy chủ.')
    }
  }, [])
  useEffect(() => { void refresh() }, [refresh])
  useEffect(() => {
    if (!authenticated) return
    const timer = window.setInterval(() => { setClock(Date.now()); void refresh() }, 10000)
    return () => window.clearInterval(timer)
  }, [authenticated, refresh])
  const device = devices.find(d => d.id === deviceId) || devices[0]
  const online = !!device && device.online && clock - device.lastSeen < 60000 && !error
  const snapshot = device?.snapshot
  async function login(values: { username: string; password: string }) {
    setLoginBusy(true); setError('')
    try { await api('/login', { method: 'POST', body: JSON.stringify(values) }); await refresh() }
    catch (e) { setError(e instanceof Error ? e.message : 'Đăng nhập thất bại.') }
    finally { setLoginBusy(false) }
  }
  async function save(product: Product) {
    if (!editing) return
    setSaving(true)
    try {
      await api(`/devices/${editing.deviceId}/products`, { method: 'POST', body: JSON.stringify({ expected: editing.product, product: { ...product, slot: editing.product.slot } }) })
      setEditing(null); message.success('Đã gửi. Chờ INBOX310 xác nhận trước khi thay đổi có hiệu lực.'); await refresh()
    } catch (e) { message.error(e instanceof Error ? e.message : 'Không lưu được.') }
    finally { setSaving(false) }
  }
  if (authenticated === null && !error) return <div className="live-loading"><Spin size="large" /></div>
  if (!authenticated) return <div className="live-login"><Card title="KIDO · Quản lý máy bán hàng">
    <Typography.Paragraph type="secondary">Đăng nhập để xem và đồng bộ dữ liệu INBOX310.</Typography.Paragraph>
    {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
    <Form layout="vertical" onFinish={login} initialValues={{ username: 'admin' }}>
      <Form.Item label="Tài khoản" name="username" rules={[{ required: true }]}><Input autoComplete="username" /></Form.Item>
      <Form.Item label="Mật khẩu" name="password" rules={[{ required: true }]}><Input.Password autoComplete="current-password" /></Form.Item>
      <Button type="primary" htmlType="submit" loading={loginBusy} block>Đăng nhập</Button>
    </Form>
  </Card></div>
  const products = <Card title="Sản phẩm trên INBOX310" extra="Máy xác nhận rồi mới cập nhật">
    <Table<Product> rowKey="slot" dataSource={snapshot?.products || []} pagination={false} scroll={{ x: 650 }} columns={[
      { title: 'Khay', dataIndex: 'slot', width: 70 }, { title: 'Sản phẩm', dataIndex: 'name' },
      { title: 'Giá', dataIndex: 'price', render: money }, { title: 'Tồn kho', dataIndex: 'stock' },
      { title: 'Bán', dataIndex: 'enabled', render: v => <Tag color={v ? 'green' : 'default'}>{v ? 'Đang bán' : 'Tạm tắt'}</Tag> },
      { title: '', key: 'edit', render: (_, p) => {
        const pending = device?.commands.some(c => c.product.slot === p.slot && c.status === 'PENDING')
        return <Button disabled={!online || pending} onClick={() => { setEditing({ deviceId: device.id, product: { ...p } }); form.setFieldsValue(p) }}>{pending ? 'Chờ máy' : 'Chỉnh sửa'}</Button>
      } },
    ]} />
  </Card>
  return <Layout className="live-layout">
    <Layout.Sider breakpoint="lg" collapsedWidth="0" width={230}>
      <div className="live-brand">KIDO VENDING<small>Quản lý INBOX310</small></div>
      <Menu theme="dark" selectedKeys={[page]} onClick={({ key }) => setPage(key)} items={[
        { key: 'overview', icon: <DashboardOutlined />, label: 'Tổng quan' },
        { key: 'products', icon: <ShopOutlined />, label: 'Sản phẩm trên máy' },
        { key: 'transactions', icon: <UnorderedListOutlined />, label: 'Giao dịch' },
        { key: 'sync', icon: <SyncOutlined />, label: 'Lịch sử đồng bộ' },
      ]} />
    </Layout.Sider>
    <Layout>
      <Layout.Header className="live-header"><Space wrap><Typography.Text strong>Dữ liệu từ thiết bị</Typography.Text>
        {device && <Tag color={online ? 'green' : 'default'}>{online ? 'Trực tuyến' : 'Chưa có kết nối mới'}</Tag>}</Space>
        <Button icon={<LogoutOutlined />} onClick={async () => { try { await api('/logout', { method: 'POST', body: '{}' }); setAuthenticated(false); setDevices([]) } catch { message.error('Không đăng xuất được. Thử lại.') } }}>Đăng xuất</Button>
      </Layout.Header>
      <Layout.Content className="live-content">
        <div className="live-page-title"><div><Typography.Title level={2}>Quản lý máy bán hàng</Typography.Title>
          <Typography.Text type="secondary">{device ? `Lần đồng bộ gần nhất: ${time(device.lastSeen)}` : 'Chờ máy gửi dữ liệu đầu tiên'}</Typography.Text></div>
          <Space><Select aria-label="Chọn máy" value={device?.id} style={{ minWidth: 170 }} options={devices.map(d => ({ value: d.id, label: d.id }))} onChange={setDeviceId} />
            <Button icon={<SyncOutlined />} onClick={() => void refresh()}>Làm mới</Button></Space>
        </div>
        {error && <Alert type="error" title={error} showIcon />}
        {snapshot?.flags.cashMaintenance && <Alert type="warning" showIcon title="Nhận tiền mặt đang tạm khóa trên máy" description="Trạng thái được giữ từ INBOX310. Cần kiểm tra bo mạch tại máy trước khi mở lại." />}
        {snapshot?.flags.unresolvedReview && <Alert type="error" showIcon title="Có giao dịch cần đối soát tại máy" />}
        {!device ? <Card><Empty description="Chưa có dữ liệu thiết bị. Trang không sử dụng dữ liệu mẫu." /></Card> : <>
          {page === 'overview' && <>
            <Row gutter={[16, 16]}><Col xs={24} sm={8}><Card><Statistic title="Doanh thu đã xác nhận trên máy" value={snapshot?.confirmedRevenue} suffix="₫" /><Typography.Text type="secondary">Không bao gồm giao dịch MOCK</Typography.Text></Card></Col>
              <Col xs={12} sm={8}><Card><Statistic title="Sản phẩm đã cấu hình" value={snapshot?.products.length} /></Card></Col>
              <Col xs={12} sm={8}><Card><Statistic title="Giao dịch lưu trên máy" value={snapshot?.totalTransactions} /></Card></Col></Row>
            <Card title="Trạng thái thiết bị"><Descriptions column={{ xs: 1, sm: 2 }} items={[
              { key: 'model', label: 'Thiết bị', children: snapshot?.model }, { key: 'app', label: 'Ứng dụng', children: snapshot?.appVersion },
              { key: 'firmware', label: 'Firmware đã lưu', children: snapshot?.firmware || 'Chưa có dữ liệu' },
              { key: 'balance', label: 'Số dư bo báo', children: snapshot?.boardBalance ? `${snapshot.boardBalance.amount} đơn vị bo${snapshot.boardBalance.fresh ? '' : ' · Dữ liệu cũ'}` : 'Chưa có quan sát' },
              { key: 'clock', label: 'Giờ trên thiết bị', children: snapshot ? time(snapshot.deviceTime) : '' },
              { key: 'remote', label: 'Chế độ máy', children: snapshot?.flags.localOnly ? 'Bán tại máy' : 'Có cấu hình từ xa' },
            ]} /></Card>{products}
          </>}
          {page === 'products' && products}
          {page === 'transactions' && <Card title="Lịch sử giao dịch" extra="Tối đa 1.000 giao dịch gần nhất từ máy">
            <Table<Sale> rowKey="id" dataSource={snapshot?.transactions || []} scroll={{ x: 900 }} pagination={{ pageSize: 20 }} columns={[
              { title: 'Thời gian trên máy', dataIndex: 'ts', render: time }, { title: 'Khay', dataIndex: 'slot' },
              { title: 'Sản phẩm', dataIndex: 'productName' }, { title: 'Giá', dataIndex: 'price', render: money },
              { title: 'Đã nhận', dataIndex: 'received', render: money }, { title: 'Tiền thừa', dataIndex: 'changeDue', render: money },
              { title: 'Nguồn', dataIndex: 'source', render: v => <Tag color={v === 'MOCK' ? 'orange' : 'blue'}>{v === 'MOCK' ? 'MOCK · mô phỏng' : v}</Tag> },
              { title: 'Trạng thái', dataIndex: 'status', render: v => saleNames[v] || v },
            ]} />
          </Card>}
          {page === 'sync' && <Card title="Thay đổi gửi tới máy"><Table<Command> rowKey="id" dataSource={[...device.commands].reverse()} scroll={{ x: 600 }} columns={[
            { title: 'Thời gian gửi', dataIndex: 'createdAt', render: time }, { title: 'Khay', render: (_, c) => c.product.slot },
            { title: 'Sản phẩm', render: (_, c) => c.product.name }, { title: 'Trạng thái', dataIndex: 'status', render: v => <Tag color={v === 'APPLIED' ? 'green' : v === 'PENDING' ? 'blue' : 'orange'}>{commandNames[v] || v}</Tag> },
          ]} /></Card>}
        </>}
      </Layout.Content>
    </Layout>
    <Modal title={`Sửa sản phẩm · Khay ${editing?.product.slot || ''}`} open={!!editing} onCancel={() => !saving && setEditing(null)} onOk={() => form.submit()} confirmLoading={saving} okText="Gửi tới máy" cancelText="Hủy" destroyOnHidden>
      <Form form={form} layout="vertical" onFinish={save}>
        <Form.Item label="Tên sản phẩm" name="name" rules={[{ required: true, whitespace: true, max: 120 }]}><Input maxLength={120} /></Form.Item>
        <Form.Item label="Giá (đ)" name="price" rules={[{ required: true }]}><InputNumber min={1} max={100000000} precision={0} style={{ width: '100%' }} /></Form.Item>
        <Form.Item label="Tồn kho" name="stock" rules={[{ required: true }]}><InputNumber min={0} max={100000} precision={0} style={{ width: '100%' }} /></Form.Item>
        <Form.Item label="Cho phép bán" name="enabled" valuePropName="checked"><Switch /></Form.Item>
        <Typography.Paragraph type="secondary">Thay đổi được áp dụng khi máy rảnh. Nếu dữ liệu trên máy đã thay đổi, yêu cầu sẽ bị từ chối để giữ đúng tồn kho.</Typography.Paragraph>
      </Form>
    </Modal>
  </Layout>
}
