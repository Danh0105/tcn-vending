package vn.tcn.diagnostic;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import tcn.protocol.Frame;
import tcn.protocol.MotorTestSession.MotorState;
import tcn.protocol.TcnMotorCommand;
import vn.tcn.diagnostic.core.DiagnosticController;
import vn.tcn.diagnostic.core.DiagnosticLogger;
import vn.tcn.diagnostic.core.SerialEvent;
import vn.tcn.diagnostic.transport.ConnectionState;
import vn.tcn.diagnostic.transport.HardwareQuery;

public final class DiagnosticActivity extends Activity implements DiagnosticApplication.Observer {
    private enum Page {
        DASHBOARD("Tổng quan"), MONITOR("Giám sát Serial"), MACHINE("Thông tin máy"),
        SLOTS("Thông tin khay"), SIMULATOR("Giả lập"), HARDWARE("Phần cứng"), MOTOR("Điều khiển Motor");

        final String label;
        Page(String label) { this.label = label; }
    }

    private static final int INK = 0xFF102838;
    private static final int MUTED = 0xFF405867;
    private static final int TEAL = 0xFF006C62;
    private static final int PALE = 0xFFE6F3F0;
    private static final int WHITE = 0xFFFFFFFF;
    private static final DiagnosticController.Scenario[] SCENARIOS = DiagnosticController.Scenario.values();
    private final Button[] nav = new Button[Page.values().length];
    private DiagnosticApplication app;
    private DiagnosticController.Snapshot snapshot;
    private LinearLayout body;
    private ScrollView scroll;
    private Page page = Page.DASHBOARD;
    private int scenarioIndex;
    private int slotIndex;
    private int motorSlot;
    private boolean legacy;
    private boolean showHex = true;
    private boolean exported;
    private float uiScale;
    private HardwareBench.Snapshot hardware = new HardwareBench.Snapshot();
    private final HardwareBench.Observer hardwareObserver = new HardwareBench.Observer() {
        @Override public void update(HardwareBench.Snapshot next) {
            hardware = next;
            if ((page == Page.HARDWARE || page == Page.MOTOR) && snapshot != null) render(true);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        uiScale = getResources().getDimension(R.dimen.ui_unit) / getResources().getDisplayMetrics().density;
        setContentView(R.layout.diagnostic);
        app = (DiagnosticApplication) getApplication();
        body = (LinearLayout) findViewById(R.id.page);
        scroll = (ScrollView) findViewById(R.id.page_scroll);
        exported = LogStore.trace(this).isFile();
        if (saved != null) {
            page = Page.values()[saved.getInt("page")];
            scenarioIndex = saved.getInt("scenario");
            slotIndex = saved.getInt("slot");
            motorSlot = saved.getInt("motorSlot");
            legacy = saved.getBoolean("legacy");
            showHex = saved.getBoolean("hex");
        }
        createNavigation();
        render(false);
    }

    @Override protected void onStart() {
        super.onStart();
        app.observe(this);
        app.hardware().observe(hardwareObserver);
    }

    @Override protected void onStop() {
        app.removeObserver(this);
        app.hardware().remove(hardwareObserver);
        if (!isChangingConfigurations()) app.hardware().disconnect("Activity stopped; cancel UART session");
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page", page.ordinal());
        state.putInt("scenario", scenarioIndex);
        state.putInt("slot", slotIndex);
        state.putInt("motorSlot", motorSlot);
        state.putBoolean("legacy", legacy);
        state.putBoolean("hex", showHex);
    }

    @Override public void onSnapshot(DiagnosticController.Snapshot value) {
        snapshot = value;
        render(true);
    }

    private void createNavigation() {
        for (final Page destination : Page.values()) {
            LinearLayout row = (LinearLayout) findViewById(destination.ordinal() < 3
                    ? R.id.nav_top : R.id.nav_bottom);
            Button tab = button(destination.label, new View.OnClickListener() {
                @Override public void onClick(View view) {
                    page = destination;
                    render(false);
                }
            });
            tab.setTextSize(13 * uiScale);
            tab.setMinimumHeight(dp(45));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            params.setMargins(dp(3), dp(3), dp(3), dp(3));
            row.addView(tab, params);
            nav[destination.ordinal()] = tab;
        }
    }

    private void render(boolean keepScroll) {
        int previous = keepScroll ? scroll.getScrollY() : 0;
        boolean hardwarePage = page == Page.HARDWARE || page == Page.MOTOR;
        boolean locked = hardware.connection == ConnectionState.HARDWARE_LOCKED;
        ((TextView) findViewById(R.id.mode_badge)).setText(hardwarePage
                ? (locked ? "PHẦN CỨNG · Đã khóa" : "PHẦN CỨNG · Bảo trì")
                : "GIẢ LẬP · " + (locked ? "Phần cứng đã khóa" : "Phần cứng đang bảo trì"));
        for (Page destination : Page.values()) {
            styleButton(nav[destination.ordinal()], destination == page);
        }
        body.removeAllViews();
        body.addView(text(page == Page.HARDWARE ? "Cấu hình phần cứng" : page.label, 23, INK, true));
        if (snapshot == null) {
            body.addView(text("Đang khởi tạo SDK Common Protocol…", 15, MUTED, false));
            return;
        }
        switch (page) {
            case DASHBOARD: dashboard(); break;
            case MONITOR: monitor(); break;
            case MACHINE: machine(); break;
            case SLOTS: slots(); break;
            case SIMULATOR: simulator(); break;
            case HARDWARE: hardware(); break;
            case MOTOR: motorControl(); break;
        }
        scroll.scrollTo(0, previous);
    }

    @SuppressWarnings("deprecation") // Long StatFs accessors were added in API 18.
    private void dashboard() {
        LinearLayout runtime = card("Thông tin chẩn đoán");
        value(runtime, "SDK giao thức", "TCN Common · Sẵn sàng");
        value(runtime, "Kênh truyền", snapshot.connection.name());
        value(runtime, "Chế độ phần cứng", hardware.connection == ConnectionState.HARDWARE_LOCKED
                ? "ĐÃ KHÓA · UART đóng" : hardware.connection.name());
        value(runtime, "Phiên GIẢ LẬP hiện tại", snapshot.state.name());
        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(memory);
        StatFs storage = new StatFs(Environment.getDataDirectory().getAbsolutePath());
        long blockSize = storage.getBlockSize() & 0xffffffffL;
        long available = blockSize * (storage.getAvailableBlocks() & 0xffffffffL);
        long total = blockSize * (storage.getBlockCount() & 0xffffffffL);
        LinearLayout device = card("Thiết bị");
        value(device, "Model", Build.MODEL);
        value(device, "Android", Build.VERSION.RELEASE + " · API " + Build.VERSION.SDK_INT);
        value(device, "CPU ABI", Build.CPU_ABI);
        value(device, "RAM", (memory.totalMem / (1024 * 1024)) + " MiB tổng");
        value(device, "Bộ nhớ /data", String.format(Locale.US, "%.2f GiB trống / %.2f GiB tổng",
                available / (1024.0 * 1024 * 1024), total / (1024.0 * 1024 * 1024)));
    }

    private void monitor() {
        LinearLayout controls = card("Nhật ký serial GIẢ LẬP");
        value(controls, "Hiển thị", (snapshot.paused ? "TẠM DỪNG" : "TRỰC TIẾP")
                + " · khung bị từ chối " + snapshot.rejectedFrames);
        LinearLayout row = row(controls);
        action(row, snapshot.paused ? "Tiếp tục" : "Tạm dừng", new DiagnosticApplication.Action() {
            @Override public void run(DiagnosticController model) { model.togglePause(); }
        });
        action(row, "Xóa", new DiagnosticApplication.Action() {
            @Override public void run(DiagnosticController model) { model.clearLog(); }
        });
        place(row, button(showHex ? "Ẩn HEX" : "Hiện HEX", new View.OnClickListener() {
            @Override public void onClick(View view) {
                showHex = !showHex;
                render(true);
            }
        }));
        LinearLayout exports = row(controls);
        place(exports, button("Xuất log", new View.OnClickListener() {
            @Override public void onClick(View view) {
                app.exportTrace(new DiagnosticApplication.ExportCallback() {
                    @Override public void onExportFinished(boolean saved) {
                        if (!isFinishing() && !isDestroyed()) {
                            exported = saved || exported;
                            Toast.makeText(DiagnosticActivity.this,
                                    saved ? "Đã xuất nhật ký GIẢ LẬP" : "Xuất thất bại", Toast.LENGTH_SHORT).show();
                            render(true);
                        }
                    }
                });
            }
        }));
        Button share = button("Chia sẻ bản xuất", new View.OnClickListener() {
            @Override public void onClick(View view) {
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("text/plain");
                intent.putExtra(Intent.EXTRA_STREAM, LogProvider.TRACE);
                intent.setClipData(ClipData.newRawUri("Nhật ký serial GIẢ LẬP", LogProvider.TRACE));
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(intent, "Chia sẻ nhật ký GIẢ LẬP"));
            }
        });
        share.setEnabled(exported);
        place(exports, share);
        LinearLayout trace = card("Sự kiện gần đây · ASCII / HEX");
        int size = snapshot.visibleEvents.size();
        String formatted = DiagnosticLogger.format(snapshot.visibleEvents.subList(Math.max(0, size - 30), size),
                showHex);
        TextView contents = text(formatted.isEmpty() ? "Không có sự kiện" : formatted, 12, INK, false);
        contents.setTypeface(Typeface.MONOSPACE);
        contents.setTextIsSelectable(true);
        trace.addView(contents);
    }

