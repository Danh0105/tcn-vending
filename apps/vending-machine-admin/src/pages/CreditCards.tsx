import { useState, useEffect } from "react";
import {
  Alert,
  Button,
  Card,
  Form,
  Input,
  InputNumber,
  Popconfirm,
  Space,
  Table,
  Tag,
} from "antd";

type Account = {
  id: string;
  suffix: string;
  name: string;
  active: boolean;
  revision: number;
  debt: number;
  limit: number;
};
type Entry = {
  id: string;
  card: string;
  at: number;
  machine?: string;
  slot?: number;
  amount: number;
  state: string;
};
type Book = { cards: Account[]; entries: Entry[] };
const money = (n: number) => n.toLocaleString("vi-VN") + " đ";
const labels: Record<string, string> = {
  RESERVED: "Đang giữ",
  REVIEW: "Cần đối soát",
  DELIVERED: "Đã ghi nợ",
  COLLECTED: "Đã thu",
  VOID: "Đã gỡ giữ",
  CANCELLED: "Đã hủy",
};
const held = (e: Entry) => ["REVIEW", "RESERVED"].includes(e.state);

function ChangeAmount({
  card,
  collect,
  submit,
}: {
  card: Account;
  collect: boolean;
  submit: (args: object) => void;
}) {
  const [value, setValue] = useState<number | null>(null);
  const label = collect ? "Thu nợ" : "Đổi hạn mức";
  return (
    <Space.Compact>
      <InputNumber
        aria-label={label + " " + card.name}
        value={value}
        placeholder="Số tiền (đ)"
        min={1}
        precision={0}
        max={collect ? card.debt : 1000000000}
        onChange={setValue}
        style={{ width: 125 }}
      />
      <Popconfirm
        title={label + " · " + card.name + " · " + money(value || 0)}
        description={
          collect
            ? "Chỉ xác nhận khi đã nhận tiền."
            : "Áp dụng cho các lần mua tiếp theo."
        }
        onConfirm={() =>
          submit({
            action: collect ? "collect" : "limit",
            id: card.id,
            revision: card.revision,
            [collect ? "amount" : "limit"]: value,
          })
        }
      >
        <Button disabled={!value || (collect && value > card.debt)}>
          {label}
        </Button>
      </Popconfirm>
    </Space.Compact>
  );
}

