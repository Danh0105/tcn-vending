import { useCallback, useEffect, useState } from "react";
import {
  App,
  Alert,
  Button,
  Card,
  Form,
  Input,
  InputNumber,
  Modal,
  Checkbox,
  Space,
  Tag,
} from "antd";
import { toVnd, type BoardDevice } from "../lib/board-view";

type Setting = { value: number; status: string };
type Row = {
  slot: number;
  revision: number;
  name: string;
  image: string;
  received: boolean;
  price: Setting;
  stock: Setting;
};
type Catalog = { count: number; rows: Row[] };
type Props = {
  device: BoardDevice;
  api: <T>(path: string, options?: RequestInit) => Promise<T>;
};
const labels: Record<string, string> = {
  WAITING: "Chờ bo",
  SENT: "Đã gửi lệnh",
  VERIFIED: "Đã xác nhận",
  REVIEW: "Cần kiểm tra",
  UNIT: "Kiểm tra hệ số giá",
  READBACK: "Chờ đọc lại",
  UNSUPPORTED: "Bo chưa hỗ trợ",
  MISMATCH: "Sai mã bo",
};
async function compress(file: File) {
  if (
    file.size > 10000000 ||
    !["image/png", "image/jpeg", "image/webp"].includes(file.type)
  )
    throw Error("Chọn ảnh PNG, JPEG hoặc WebP dưới 10 MB.");
  const img = new Image();
  img.src = URL.createObjectURL(file);
  try {
    await img.decode();
    const canvas = document.createElement("canvas");
    for (const side of [256, 192, 144, 112]) {
      canvas.width = canvas.height = side;
      const ctx = canvas.getContext("2d")!;
      ctx.fillStyle = "white";
      ctx.fillRect(0, 0, side, side);
      const scale = side / Math.max(img.width, img.height);
      const w = img.width * scale,
        h = img.height * scale;
      ctx.drawImage(img, (side - w) / 2, (side - h) / 2, w, h);
      for (const q of [0.9, 0.75, 0.55]) {
        const image = canvas.toDataURL("image/jpeg", q);
        if (image.length <= 12000) return image;
      }
    }
    throw Error("Ảnh quá lớn sau khi nén.");
  } finally {
    URL.revokeObjectURL(img.src);
  }
}
export default function SlotSetup({ device, api }: Props) {
  const path = "/devices/" + encodeURIComponent(device.id) + "/catalog";
  const { message } = App.useApp();
  const [data, setData] = useState<Catalog>();
  const [error, setError] = useState("");
  const [editing, setEditing] = useState<{ slot: number; revision: number }>();
  const [image, setImage] = useState("");
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm();
  const refresh = useCallback(async () => {
    try {
      setData(await api<Catalog>(path));
      setError("");
    } catch (e) {
      setError((e as Error).message);
    }
  }, [api, path]);
  useEffect(() => {
    const initial = setTimeout(refresh, 0);
    const timer = setInterval(refresh, 15000);
    return () => {
      clearTimeout(initial);
      clearInterval(timer);
    };
  }, [refresh]);
  function open(slot: number, row?: Row) {
    const actual = device.slots.find((x) => x.slot === slot);
    setEditing({ slot, revision: row?.revision ?? 0 });
    setImage(row?.image || "");
    form.resetFields();
    form.setFieldsValue({
      name: row?.name,
      price:
        row?.price.value ??
        toVnd(actual?.priceRaw ?? null, device.board?.unitVnd || 0),
      stock: row?.stock.value ?? actual?.stock,
    });
  }
  async function save(values: object) {
    setBusy(true);
    try {
      await api(path, {
        method: "PUT",
        body: JSON.stringify({ ...editing, ...values, image }),
      });
      setEditing(undefined);
      message.success("Đã lưu cấu hình khay.");
      await refresh();
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <Card
      title="Thiết lập sản phẩm theo khay"
      extra={<Button onClick={refresh}>Làm mới</Button>}
    >
      <p>
        Chọn khay để sửa. Tên và ảnh được lưu trên máy bán hàng. Giá và số lượng
        sẽ được ghi một lần khi bo kết nối và máy rảnh. Xem tồn kho thực tế ở
        bảng bên dưới.
      </p>
      {error && <Alert type="error" title={error} />}
      <div
        style={{
          display: "grid",
          gridTemplateColumns: "repeat(auto-fill,minmax(174px,1fr))",
          gap: 12,
        }}
      >
        {Array.from({ length: data?.count ?? 0 }, (_, i) => {
          const slot = i + 1,
            row = data?.rows.find((r) => r.slot === slot);
          return (
            <button
              key={slot}
              type="button"
              onClick={() => open(slot, row)}
              style={{
                cursor: "pointer",
                textAlign: "left",
                border: "1px solid #c9e4dc",
                borderRadius: 14,
                padding: 14,
                background: row ? "#f0fdf8" : "white",
                color: "#12493e",
                lineHeight: 1.65,
                overflowWrap: "anywhere",
              }}
            >
              {row?.image && (
                <img
                  width={56}
                  style={{ float: "right", borderRadius: 10 }}
                  src={row.image}
                  alt=""
                />
              )}
              <b>Khay {String(slot).padStart(2, "0")}</b>
              {row ? (
                <>
                  <div>{row.name}</div>
                  <div>
                    {row.price.value.toLocaleString("vi-VN")} ₫ · SL{" "}
                    {row.stock.value}
                  </div>
                  <Tag color={row.received ? "green" : "gold"}>
                    {row.received ? "Máy đã nhận" : "Chờ máy nhận"}
                  </Tag>
                  <div>Giá · {labels[row.price.status]}</div>
                  <div>SL · {labels[row.stock.status]}</div>
                </>
              ) : (
                <div style={{ color: "#55786f" }}>＋ Thêm sản phẩm</div>
              )}
            </button>
          );
        })}
      </div>
      <Modal
        forceRender
        open={!!editing}
        title={"Thiết lập khay " + editing?.slot}
        onCancel={() => !busy && setEditing(undefined)}
        onOk={() => form.submit()}
        okText="Lưu cấu hình"
        cancelText="Hủy"
        confirmLoading={busy}
      >
        <Form form={form} layout="vertical" onFinish={save} disabled={busy}>
          <Form.Item
            label="Tên sản phẩm"
            name="name"
            rules={[
              {
                required: true,
                whitespace: true,
                message: "Nhập tên sản phẩm",
              },
            ]}
          >
            <Input maxLength={64} />
          </Form.Item>
          <Form.Item label="Ảnh sản phẩm">
            <Space wrap>
              {image && <img width={84} src={image} alt="Xem trước" />}
              <input
                disabled={busy}
                type="file"
                accept="image/jpeg,image/png,image/webp"
                onChange={async (e) => {
                  const file = e.target.files?.[0];
                  e.target.value = "";
                  if (!file) return;
                  setBusy(true);
                  try {
                    setImage(await compress(file));
                  } catch (err) {
                    message.error((err as Error).message);
                  } finally {
                    setBusy(false);
                  }
                }}
              />
              {image && <Button onClick={() => setImage("")}>Bỏ ảnh</Button>}
            </Space>
          </Form.Item>
          <Form.Item
            label="Giá bán (₫)"
            name="price"
            rules={[{ required: true, message: "Nhập giá bán" }]}
          >
            <InputNumber
              style={{ width: "100%" }}
              min={1}
              max={100000000}
              precision={0}
            />
          </Form.Item>
          <Form.Item
            label="Số lượng đặt cho khay"
            name="stock"
            rules={[{ required: true, message: "Nhập số lượng" }]}
          >
            <InputNumber
              style={{ width: "100%" }}
              min={0}
              max={999}
              precision={0}
            />
          </Form.Item>
          {!!editing?.revision && (
            <>
              <p>
                Chỉ chọn khi cần ghi lại cùng giá trị đã lưu. Đặt lại số lượng
                sẽ thay thế tồn kho hiện tại.
              </p>
              <Form.Item name="resetStock" valuePropName="checked">
                <Checkbox>Đặt lại số lượng sau khi nạp hàng</Checkbox>
              </Form.Item>
              <Form.Item name="resetPrice" valuePropName="checked">
                <Checkbox>Ghi lại giá đã lưu</Checkbox>
              </Form.Item>
            </>
          )}
        </Form>
      </Modal>
    </Card>
  );
}