    private void machine() {
        LinearLayout info = card("Dữ liệu bo mạch · GIẢ LẬP");
        value(info, "Model bo mạch", "TCN161114 · hồ sơ GIẢ LẬP");
        value(info, "Firmware", snapshot.firmware);
        value(info, "Mã máy", snapshot.machineId);
        value(info, "Thời gian bo mạch", snapshot.boardTime);
        value(info, "Trạng thái máy", snapshot.state.name());
        value(info, "Kết nối", snapshot.connection.name());
        value(info, "Nhiệt độ · dữ liệu thô", snapshot.temperature);
        value(info, "Dữ liệu bo mạch thật", "Không có sẵn");
        action(info, "Làm mới dữ liệu GIẢ LẬP", new DiagnosticApplication.Action() {
            @Override public void run(DiagnosticController model) { model.refresh(); }
        });
    }

    private void slots() {
        for (DiagnosticController.Slot slot : snapshot.slots) {
            LinearLayout details = card("Khay " + slot.number + " · " + slot.product);
            value(details, "Giá", slot.price);
            value(details, "Tồn kho", slot.stock);
            value(details, "Trạng thái", slot.state);
        }
        LinearLayout fixtures = card("Thiết lập khay 11 GIẢ LẬP");
        action(fixtures, snapshot.motorFault ? "Xóa lỗi motor" : "Giả lập lỗi motor",
                new DiagnosticApplication.Action() {
                    @Override public void run(DiagnosticController model) {
                        model.setMotorFault(!model.snapshot().motorFault);
                    }
                });
        action(fixtures, snapshot.emptySlot ? "Khôi phục hàng" : "Giả lập hết hàng",
                new DiagnosticApplication.Action() {
                    @Override public void run(DiagnosticController model) {
                        model.setEmptySlot(!model.snapshot().emptySlot);
                    }
                });
    }