export default function CreditCards({
  api,
}: {
  api: <T>(path: string, options?: RequestInit) => Promise<T>;
}) {
  const [book, setBook] = useState<Book>({ cards: [], entries: [] });
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);
  const [selected, select] = useState("");
  const [form] = Form.useForm();
  const current = book.cards.find((c) => c.id === selected);
  useEffect(() => {
    let active = true;
    const refresh = () =>
      api<Book>("/cards")
        .then((data) => {
          if (active) setBook(data);
        })
        .catch((e) => {
          if (active) setError(e.message);
        });
    void refresh();
    const timer = setInterval(refresh, 10000);
    return () => {
      active = false;
      clearInterval(timer);
    };
  }, [api]);
  async function submit(input: object) {
    if (saving) return;
    setSaving(true);
    setError("");
    try {
      const data = await api<Book>("/cards", {
        method: "POST",
        body: JSON.stringify(input),
      });
      setBook(data);
      if ("code" in input) {
        form.resetFields();
        select(data.cards[data.cards.length - 1].id);
      }
    } catch (e) {
      setError(
        e instanceof Error
          ? e.message
          : "Không lưu được. Kiểm tra lịch sử trước khi thử lại.",
      );
    } finally {
      setSaving(false);
    }
  }
  return (
    <>
      {error && (
        <Alert
          type="error"
          title={error}
          closable
          onClose={() => setError("")}
        />
      )}
      <Card title="Đăng ký thẻ trả sau">
        <p>
          Quẹt thẻ nội bộ vào ô mã hoặc nhập mã giữ nguyên số 0 đầu. Chỉ dùng mã
          định danh nội bộ. Hạn mức áp dụng trên tất cả máy.
        </p>
        <Form
          layout="inline"
          form={form}
          disabled={saving}
          onFinish={(values) => submit({ ...values, action: "create" })}
        >
          <Form.Item
            label="Mã thẻ"
            name="code"
            rules={[
              {
                required: true,
                pattern: /^[0-9a-z]{4,32}$/i,
                message: "Nhập 4–32 chữ hoặc số",
              },
            ]}
          >
            <Input
              autoComplete="off"
              onPressEnter={(e) => {
                e.preventDefault();
                form.getFieldInstance("name")?.focus();
              }}
            />
          </Form.Item>
          <Form.Item
            label="Chủ thẻ"
            name="name"
            rules={[{ required: true, whitespace: true }]}
          >
            <Input maxLength={80} />
          </Form.Item>
          <Form.Item
            label="Hạn mức (đ)"
            name="limit"
            rules={[{ required: true }]}
          >
            <InputNumber
              min={1}
              max={1000000000}
              precision={0}
              style={{ width: 140 }}
            />
          </Form.Item>
          <Button htmlType="submit" type="primary">
            Đăng ký
          </Button>
        </Form>
      </Card>
      <Card
        title={
          "Dư nợ toàn hệ thống · " +
          money(book.cards.reduce((sum, c) => sum + c.debt, 0))
        }
      >
        <Table<Account>
          loading={saving}
          rowKey="id"
          dataSource={book.cards}
          scroll={{ x: 1000 }}
          columns={[
            {
              title: "Chủ thẻ",
              render: (_, c) => (
                <Button type="link" onClick={() => select(c.id)}>
                  {c.name} · •••{c.suffix}
                </Button>
              ),
            },
            { title: "Hạn mức", dataIndex: "limit", render: money },
            { title: "Dư nợ", dataIndex: "debt", render: money },
            {
              title: "Đang giữ",
              render: (_, c) =>
                money(
                  book.entries.find((e) => e.card === c.id && held(e))
                    ?.amount || 0,
                ),
            },
            {
              title: "Trạng thái",
              render: (_, c) => (
                <Tag color={c.active ? "green" : "red"}>
                  {c.active ? "Hoạt động" : "Đã khóa"}
                </Tag>
              ),
            },
            {
              title: "Quản lý",
              render: (_, c) => (
                <Space wrap key={c.id + c.revision}>
                  <ChangeAmount card={c} collect submit={submit} />
                  <ChangeAmount card={c} collect={false} submit={submit} />
                  <Popconfirm
                    title={(c.active ? "Khóa " : "Mở khóa ") + c.name + "?"}
                    onConfirm={() =>
                      submit({
                        action: "toggle",
                        id: c.id,
                        revision: c.revision,
                      })
                    }
                  >
                    <Button>{c.active ? "Khóa" : "Mở khóa"}</Button>
                  </Popconfirm>
                </Space>
              ),
            },
          ]}
        />
      </Card>
      <Card
        title={"Lịch sử · " + (current?.name || "Tất cả thẻ")}
        extra={<Button onClick={() => select("")}>Tất cả thẻ</Button>}
      >
        <Table<Entry>
          rowKey="id"
          dataSource={book.entries.filter(
            (e) => !current || e.card === current.id,
          )}
          scroll={{ x: 900 }}
          columns={[
            {
              title: "Thời gian",
              render: (_, e) => new Date(e.at).toLocaleString("vi-VN"),
            },
            {
              title: "Chủ thẻ",
              render: (_, e) => book.cards.find((c) => c.id === e.card)?.name,
            },
            {
              title: "Máy / khay",
              render: (_, e) =>
                e.machine ? e.machine + " / " + e.slot : "Admin",
            },
            { title: "Số tiền", dataIndex: "amount", render: money },
            {
              title: "Kết quả",
              render: (_, e) => (
                <Tag color={held(e) ? "orange" : "default"}>
                  {labels[e.state]}
                </Tag>
              ),
            },
            { title: "Mã giao dịch", dataIndex: "id" },
            {
              title: "Đối soát",
              render: (_, e) =>
                held(e) && (
                  <Popconfirm
                    title="Đã kiểm tra và xác nhận máy không giao hàng?"
                    description="Gỡ giữ sau ít nhất 3 phút. Không ghi nợ thẻ."
                    onConfirm={() =>
                      submit({
                        action: "release",
                        entry: e.id,
                        id: e.card,
                        revision: book.cards.find((c) => c.id === e.card)
                          ?.revision,
                      })
                    }
                  >
                    <Button>Gỡ giữ</Button>
                  </Popconfirm>
                ),
            },
          ]}
        />
      </Card>
    </>
  );
}
