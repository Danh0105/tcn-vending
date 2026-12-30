import { useCallback, useEffect, useState } from 'react'
import { Alert, App, Button, Card, Col, Descriptions, Empty, Form, Input, Layout, Menu, Row, Select, Space, Spin, Statistic, Table, Tag, Typography } from 'antd'
import { DashboardOutlined, ShopOutlined, UnorderedListOutlined, SyncOutlined, LogoutOutlined, PlaySquareOutlined } from '@ant-design/icons'
import { boardLive, fresh, toVnd, type BoardDevice, type BoardSale, type BoardSlot } from '../lib/board-view'
import '../css/live.css'
import SlotSetup from './SlotSetup'
import CreditCards from './CreditCards'
import { LiveAdvertising } from '../components/machines/LiveAdvertising'

class ApiError extends Error { status: number; constructor(message: string, status: number) { super(message); this.status = status } }
async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch('/api/sync' + path, { ...options, credentials: 'same-origin', headers: { 'Content-Type': 'application/json', ...options.headers } })
  const data = await response.json().catch(() => ({ error: response.status === 413 ? 'Video vượt giới hạn tải lên của máy chủ.' : 'Máy chủ trả về phản hồi không hợp lệ.' }))
  if (!response.ok) throw new ApiError(data.error || 'Không kết nối được máy chủ.', response.status)
  return data as T
}
const money = (value: number | null) => value == null ? 'Chưa quy đổi' : value.toLocaleString('vi-VN') + ' ₫'
const time = (value: number | null | undefined) => value == null ? 'Chưa có' : new Date(value).toLocaleString('vi-VN')
const saleNames: Record<string, string> = { SOLD: 'Bo báo thành công', SELECTED: 'Đã chọn khay', DISPENSING: 'Đang giao hàng', REVIEW: 'Cần đối soát', FAILED: 'Bo báo thất bại', UNAVAILABLE: 'Khay không khả dụng' }
const statusNames: Record<string, string> = { LIVE: 'Đang nhận dữ liệu bo', WAITING: 'Chờ phản hồi bo', DISCONNECTED: 'Mất kết nối', STALE: 'Chưa có dữ liệu bo mới', CONFLICT: 'Thông tin bo không nhất quán' }