    private void simulator() {
        LinearLayout state = card("Phiên GIẢ LẬP");
        value(state, "Trạng thái", snapshot.state.name());
        value(state, "Số khung A đã gửi trong phiên này", Integer.toString(snapshot.vendFrames));
        state.addView(text(snapshot.message, 14, TEAL, true));
        LinearLayout controls = card("Tình huống");
        String[] labels = new String[SCENARIOS.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = SCENARIOS[i].label;
        }
        final Spinner scenarios = spinner(controls, "Tình huống phản hồi", labels, scenarioIndex);
        final Spinner slot = spinner(controls, "Khay", new String[]{"Khay 11", "Khay 12"}, slotIndex);
        final Spinner format = spinner(controls, "Định dạng chọn", new String[]{"Mới", "Cũ"}, legacy ? 1 : 0);
        selectListener(scenarios, slot, format);
        place(controls, button("Chọn khay GIẢ LẬP", new View.OnClickListener() {
            @Override public void onClick(View view) {
                final DiagnosticController.Scenario selected = SCENARIOS[scenarios.getSelectedItemPosition()];
                final int number = 11 + slot.getSelectedItemPosition();
                final boolean useLegacy = format.getSelectedItemPosition() == 1;
                app.submit(new DiagnosticApplication.Action() {
                    @Override public void run(DiagnosticController model) { model.select(selected, number, useLegacy); }
                });
            }
        }));
        action(controls, "Giả lập nhả hàng", new DiagnosticApplication.Action() {
            @Override public void run(DiagnosticController model) { model.vend(); }
        });
        place(controls, button("Phiên GIẢ LẬP mới", new View.OnClickListener() {
            @Override public void onClick(View view) {
                final boolean useLegacy = format.getSelectedItemPosition() == 1;
                app.submit(new DiagnosticApplication.Action() {
                    @Override public void run(DiagnosticController model) { model.newSession(useLegacy); }
                });
            }
        }));
    }

    private void hardware() {
        boolean closed = hardware.connection == ConnectionState.HARDWARE_LOCKED;
        LinearLayout state = card("Quyền sở hữu Serial và kết nối");
        value(state, "Kết nối", hardware.connection.name());
        value(state, "Bảo trì", hardware.detail);
        value(state, "Nhả hàng từ xa", "Đã tắt");
        if (closed) {
            Button locked = button("Chế độ phần cứng đã khóa", null);
            locked.setEnabled(false);
            place(state, locked);
            place(state, button("Mở trình kiểm tra UART", new View.OnClickListener() {
                @Override public void onClick(View view) { confirmInspection(); }
            }));
        } else {
            place(state, button("Ngắt kết nối phần cứng", new View.OnClickListener() {
                @Override public void onClick(View view) { app.hardware().disconnect(); }
            }));
        }

        LinearLayout uart = card("Trình kiểm tra cấu hình UART");
        value(uart, "Đường dẫn Serial", "/dev/ttymxc1");
        value(uart, "Đã xác nhận nguồn", "Đã cấu hình 38400 · 8 bit dữ liệu · không parity");
        value(uart, "Stop bit và flow control", "Xem lần đọc độc quyền gần nhất");
        value(uart, "Termios đã đo", hardware.config);
        value(uart, "Bộ đếm TX/RX", hardware.counters);
        LinearLayout commands = card("Chế độ chỉ truy vấn");
        hardwareQueryButton(commands, "Đọc khay · C", HardwareQuery.SLOTS);
        hardwareQueryButton(commands, "Đọc nhiệt độ · D", HardwareQuery.TEMPERATURE);

        LinearLayout decoded = card("Trình phân tích phản hồi · PHẦN CỨNG");
        value(decoded, "Firmware và mã máy", hardware.firmware.isEmpty() ? "KHÔNG RÕ" : hardware.firmware);
        value(decoded, "Nhiệt độ · dữ liệu thô", hardware.temperature.isEmpty() ? "KHÔNG RÕ" : hardware.temperature);
        decoded.addView(text(hardware.slots.isEmpty() ? "Khay · KHÔNG RÕ" : hardware.slots, 13, INK, false));

        LinearLayout raw = card("Giám sát khung thô · PHẦN CỨNG");
        String trace = hardware.trace;
        TextView rawText = text(trace.isEmpty() ? "Chưa có dữ liệu truy vấn phần cứng"
                : trace.substring(Math.max(0, trace.length() - 16000)), 12, INK, false);
        rawText.setTypeface(Typeface.MONOSPACE);
        rawText.setTextIsSelectable(true);
        raw.addView(rawText);
        card("Hướng dẫn khôi phục").addView(text(
                "Ngắt kết nối phần cứng. Chạy restore-original-app.ps1 sau khi máy chủ xác nhận Diagnostic đã giải phóng UART chính.",
                14, MUTED, false));
    }