export default function LiveAdmin() {
  const { message } = App.useApp()
  const [authenticated, setAuthenticated] = useState<boolean | null>(null)
  const [devices, setDevices] = useState<BoardDevice[]>([])
  const [deviceId, setDeviceId] = useState('')
  const [page, setPage] = useState('overview')
  const [error, setError] = useState('')
  const [loginBusy, setLoginBusy] = useState(false)
  const [clock, setClock] = useState(Date.now())
  const [offset, setOffset] = useState(0)
  const refresh = useCallback(async () => {
    try {
      const result = await api<{ devices: BoardDevice[]; serverTime: number }>('/boards')
      setDevices(result.devices); setAuthenticated(true); setError(''); setOffset(result.serverTime - Date.now()); setClock(Date.now())
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) { setAuthenticated(false); setDevices([]) }
      else setError(e instanceof Error ? e.message : 'Mất kết nối máy chủ.')
    }
  }, [])
  useEffect(() => { void refresh() }, [refresh])
  useEffect(() => {
    if (!authenticated) return
    const poll = window.setInterval(() => void refresh(), 10000)
    const tick = window.setInterval(() => setClock(Date.now()), 1000)
    return () => { window.clearInterval(poll); window.clearInterval(tick) }
  }, [authenticated, refresh])
  const device = devices.find(d => d.id === deviceId) || devices[0]
  const board = device?.board
  const now = clock + offset
  const live = boardLive(device, now, error)
  const gatewayOnline = !!device?.gatewayOnline && fresh(device.lastSeen, now) && !error
  const status = device?.status === 'LIVE' && !live ? 'STALE' : device?.status || 'WAITING'
  async function login(values: { username: string; password: string }) {
    setLoginBusy(true); setError('')
    try { await api('/login', { method: 'POST', body: JSON.stringify(values) }); await refresh() }
    catch (e) { setError(e instanceof Error ? e.message : 'Đăng nhập thất bại.') }
    finally { setLoginBusy(false) }
  }
  if (authenticated === null && !error) return <div className="live-loading"><Spin size="large" /></div>
  if (!authenticated) return <div className="live-login"><Card title="KIDO · Quản lý máy bán hàng">
    <Typography.Paragraph type="secondary">Theo dõi giá khay, tồn kho và giao dịch từ bo mạch chính.</Typography.Paragraph>
    {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
    <Form layout="vertical" onFinish={login} initialValues={{ username: 'admin' }}>
      <Form.Item label="Tài khoản" name="username" rules={[{ required: true }]}><Input autoComplete="username" /></Form.Item>
      <Form.Item label="Mật khẩu" name="password" rules={[{ required: true }]}><Input.Password autoComplete="current-password" /></Form.Item>
      <Button type="primary" htmlType="submit" loading={loginBusy} block>Đăng nhập</Button>
    </Form>
  </Card></div>
  const stamp = (at: number | null, current: boolean) => <Space orientation="vertical" size={0}>
    <Typography.Text type="secondary">{time(at)}</Typography.Text>
    {at != null && !current && <Tag color="orange">Dữ liệu cũ</Tag>}
  </Space>
  const slots = <Card title="Thiết lập khay mạch" extra={<Tag color="blue">Nguồn: Bo mạch chính</Tag>}>
    <Typography.Paragraph type="secondary">Giá gốc theo đơn vị bo; số tiền đồng quy đổi theo hệ số đã cấu hình. Bảng này hiển thị dữ liệu máy đọc từ bo.</Typography.Paragraph>
    <Table<BoardSlot> rowKey="slot" dataSource={device?.slots || []} pagination={{ pageSize: 20, hideOnSinglePage: true }} scroll={{ x: 900 }} locale={{ emptyText: 'Chưa nhận được danh sách khay từ bo' }} columns={[
      { title: 'Khay', dataIndex: 'slot', width: 75 },
      { title: 'Giá bo', render: (_, p) => p.priceRaw == null ? 'Chưa đọc' : <Space orientation="vertical" size={0}><Typography.Text>{p.priceRaw} đơn vị</Typography.Text><Typography.Text type="secondary">{money(toVnd(p.priceRaw, board?.unitVnd || 0))}</Typography.Text></Space> },
      { title: 'Lần đọc giá', render: (_, p) => stamp(p.priceObservedAt, live && p.priceFresh && fresh(p.priceObservedAt, now)) },
      { title: 'Tồn bo báo', dataIndex: 'stock', render: (v: number | null) => v == null ? 'Chưa đọc' : v },
      { title: 'Trạng thái khay', dataIndex: 'work', render: (v: number | null) => v == null ? 'Chưa đọc' : v === 0 ? 'Bình thường' : `Mã bo: ${v}` },
      { title: 'Lần đọc tồn', render: (_, p) => stamp(p.inventoryObservedAt, live && p.inventoryFresh && fresh(p.inventoryObservedAt, now)) },
    ]} />
  </Card>
  const connection = <Card title="Kết nối bo mạch"><Descriptions column={{ xs: 1, sm: 2 }} items={[
    { key: 'source', label: 'Nguồn dữ liệu', children: 'Bo mạch chính · UART' },
    { key: 'board', label: 'Mã bo', children: board?.identity?.boardId || 'Chưa nhận diện' },
    { key: 'firmware', label: 'Firmware bo', children: board?.identity?.firmware || 'Chưa đọc' },
    { key: 'count', label: 'Số khay bo báo', children: board?.identity?.slotCount ?? 'Chưa đọc' },
    { key: 'balance', label: 'Số dư bo', children: board?.balance ? <Space orientation="vertical" size={0}><span>{board.balance.raw} đơn vị · {money(toVnd(board.balance.raw, board.unitVnd))}</span>{stamp(board.balance.observedAt, live && board.balance.fresh && fresh(board.balance.observedAt, now, 45000))}</Space> : 'Chưa đọc' },
    { key: 'unit', label: 'Hệ số quy đổi tại máy', children: board?.unitVnd ? `1 đơn vị bo = ${money(board.unitVnd)}` : 'Chưa cấu hình' },
    { key: 'rx', label: 'Phản hồi bo gần nhất', children: time(board?.lastRxAt) },
    { key: 'bridge', label: 'Cầu nối truyền dữ liệu', children: `${board?.model || 'INBOX310'} · ${gatewayOnline ? 'Đang kết nối' : 'Chưa kết nối'}` },
    { key: 'port', label: 'Cổng bo', children: board?.uart || 'Chưa có' },
    { key: 'app', label: 'Bản cầu nối', children: board?.appVersion || 'Chưa có' },
  ]} /></Card>
  return <Layout className="live-layout">
    <Layout.Sider breakpoint="lg" collapsedWidth="0" width={230}>
      <div className="live-brand">KIDO VENDING<small>Dữ liệu bo mạch chính</small></div>
      <Menu theme="dark" selectedKeys={[page]} onClick={({ key }) => setPage(key)} items={[
        { key: 'overview', icon: <DashboardOutlined />, label: 'Tổng quan' },
        { key: 'products', icon: <ShopOutlined />, label: 'Thiết lập khay' },
        { key: 'transactions', icon: <UnorderedListOutlined />, label: 'Giao dịch từ bo' },
        { key: 'sync', icon: <SyncOutlined />, label: 'Kết nối bo' },
        { key: 'advertising', icon: <PlaySquareOutlined />, label: 'Màn hình & quảng cáo' },
        { key: 'cards', icon: <UnorderedListOutlined />, label: 'Thẻ trả sau & thu nợ' },
      ]} />
    </Layout.Sider>
    <Layout>
      <Layout.Header className="live-header"><Space wrap><Typography.Text strong>Bo mạch chính</Typography.Text><Tag color={live ? 'green' : 'orange'}>{statusNames[status]}</Tag></Space>
        <Button icon={<LogoutOutlined />} onClick={async () => { try { await api('/logout', { method: 'POST', body: '{}' }); setAuthenticated(false); setDevices([]) } catch { message.error('Không đăng xuất được. Thử lại.') } }}>Đăng xuất</Button>
      </Layout.Header>
      <Layout.Content className="live-content">
        <div className="live-page-title"><div><Typography.Title level={2}>Quản lý máy bán hàng</Typography.Title>
          <Typography.Text type="secondary">{device?.lastSeen ? `Nhận dữ liệu: ${time(device.lastSeen)}` : 'Chờ dữ liệu đầu tiên từ bo mạch chính'}</Typography.Text></div>
          <Space wrap><Select aria-label="Chọn máy" value={device?.id} style={{ minWidth: 170 }} options={devices.map(d => ({ value: d.id, label: d.id }))} onChange={setDeviceId} />
            <Button icon={<SyncOutlined />} onClick={() => void refresh()}>Làm mới</Button></Space>
        </div>
        {error && <Alert type="error" title={error} showIcon />}
        {!live && <Alert type="warning" showIcon title={statusNames[status]} description={gatewayOnline ? 'Cầu nối đang gửi dữ liệu, nhưng chưa có phản hồi bo mới. Kiểm tra nguồn và dây kết nối bo tại máy.' : 'Cần cầu nối tại máy hoạt động để đọc bo và gửi dữ liệu lên web.'} />}
        {!!device?.totals?.review && <Alert type="error" showIcon title={`${device.totals.review} giao dịch cần đối soát tại máy`} />}
        {page === 'cards' ? <CreditCards api={api}/> : !device ? <Card><Empty description="Chưa nhận được dữ liệu bo mạch" /></Card> : <>
          {page === 'overview' && <>
            <Row gutter={[16, 16]}>
              <Col xs={24} sm={8}><Card><Statistic title="Giá trị bán tiền mặt bo báo thành công" value={device.totals?.revenueVnd ?? '—'} suffix={device.totals ? '₫' : undefined} /><Typography.Text type="secondary">Từ khi bật đồng bộ bo{device.totals?.unconverted ? ` · ${device.totals.unconverted} lượt chưa quy đổi` : ''}</Typography.Text></Card></Col>
              <Col xs={12} sm={8}><Card><Statistic title="Khay bo đã nhận diện" value={board?.identity?.slotCount ?? '—'} /><Typography.Text type="secondary">{device.slots.filter(p => live && p.priceFresh && fresh(p.priceObservedAt, now)).length} khay có giá mới</Typography.Text></Card></Col>
              <Col xs={12} sm={8}><Card><Statistic title="Giao dịch quan sát từ bo" value={device.totals?.observedTransactions ?? '—'} /><Typography.Text type="secondary">{device.totals?.sold ?? 0} lượt bo báo thành công</Typography.Text></Card></Col>
            </Row>{connection}{slots}
          </>}
          {page === 'products' && device && <><SlotSetup key={device.id} device={device} api={api}/>{slots}</>}
          {page === 'sync' && connection}
          {page === 'advertising' && <LiveAdvertising key={device.id} deviceId={device.id} api={api} />}
          {page === 'transactions' && <Card title="Giao dịch quan sát từ bo">
            <Typography.Paragraph type="secondary">Phản hồi bán tiền mặt/bàn phím khi cầu nối hoạt động, tối đa 1.000 dòng gần nhất. Không bao gồm giao dịch QR/căn tin và lịch sử trước khi bật đồng bộ bo.</Typography.Paragraph>
            <Table<BoardSale> rowKey="id" dataSource={device.transactions} scroll={{ x: 750 }} pagination={{ pageSize: 20 }} columns={[
              { title: 'Thời gian nhận tại máy', dataIndex: 'observedAt', render: time },
              { title: 'Khay', dataIndex: 'slot', render: (v: number) => v || 'Chưa rõ' },
              { title: 'Giá bo', dataIndex: 'priceRaw', render: (v: string | null) => v == null ? 'Chưa đọc' : `${v} đơn vị` },
              { title: 'Giá trị quy đổi', render: (_, s) => s.state === 'SOLD' ? money(s.amountVnd) : '—' },
              { title: 'Trạng thái', dataIndex: 'state', render: (v: string) => <Tag color={v === 'SOLD' ? 'green' : v === 'REVIEW' ? 'red' : 'default'}>{saleNames[v] || v}</Tag> },
              { title: 'Nguồn', render: () => <Tag color="blue">Bo mạch · UART</Tag> },
            ]} />
          </Card>}
        </>}
      </Layout.Content>
    </Layout>
  </Layout>
}