    private void confirmInspection() {
        new AlertDialog.Builder(this).setTitle("Truy cập UART bảo trì")
                .setMessage("Xác nhận kỹ thuật viên đã phê duyệt phiên kiểm tra này và host guard đã review đang chạy.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Xác nhận kiểm tra", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { app.hardware().connect(); }
                }).show();
    }

    private void motorControl() {
        LinearLayout control = card("Chọn khay đã xác minh");
        final MotorInventory inventory = hardware.inventory;
        value(control, "Firmware bo mạch", inventory == null ? "KHÔNG RÕ" : inventory.firmware + " · minh chứng từ bo mạch stock");
        value(control, "Địa chỉ motor", "KHÔNG RÕ · Common gửi theo số khay logic");
        value(control, "UART", hardware.connection.name());
        if (hardware.connection == ConnectionState.HARDWARE_LOCKED) {
            place(control, button("Mở trình kiểm tra UART", new View.OnClickListener() {
                @Override public void onClick(View view) { confirmInspection(); }
            }));
        }
        final TextView preview = text("Chưa chọn khay", 13, INK, false);
        preview.setTypeface(Typeface.MONOSPACE);
        final Button test = button("Kiểm tra Motor", new View.OnClickListener() {
            @Override public void onClick(View view) { confirmMotor(motorSlot); }
        });
        test.setEnabled(false);
        if (inventory == null || inventory.slots.isEmpty()) {
            control.addView(text("Đang chờ dữ liệu khay đã xác thực checksum", 13, MUTED, false));
        } else {
            final List<Integer> slots = new ArrayList<Integer>(inventory.slots.keySet());
            List<String> labels = new ArrayList<String>();
            labels.add("Chọn một khay");
            for (int slot : slots) labels.add("Khay " + slot + " · trạng thái " + inventory.slots.get(slot));
            Spinner selector = new Spinner(this);
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            selector.setAdapter(adapter);
            selector.setSelection(slots.indexOf(motorSlot) + 1);
            selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    motorSlot = position == 0 ? 0 : slots.get(position - 1);
                    test.setEnabled(position > 0 && hardware.armedSlot == motorSlot
                            && inventory.slots.get(motorSlot) == 0 && hardware.motorState == MotorState.IDLE
                            && TcnMotorCommand.supportsTest(inventory.firmware));
                    if (position > 0) {
                        Frame frame = TcnMotorCommand.test(motorSlot);
                        preview.setText("Xem trước TX " + frame.wire + "\nHEX "
                                + new SerialEvent(0, SerialEvent.Kind.TX, null, frame.bytes()).hex
                                + "\nChecksum " + Frame.checksum(frame.payload));
                    } else {
                        preview.setText("Chưa chọn khay");
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> parent) { test.setEnabled(false); }
            });
            control.addView(selector);
        }
        control.addView(preview);
        place(control, test);
        place(control, button("Kiểm tra nhả hàng", new View.OnClickListener() {
            @Override public void onClick(View view) {
                new AlertDialog.Builder(DiagnosticActivity.this).setTitle("Kiểm tra nhả hàng")
                        .setMessage("Common có lệnh Kiểm tra Motor riêng. Lệnh nhả hàng bị tắt trong bản build bảo trì này.")
                        .setPositiveButton("OK", null).show();
            }
        }));

        LinearLayout status = card("Trạng thái Motor");
        value(status, "Trạng thái", hardware.motorState.name());
        value(status, "Xác nhận từ bo mạch", hardware.motorAcknowledged ? "RX 36/96" : "Đang chờ minh chứng");
        value(status, "Cảm biến rơi hàng", "KHÔNG RÕ");
        value(status, "Mã lỗi", hardware.motorFault == null ? "KHÔNG RÕ" : hardware.motorFault);
        if (hardware.motorState == MotorState.WAITING_RESULT && !hardware.motorObserved) {
            place(status, button("Đã quan sát thấy chuyển động", new View.OnClickListener() {
                @Override public void onClick(View view) { app.hardware().observeMotor(true); }
            }));
            place(status, button("Không thấy chuyển động", new View.OnClickListener() {
                @Override public void onClick(View view) { app.hardware().observeMotor(false); }
            }));
        }
        card("Lịch sử kiểm tra Motor").addView(text(hardware.motorHistory.isEmpty() ? "Chưa có lần kiểm tra motor nào" : hardware.motorHistory, 13, INK, false));
        String trace = hardware.trace;
        card("Giám sát Serial").addView(text(trace.isEmpty() ? "Chưa có dữ liệu UART" : trace.substring(Math.max(0, trace.length() - 8000)), 12, INK, false));
        LinearLayout close = card("Phiên bảo trì");
        place(close, button("Kết thúc phiên", new View.OnClickListener() {
            @Override public void onClick(View view) { app.hardware().disconnect(); }
        }));
        place(close, button("Khôi phục Stock", new View.OnClickListener() {
            @Override public void onClick(View view) {
                app.hardware().disconnect();
                new AlertDialog.Builder(DiagnosticActivity.this).setTitle("Khôi phục Stock")
                        .setMessage("Chạy restore-original-app.ps1 từ máy chủ để thu hồi lease, kiểm tra quyền sở hữu UART và khôi phục stock.")
                        .setPositiveButton("OK", null).show();
            }
        }));
    }

    private void confirmMotor(final int slot) {
        if (slot <= 0 || hardware.armedSlot != slot) return;
        new AlertDialog.Builder(this).setTitle("Chạy một lần kiểm tra motor · khay " + slot)
                .setMessage(TcnMotorCommand.test(slot).wire + "\nXác nhận khu vực an toàn và quan sát motor từ vị trí an toàn.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Chạy một lần", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { app.hardware().sendMotor(slot); }
                }).show();
    }

    private void hardwareQueryButton(LinearLayout card, String label, final HardwareQuery query) {
        Button action = button(label, new View.OnClickListener() {
            @Override public void onClick(View view) { app.hardware().send(query); }
        });
        action.setEnabled(hardware.queryReady && !hardware.busy);
        place(card, action);
    }

    private void selectListener(final Spinner scenarios, final Spinner slot, final Spinner format) {
        AdapterView.OnItemSelectedListener selections = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View selected, int index, long id) {
                if (parent == scenarios) {
                    scenarioIndex = index;
                } else if (parent == slot) {
                    slotIndex = index;
                } else if (parent == format) {
                    legacy = index == 1;
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
        scenarios.setOnItemSelectedListener(selections);
        slot.setOnItemSelectedListener(selections);
        format.setOnItemSelectedListener(selections);
    }

    private Spinner spinner(LinearLayout parent, String label, String[] entries, int selection) {
        parent.addView(text(label, 13, MUTED, true));
        Spinner spinner = new Spinner(this);
        spinner.setContentDescription(label);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, entries);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selection);
        parent.addView(spinner, new LinearLayout.LayoutParams(-1, dp(42)));
        return spinner;
    }

    private void action(LinearLayout parent, String label, final DiagnosticApplication.Action action) {
        place(parent, button(label, new View.OnClickListener() {
            @Override public void onClick(View view) { app.submit(action); }
        }));
    }

    private void place(LinearLayout target, Button button) {
        boolean horizontal = target.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(horizontal ? 0 : -1, -2);
        params.weight = horizontal ? 1 : 0;
        params.setMargins(horizontal ? dp(3) : 0, dp(5), horizontal ? dp(3) : 0, 0);
        target.addView(button, params);
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(row);
        return row;
    }

    private LinearLayout card(String name) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(WHITE, 0xFFD7E4EA));
        card.setPadding(dp(15), dp(12), dp(15), dp(14));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        body.addView(card, params);
        TextView title = text(name, 17, INK, true);
        title.setPadding(0, 0, 0, dp(7));
        card.addView(title);
        return card;
    }

    private void value(LinearLayout card, String label, String data) {
        LinearLayout item = row(card);
        item.setGravity(Gravity.TOP);
        item.setPadding(0, dp(5), 0, dp(5));
        item.addView(text(label, 13, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView display = text(data, 14, INK, true);
        display.setGravity(Gravity.RIGHT);
        item.addView(display, new LinearLayout.LayoutParams(0, -2, 1.35f));
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size * uiScale);
        text.setTextColor(color);
        if (bold) {
            text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return text;
    }

    private Button button(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(14 * uiScale);
        button.setMinHeight(dp(44));
        button.setMinimumHeight(dp(44));
        button.setPadding(dp(8), dp(4), dp(8), dp(4));
        button.setOnClickListener(listener);
        styleButton(button, false);
        return button;
    }

    private void styleButton(Button button, boolean selected) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, shape(0xFFE7EBEE, 0xFFD7E4EA));
        states.addState(new int[]{android.R.attr.state_pressed}, shape(0xFFBFE5DE, TEAL));
        states.addState(new int[]{}, shape(selected ? TEAL : PALE, selected ? TEAL : 0xFFC5DFDA));
        button.setBackground(states);
        button.setTextColor(selected ? WHITE : TEAL);
    }

    private GradientDrawable shape(int color, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setStroke(dp(1), stroke);
        shape.setCornerRadius(dp(9));
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * uiScale * getResources().getDisplayMetrics().density);
    }
}
