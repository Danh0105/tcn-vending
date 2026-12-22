package vn.tcn.vending;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import tcn.protocol.CashAcceptanceSession;
import tcn.protocol.CashPaymentAdapter;
import tcn.protocol.CommonCashResponse;
import tcn.protocol.RealCashPaymentAdapter;
import tcn.protocol.VendSession;
import vn.tcn.cash.local.CashTransaction;
import vn.tcn.cash.local.Product;

public final class VendingActivity extends Activity implements RemoteVendPoller.SlotVendor {
    // CBA9 is connected via the TCN mainboard (MDB). Android uses Common only.
    private static final boolean CASH_PAYMENTS_SUSPENDED = false;
    private boolean switchingToQr;
    private boolean readingIdle;
    private boolean inputsVerified;
    private boolean paymentBoardReady() {
        RealCashPaymentAdapter.Snapshot credit = realCash.snapshot();
        return inputsVerified && credit.balanceFresh && credit.balance.signum() == 0 && !credit.balanceConflict;
    }
    private long nextBalanceRead;
    private boolean qrEnabled;
    private int autoArmSlot;

    static String adminBalance() {
        VendingActivity host = boardHost == null ? null : boardHost.get();
        return host == null ? "Số dư bo · Chưa nhận" : host.boardBalanceText(host.realCash.snapshot());
    }

    private void readBalanceIfIdle() {
        if (controller == null || readingIdle || selectedSlot != 0 || isBusy() || activeTransactionId != null
                || qrOrderId != null || android.os.SystemClock.elapsedRealtime() < nextBalanceRead
                || getSharedPreferences("p98",0).getBoolean("pending",false)) return;
        readingIdle = true;
        controller.readIdleBalance(new VendController.IdleResult() {
            @Override public void finished(boolean zeroAndOff) {
                if (destroyed) return;
                inputsVerified = zeroAndOff;
                readingIdle = false;
                nextBalanceRead = android.os.SystemClock.elapsedRealtime() + 15000;
            }
        });

    }
    private long liveChangeDue;
    private long liveLimit;
    private static final int INK = 0xFF162936;
    private static final int MUTED = 0xFF526977;
    private static final int TEAL = 0xFF087E72;
    private static final int PALE = 0xFFD9F2EC;
    private static final int KIDO_BLUE = 0xFF1755E7;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int OUT_BORDER = 0xFFD8E3E8;

    private LinearLayout page;
    private TextView statusBadge;
    private final Runnable balanceRefresh = new Runnable() {
        @Override public void run() {
            if (destroyed || !foreground) return;
            readBalanceIfIdle();
            ((TextView) findViewById(R.id.cash_observation)).setVisibility(View.VISIBLE);
            ((TextView) findViewById(R.id.cash_observation)).setText(boardBalanceText(realCash.snapshot()));
            main.postDelayed(this, 1000);
        }
    };
    private Button checkout;
    private boolean canteenSelected;
    private CanteenWebPanel canteenWeb;
    private ManagementSync managementSync;
    private SlotInventory inventory;
    private ShelfLayout shelf;
    private String encodedShelf;
    private View selectedTile;
    private int selectedSlot;
    private boolean destroyed;
    private float density;
    private final Handler main = new Handler();
    private VendController controller;
    private volatile boolean vending;
    private volatile boolean inventoryReading;
    private RemoteVendPoller remotePoller;
    private final RealCashPaymentAdapter realCash = new RealCashPaymentAdapter();
    private ProductCatalogClient.Flags flags = new ProductCatalogClient.Flags(true, false, true, false, false);
    private LinearLayout paymentPanel;
    private Map<Integer, Product> catalog = new HashMap<Integer, Product>();
    private final Map<Integer, Bitmap> imageCache = new HashMap<Integer, Bitmap>();
    private long mockReceived;
    private boolean overpaidBlocked;
    private volatile CashAcceptanceSession liveSession;
    private boolean liveReady;
    private boolean checkingCash;
    private String liveNotice;
    private boolean disableUnconfirmed;
    // Verified default: a real 10.000đ note on INBOX310 (2026-12-10) produced board balance "10000" exactly —
    // raw board units already equal VND 1:1 on this hardware. Not an assumption: cross-checked with real cash.
    // A genuine RX22/RX23 observation (onCashInfo) still overrides this if the board ever reports otherwise.
    private String liveScaleFactor = "1";
    private String liveDecimalPoint = "0";
    private String activeTransactionId;
    private String activeTransactionSource;
    private Long qrOrderId;
    private String qrRequestId;
    private int qrSlot;
    private long qrAmount;
    private boolean claimingQrOrder;
    private boolean pollingQrOrder;
    private boolean foreground;
    private Dialog qrDialog;
    private LinearLayout qrDialogContent;
    private TextView qrCountdown;
    private final Runnable qrCountdownTick = new Runnable() {
        @Override public void run() { updateQrCountdown(); }
    };
    private long qrExpiresAt;
    private boolean creatingQrOrder;
    private ImageView qrImageView;
    private final Runnable qrPollTick = new Runnable() {
        @Override public void run() { pollQrStatus(); }
    };
    private final Runnable idleRefresh = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (!isBusy() && selectedSlot == 0) {
                catalog = ProductCatalogClient.readAll(VendingActivity.this);
                flags = ProductCatalogClient.readConfig(VendingActivity.this);
                imageCache.clear();
                renderSlots();
            }
            main.postDelayed(idleRefresh, 10000);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        PayConfig.initialize(this);
        density = getResources().getDisplayMetrics().density;
        setContentView(R.layout.vending);
        page = (LinearLayout) findViewById(R.id.page);
        statusBadge = (TextView) findViewById(R.id.status_badge);
        View back = findViewById(R.id.shop_back);
        back.setBackground(shape(0xFF1C3443, 0xFF395361));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { onBackPressed(); }
        });
        setupAdminGesture(findViewById(R.id.shop_logo));
        paymentPanel = (LinearLayout) findViewById(R.id.payment_panel);
        checkout = (Button) findViewById(R.id.shop_checkout);
        findViewById(R.id.tab_machine).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showTab(false); }
        });
        findViewById(R.id.tab_canteen).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showTab(true); }
        });
        updateTabs();
        checkout.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!vending && ready(selectedSlot) && paymentSatisfied(selectedSlot)) vendSlot(selectedSlot);
            }
        });
        View cashHardware = findViewById(R.id.cash_hardware);
        if (CASH_PAYMENTS_SUSPENDED) {
            cashHardware.setVisibility(View.GONE);
            ((View) checkout.getParent()).setVisibility(View.GONE);
        } else {
            cashHardware.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    startActivity(new Intent(VendingActivity.this, HardwareCashCustomerActivity.class));
                }
            });
        }
        DataMigration.runIfNeeded(this);
        catalog = ProductCatalogClient.readAll(this);
        flags = ProductCatalogClient.readConfig(this);
        renderBanner();
        loadInventory();
        remotePoller = new RemoteVendPoller(this);
        remotePoller.start();
        publishInventory("SYNC", null, 0);
        managementSync = new ManagementSync(this, new ManagementSync.Host() {
            @Override public boolean canApplyCatalog() {
                return foreground && !isBusy() && selectedSlot == 0 && activeTransactionId == null
                        && qrOrderId == null && !disableUnconfirmed;
            }
            @Override public void catalogChanged() {
                catalog = ProductCatalogClient.readAll(VendingActivity.this);
                imageCache.clear();
                renderSlots();
                refreshCheckout();
            }
            @Override public org.json.JSONObject boardSummary() throws Exception {
                org.json.JSONObject result = new org.json.JSONObject();
                result.put("firmware", inventory == null ? org.json.JSONObject.NULL : inventory.firmware);
                RealCashPaymentAdapter.Snapshot cash = realCash.snapshot();
                result.put("boardBalance", cash.balance == null ? org.json.JSONObject.NULL
                        : new org.json.JSONObject().put("amount", cash.balance.toPlainString())
                        .put("fresh", cash.balanceFresh).put("reviewRequired", cash.reviewRequired));
                return result;
            }
        });
        managementSync.start();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (managementSync != null) managementSync.stop();
        if (canteenWeb != null) canteenWeb.destroy();
        main.removeCallbacks(balanceRefresh);
        dismissQrDialog();
        main.removeCallbacks(idleRefresh);
        main.removeCallbacks(qrPollTick);
        main.removeCallbacks(qrCountdownTick);
        if (remotePoller != null) remotePoller.stop();
        if (controller != null) controller.shutdown();
        super.onDestroy();
    }

    @Override protected void onPause() {
        super.onPause();
        foreground = false;
        switchingToQr = false;
        if (canteenWeb != null) canteenWeb.pause();
        main.removeCallbacks(balanceRefresh);
        if (liveSession != null) liveSession.cancel();
        dismissQrDialog();
        main.removeCallbacks(qrPollTick);
        main.removeCallbacks(qrCountdownTick);
        main.removeCallbacks(idleRefresh);
    }

    @Override protected void onResume() {
        super.onResume();
        boardHost = new java.lang.ref.WeakReference<VendingActivity>(this);
        foreground = true;
        qrEnabled = new vn.tcn.cash.local.CashConfigStore(this).qrEnabled();
        nextBalanceRead = 0;
        if (canteenSelected && canteenWeb != null) canteenWeb.resume();
        main.removeCallbacks(balanceRefresh);
        main.post(balanceRefresh);
        scheduleQrPoll();
        catalog = ProductCatalogClient.readAll(this);
        flags = ProductCatalogClient.readConfig(this);
        imageCache.clear();
        renderBanner();
        main.removeCallbacks(idleRefresh);
        main.postDelayed(idleRefresh, 10000);
        if (qrOrderId != null || creatingQrOrder || claimingQrOrder) renderPaymentPanel();
        if (inventory == null || isBusy()) return;
        String current = readShelf();
        boolean shelfChanged = !(encodedShelf == null ? current == null : encodedShelf.equals(current));
        if (shelfChanged) {
            encodedShelf = current;
            shelf = physicalShelf(current);
            selectedSlot = 0;
        }
        renderSlots();
        renderPaymentPanel();
        refreshCheckout();
        if (shelfChanged) publishInventory("SYNC", null, 0);
    }

    private String readShelf() {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(ShelfLayoutProvider.LAYOUT, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
            if (cursor != null) return null;
        } catch (SecurityException unavailable) {
            // The setup app may be absent or signed independently.
        } finally {
            if (cursor != null) cursor.close();
        }
        ShelfLayout local = SlotSetupActivity.load(this);
        return local == null ? null : local.encode();
    }

    private static ShelfLayout physicalShelf(String encoded) {
        ShelfLayout saved = ShelfLayout.decode(encoded);
        return saved != null && saved.rows == ShelfLayout.KIOSK_DIMENSION
                && saved.columns == ShelfLayout.KIOSK_DIMENSION ? saved : ShelfLayout.kioskDefault();
    }

    @Override public void onBackPressed() {
        if (canteenSelected) {
            if (canteenWeb == null || !canteenWeb.goBack()) showTab(false);
            return;
        }
        if (liveSession != null) { stopLiveListen(); return; }
        if (isBusy()) return;
        if (selectedSlot != 0) clearSelection();
    }

    @Override public boolean isBusy() {
        return canteenSelected || probingBoard || vending || inventoryReading || creatingQrOrder || claimingQrOrder || liveSession != null;
    }

    private void showTab(boolean canteen) {
        if (canteen == canteenSelected) return;
        if (canteen && (isBusy() || activeTransactionId != null || qrOrderId != null
                || mockReceived != 0 || disableUnconfirmed)) {
            Toast.makeText(this, "Hoàn tất hoặc dừng phiên thanh toán trên máy trước khi đổi tab.", Toast.LENGTH_LONG).show();
            return;
        }
        if (canteen) {
            clearSelection();
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(page.getWindowToken(), 0);
        }
        canteenSelected = canteen;
        updateTabs();
        if (canteen) {
            if (canteenWeb == null) canteenWeb = new CanteenWebPanel(this,
                    (LinearLayout) findViewById(R.id.canteen_content));
            canteenWeb.resume();
        } else {
            if (canteenWeb != null) canteenWeb.pause();
            refreshCheckout();
        }
    }

    private void updateTabs() {
        findViewById(R.id.machine_content).setVisibility(canteenSelected ? View.GONE : View.VISIBLE);
        findViewById(R.id.canteen_content).setVisibility(canteenSelected ? View.VISIBLE : View.GONE);
        int[] ids = { R.id.tab_machine, R.id.tab_canteen };
        for (int i = 0; i < ids.length; i++) {
            boolean active = (i == 1) == canteenSelected;
            Button tab = (Button) findViewById(ids[i]);
            tab.setSelected(active);
            tab.setTextColor(active ? WHITE : KIDO_BLUE);
            tab.setBackground(shape(active ? KIDO_BLUE : WHITE, active ? KIDO_BLUE : OUT_BORDER));
        }
    }

    @Override public void readInventory(final String refreshId) {
        main.post(new Runnable() {
            @Override public void run() {
                if (destroyed || controller == null || isBusy()) {
                    publishInventory("IO_ERROR", refreshId, 0);
                    return;
                }
                inventoryReading = true;
                refreshCheckout();
                controller.readInventory(shelf.configuredSlots(), new VendController.InventoryCallback() {
                    @Override public void onResult(InventoryQuery.Result result) {
                        inventory = inventory.updated(VendingActivity.this, result.observations());
                        inventoryReading = false;
                        if (destroyed) return;
                        encodedShelf = readShelf();
                        shelf = physicalShelf(encodedShelf);
                        if (!ready(selectedSlot)) selectedSlot = 0;
                        renderSlots();
                        refreshCheckout();
                        publishInventory(result.state, refreshId, result.rows.size());
                    }
                });
            }
        });
    }

    private void publishInventory(String state, String refreshId, int capturedRecords) {
        if (inventory != null && shelf != null) {
            remotePoller.publishInventory(inventory.snapshot(shelf, state, capturedRecords), refreshId);
        }
    }

    @Override public void vendRemote(final int slot, final RemoteVendPoller.VendResultCallback callback) {
        main.post(new Runnable() {
            @Override public void run() {
                if (flags.localOnly || flags.cashMaintenance || getSharedPreferences("p98",0).getBoolean("pending",false)) {
                    callback.onError("Máy đang ở chế độ LOCAL_ONLY hoặc bảo trì tiền mặt: từ chối lệnh từ xa");
                    return;
                }
                if (isBusy() || !ready(slot)) {
                    callback.onError("Thiết bị chưa sẵn sàng hoặc đang bận");
                    return;
                }
                if (!paymentSatisfied(slot)) {
                    callback.onError("Khay này yêu cầu thanh toán tiền mặt tại máy, lệnh từ xa không thể bỏ qua bước này");
                    return;
                }
                vending = true;
                refreshCheckout();
                final String previousStatus = statusBadge.getText().toString();
                statusBadge.setText("Lệnh từ xa: đang quay khay " + slot + "…");
                controller.vend(slot, new VendController.Callback() {
                    @Override public void onResult(VendSession.State state) {
                        statusBadge.setText(previousStatus);
                        vending = false;
                        refreshCheckout();
                        callback.onResult(state);
                    }
                    @Override public void onError(String message) {
                        statusBadge.setText(previousStatus);
                        vending = false;
                        refreshCheckout();
                        callback.onError(message);
                    }
                });
            }
        });
    }

    /** Hold the TCN logo for 5 seconds to open the PIN-gated admin area. Never shown or hinted at
     *  to a customer otherwise — no visible "Quản lý" affordance in the Customer UI. */
    private void setupAdminGesture(View logo) {
        final Runnable openAdmin = new Runnable() {
            @Override public void run() {
                startActivity(new Intent(VendingActivity.this, AdminPinActivity.class));
            }
        };
        logo.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, android.view.MotionEvent event) {
                switch (event.getAction()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        main.postDelayed(openAdmin, 5000);
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        main.removeCallbacks(openAdmin);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void renderBanner() {
        View artwork = findViewById(R.id.shop_artwork);
        ImageView banner = (ImageView) findViewById(R.id.shop_banner);
        if (BannerConfig.hasBanner(this)) {
            Bitmap bitmap = BitmapFactory.decodeFile(BannerConfig.bannerFile(this).getAbsolutePath());
            if (bitmap != null) {
                banner.setImageBitmap(bitmap);
                banner.setVisibility(View.VISIBLE);
                artwork.setVisibility(View.GONE);
                return;
            }
        }
        banner.setVisibility(View.GONE);
        artwork.setVisibility(View.VISIBLE);
    }

    private void loadInventory() {
        try {
            inventory = SlotInventory.read(this);
            encodedShelf = readShelf();
            shelf = physicalShelf(encodedShelf);
            statusBadge.setText("Dữ liệu khay thật · firmware " + inventory.firmware);
            if (controller == null) controller = new VendController(inventory.firmware, new VendController.CashObserver() {
                @Override public void onCashObservation(CashPaymentAdapter.Observation observation) {
                    if (destroyed || isFinishing()) return;
                    RealCashPaymentAdapter.Snapshot snapshot = realCash.observe(observation);
                    if (snapshot.balance == null && !snapshot.reviewRequired) return;
                    TextView credit = (TextView) findViewById(R.id.cash_observation);
                    credit.setText(boardBalanceText(snapshot));
                    credit.setVisibility(View.VISIBLE);
                }
                @Override public void onCashInfo(CommonCashResponse info) {
                    if (isFinishing() || info.scaleFactor == null || info.decimalPoint == null) return;
                    // Always use whatever the board itself declares (RX22/RX23); never assume 1/0 means VND.
                    liveScaleFactor = info.scaleFactor;
                    liveDecimalPoint = info.decimalPoint;
                }
            });
            renderSlots();
        } catch (IOException failure) {
            inventory = null;
            encodedShelf = readShelf();
            shelf = physicalShelf(encodedShelf);
            statusBadge.setText("Không đọc được dữ liệu khay");
            renderError();
        }
        refreshCheckout();
    }

    private String boardBalanceText(RealCashPaymentAdapter.Snapshot snapshot) {
        if (snapshot.balanceConflict) return "Số dư bo · Mâu thuẫn\nCần đối soát";
        String amount = "Chờ bo phản hồi";
        if (snapshot.balance != null) {
            java.math.BigDecimal converted = toVnd(snapshot.balance);
            if (converted == null) amount = snapshot.balance.toPlainString() + " đơn vị";
            else try { amount = vnd(converted.longValueExact()); }
            catch (ArithmeticException invalid) { amount = converted.toPlainString() + " đ"; }
        }
        String display = "Số dư bo · " + amount;
        if (snapshot.balance != null && !snapshot.balanceFresh) display += "\nDữ liệu cũ";
        if (snapshot.lastDenomination != null) display += "\nTờ gần nhất " + snapshot.lastDenomination.toPlainString();
        if (snapshot.reviewRequired) display += "\nCần đối soát";
        return display;
    }

    private void renderError() {
        renderSlots();
        page.addView(text("Không thể tải danh sách khay. Hãy chắc rằng dữ liệu khay đã được thu thập trên thiết bị.",
                15, MUTED, false));
        Button retry = button("Thử lại", new View.OnClickListener() {
            @Override public void onClick(View view) { loadInventory(); }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = dp(16);
        page.addView(retry, params);
    }

    private void renderSlots() {
        page.removeAllViews();
        selectedTile = null;
        final int gap = dp(6);
        int width = getResources().getDisplayMetrics().widthPixels;
        int imageHeight = Math.min(dp(110), Math.max(dp(36), (width - dp(40) - gap * 4) / 8));
        for (int tier = 0; tier < shelf.rows; tier++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.topMargin = gap;
            page.addView(row, rowParams);
            for (int column = 0; column < shelf.columns; column++) {
                int slot = shelf.slotAt(tier, column);
                LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(0, -2, 1);
                if (column != 0) cellParams.leftMargin = gap;
                row.addView(slotTile(slot, tier, column, imageHeight), cellParams);
            }
        }
        renderPaymentPanel();
    }

    private LinearLayout.LayoutParams bottomNoteParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(20);
        return params;
    }

    private LinearLayout slotTile(final int slot, int row, int column, int imageHeight) {
        final LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(dp(4), dp(4), dp(4), dp(6));
        Product product = catalog.get(slot);
        boolean usable = ready(slot);
        boolean selected = usable && selectedSlot == slot;
        tile.setBackground(shape(selected ? PALE : WHITE, selected ? TEAL : OUT_BORDER));
        if (selected) selectedTile = tile;
        tile.setSelected(selected);

        ImageView illustration = new ImageView(this);
        Bitmap productImage = product != null && product.imagePath != null ? productImage(slot) : null;
        if (productImage != null) {
            illustration.setImageBitmap(productImage);
            illustration.setScaleType(ImageView.ScaleType.CENTER_CROP);
        } else {
            illustration.setImageResource(R.drawable.slot_coil_illustration);
            illustration.setScaleType(ImageView.ScaleType.CENTER_CROP);
        }
        illustration.setAlpha(usable ? 1f : .45f);
        illustration.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(illustration, new LinearLayout.LayoutParams(-1, imageHeight));

        String title = product != null ? product.name
                : slot == 0 ? "Trống" : "Khay " + (slot < 10 ? "0" : "") + slot;
        TextView number = text(title, 15, usable ? INK : MUTED, true);
        number.setGravity(Gravity.CENTER);
        number.setPadding(0, dp(5), 0, 0);
        number.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(number, new LinearLayout.LayoutParams(-1, -2));

        if (product != null) {
            TextView price = text(vnd(product.price), 13, usable ? TEAL : MUTED, true);
            price.setGravity(Gravity.CENTER);
            price.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(price, new LinearLayout.LayoutParams(-1, -2));
        }

        String state = slotState(slot, usable, product);
        String description = inventory != null && inventory.stale(slot) ? state + ", cần xác minh lại" : state;
        TextView badge = text(state, 12, usable ? TEAL : MUTED, false);
        badge.setGravity(Gravity.CENTER);
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(badge, new LinearLayout.LayoutParams(-1, -2));
        tile.setContentDescription(title + ", hàng " + (row + 1) + ", cột " + (column + 1) + ", " + description);
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        tile.setEnabled(usable);
        if (usable) {
            tile.setFocusable(true);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { if (!isBusy()) select(slot, tile); }
            });
        }
        return tile;
    }

    private boolean ready(int slot) {
        Product product = catalog.get(slot);
        return inventory != null && controller != null && shelf != null && shelf.contains(slot)
                && Integer.valueOf(0).equals(inventory.slots.get(slot)) && !inventory.outOfStock(slot)
                && (product == null || product.sellable());
    }

    private String slotState(int slot, boolean usable, Product product) {
        if (slot == 0) return "Chưa gán";
        if (usable) return "Sẵn sàng";
        if (product != null && !product.enabled) return "Đã khóa bán";
        if (product != null && product.stock <= 0) return "Hết hàng (cấu hình)";
        Integer status = inventory == null ? null : inventory.slots.get(slot);
        if (status == null) return "Chưa xác minh";
        if (status == 255) return "Bo không hỗ trợ";
        if (status > 0) return "Lỗi khay";
        return "Hết hàng";
    }

    private void clearSelection() {
        nextBalanceRead = 0;
        select(0, null);
    }

    private void select(int slot, View tile) {
        if (slot != selectedSlot) resetPaymentState();
        if (selectedTile != null) {
            selectedTile.setBackground(shape(WHITE, OUT_BORDER));
            selectedTile.setSelected(false);
        }
        if (slot != selectedSlot || slot == 0) autoArmSlot = paymentBoardReady() ? slot : 0;
        selectedSlot = slot;
        selectedTile = tile;
        if (tile != null) {
            tile.setBackground(shape(PALE, TEAL));
            tile.setSelected(true);
        }
        renderPaymentPanel();
        refreshCheckout();
        maybeAutoArm();
    }

    // One automatic arm per selection: after a timeout or stop the customer re-arms with the button,
    // so a walked-away customer never leaves CBA9 re-enabling itself every 120 s.
    private void maybeAutoArm() {
        if (!paymentBoardReady() || autoArmSlot == 0 || autoArmSlot != selectedSlot || liveSession != null || mockReceived != 0
                || activeTransactionId != null || disableUnconfirmed) return;
        autoArmSlot = 0;
        startLiveListen(false);
    }

    private boolean paymentSatisfied(int slot) {
        Product product = catalog.get(slot);
        if (product == null) return !CASH_PAYMENTS_SUSPENDED;
        return activeTransactionId != null && !overpaidBlocked;
    }

    private void refreshCheckout() {
        Product product = catalog.get(selectedSlot);
        boolean paid = paymentSatisfied(selectedSlot);
        boolean enabled = product != null && !isBusy() && ready(selectedSlot) && paid;
        checkout.setEnabled(enabled);
        checkout.setText(inventoryReading ? "Đang đọc trạng thái khay…" : vending ? "Đang xuất hàng…"
                : product == null || !ready(selectedSlot) ? "Chọn một sản phẩm"
                : !paid ? "Thanh toán tiền mặt trước khi xuất hàng"
                : "Xuất hàng · Khay " + selectedSlot);
        checkout.setTextColor(enabled ? WHITE : MUTED);
        checkout.setBackground(shape(enabled ? TEAL : OUT_BORDER, enabled ? TEAL : OUT_BORDER));
    }

    private void vendSlot(final int slot) {
        if(getSharedPreferences("p98",0).getBoolean("pending",false)) return;
        if (isBusy() || !ready(slot) || !paymentSatisfied(slot) || catalog.get(slot) == null) return;
        vending = true;
        refreshCheckout();
        final String transactionId = activeTransactionId;
        final String source = activeTransactionSource;
        if (CashTransaction.MOCK.equals(source)) {
            // MOCK must never control the real motor: simulate the result instead of calling controller.vend().
            final AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("Khay " + slot)
                    .setMessage("MOCK: mô phỏng xuất hàng (không điều khiển motor thật)…")
                    .setCancelable(false)
                    .show();
            main.postDelayed(new Runnable() {
                @Override public void run() {
                    if (destroyed) return;
                    finalizeTransaction(transactionId, source, VendSession.State.SUCCESS);
                    dialog.setMessage("MOCK: giao dịch mô phỏng hoàn tất. Không có hàng thật được xuất.");
                    finishVend(dialog);
                }
            }, 900);
            return;
        }
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Khay " + slot)
                .setMessage("Đang quay motor, vui lòng đợi…")
                .setCancelable(false)
                .show();
        controller.vend(slot, new VendController.Callback() {
            @Override public void onResult(VendSession.State state) {
                if (destroyed) return;
                finalizeTransaction(transactionId, source, state);
                dialog.setMessage(describeResult(state, slot));
                finishVend(dialog);
            }
            @Override public void onError(String message) {
                if (destroyed) return;
                finalizeTransaction(transactionId, source, null);
                dialog.setMessage(message);
                finishVend(dialog);
            }
        });
    }

    /** Revenue is only ever confirmed here (in Admin, via the provider), after the Mainboard reports success. */
    private void finalizeTransaction(String transactionId, String source, VendSession.State state) {
        if (transactionId == null) return;
        if (state == VendSession.State.SUCCESS) ProductCatalogClient.markDelivered(this, transactionId);
        else ProductCatalogClient.markReviewRequired(this, transactionId);
        if (transactionId.equals(activeTransactionId)) {
            activeTransactionId = null;
            activeTransactionSource = null;
        }
        // Close out the bank order to match: DELIVERED on success, REVIEW_REQUIRED if the vend result
        // was uncertain — never silently left PAID with nothing watching it.
        if (CashTransaction.BANK_QR.equals(source) && qrOrderId != null) {
            if (state == VendSession.State.SUCCESS) BankQrClient.markDelivered(qrOrderId, null);
            else BankQrClient.markReview(qrOrderId, null);
            clearQrState();
        }
    }

    private void finishVend(final AlertDialog dialog) {
        main.postDelayed(new Runnable() {
            @Override public void run() {
                vending = false;
                if (destroyed) return;
                dialog.dismiss();
                clearSelection();
            }
        }, 2200);
    }

    private String describeResult(VendSession.State state, int slot) {
        switch (state) {
            case SUCCESS:
                return "Bo mạch báo đã xuất ở khay " + slot + ". Mời bạn kiểm tra ô nhận hàng phía dưới.";
            case FAILED:
                return "Khay " + slot + " báo lỗi, không lấy được hàng. Vui lòng thử khay khác hoặc báo kỹ thuật viên.";
            case TIMEOUT:
                return "Hết thời gian chờ phản hồi. Hãy kiểm tra ô nhận hàng trước khi thao tác tiếp.";
            default:
                return "Không xác nhận được kết quả từ máy cho khay " + slot + ".";
        }
    }

    private void renderPaymentPanel() {
        paymentPanel.removeAllViews();
        final Product product = selectedSlot == 0 ? null : catalog.get(selectedSlot);
        if (creatingQrOrder || qrOrderId != null || claimingQrOrder) {
            paymentPanel.setVisibility(View.GONE);
            if (!foreground || destroyed || product == null || !ready(selectedSlot) || activeTransactionId != null) {
                dismissQrDialog();
            } else {
                renderQrPayment(product);
            }
            return;
        }
        dismissQrDialog();
        if (product == null || !product.sellable() || !ready(selectedSlot)) {
            paymentPanel.setVisibility(View.GONE);
            return;
        }
        paymentPanel.setVisibility(View.VISIBLE);
        paymentPanel.addView(text("Giá: " + vnd(product.price), 17, INK, true));
        if (liveSession != null) {
            boolean stopping = liveSession.cancelled();
            String message = checkingCash ? "Đang tắt và kiểm tra CBA9. Không đưa tiền vào máy."
                    : stopping ? "Đang tắt nhận tiền. Không đưa thêm tiền vào máy."
                    : liveReady ? "Đưa tờ tiền vào máy (tối đa " + vnd(liveLimit) + "). Máy không trả tiền thừa"
                            + " tự động: tiền thừa được ghi lại, nhân viên sẽ hoàn trả."
                    : "Đang kiểm tra số dư và giới hạn. Chưa đưa tiền vào máy.";
            paymentPanel.addView(text(message, 15, liveReady && !stopping ? TEAL : INK, true));
            if (liveReady && !stopping) paymentPanel.addView(text(
                    "Đang nhận tiền cho khay " + selectedSlot + ". Không bấm bàn phím khay.", 14, TEAL, true));
            if (!stopping && !checkingCash && qrEnabled && !flags.unresolvedReview) addQrButton();
            if (!stopping && !checkingCash) paymentPanel.addView(button("Dừng và kiểm tra nếu máy trả lại tờ tiền",
                    new View.OnClickListener() {
                        @Override public void onClick(View view) { stopLiveListen(); }
                    }));
            return;
        }
        paymentPanel.addView(button("Hủy / chọn sản phẩm khác", new View.OnClickListener() {
            @Override public void onClick(View view) { if (!isBusy()) clearSelection(); }
        }));
        if (disableUnconfirmed) paymentPanel.addView(text(
                "Chưa xác nhận được việc tắt nhận tiền. Ngừng sử dụng và báo nhân viên.", 15, 0xFFB3261E, true));
        if (liveNotice != null) paymentPanel.addView(text(liveNotice, 14, INK, true));

        if (overpaidBlocked) {
            paymentPanel.addView(text("Đã nhận " + vnd(mockReceived) + " · THỪA " + vnd(mockReceived - product.price)
                    + " · Máy chưa hỗ trợ trả tiền thừa. Vui lòng gọi nhân viên.", 14, 0xFFB3261E, true));
            paymentPanel.addView(button("Hủy giao dịch này", new View.OnClickListener() {
                @Override public void onClick(View view) { resetPaymentState(); renderPaymentPanel(); refreshCheckout(); }
            }));
            return;
        }
        if (activeTransactionId != null) {
            paymentPanel.addView(text("Đã thanh toán đủ · Đang tự động xuất hàng…", 15, TEAL, true));
            if (CashTransaction.LIVE.equals(activeTransactionSource) && liveChangeDue > 0) {
                paymentPanel.addView(text("Tiền thừa " + vnd(liveChangeDue) + " đã được ghi lại. "
                        + "Vui lòng liên hệ nhân viên để nhận lại.", 15, 0xFFB3261E, true));
            }
            return;
        }

        if (qrEnabled && mockReceived == 0 && !disableUnconfirmed && !flags.unresolvedReview) addQrButton();
        if (!paymentBoardReady() && mockReceived == 0 && !flags.mockEnabled) {
            paymentPanel.addView(text("Chưa xác nhận số dư 0 và trạng thái đầu nhận tiền. Hủy chọn để máy đọc lại bo.", 16, 0xFFB3261E, true));
            return;
        }
        if (flags.mockEnabled) paymentPanel.addView(text("Mô phỏng · Đã nhận: " + vnd(mockReceived)
                + " · Còn thiếu: " + vnd(Math.max(0, product.price - mockReceived)), 14, MUTED, false));

        if (flags.mockEnabled) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            long[] notes = {10000, 20000, 50000, 100000};
            for (final long note : notes) {
                Button add = button(vnd(note), new View.OnClickListener() {
                    @Override public void onClick(View view) { addMock(note); }
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
                params.leftMargin = dp(4);
                row.addView(add, params);
            }
            paymentPanel.addView(row);
            if (mockReceived > 0) {
                paymentPanel.addView(button("Hoàn lại tiền mô phỏng", new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        mockReceived = 0;
                        renderPaymentPanel();
                        refreshCheckout();
                    }
                }));
            }
        }

        if (flags.liveEnabled && !flags.cashMaintenance && mockReceived == 0) {
            paymentPanel.addView(button("Tắt nhận tiền và kiểm tra CBA9", new View.OnClickListener() {
                @Override public void onClick(View view) { startLiveListen(true); }
            }));
        }
        if (flags.liveEnabled && flags.unresolvedReview) {
            paymentPanel.addView(text("LIVE bị khóa: còn giao dịch chưa đối soát. Vào Quản trị > Lịch sử giao "
                    + "dịch để xử lý trước khi nhận tiền tiếp.", 13, 0xFFB3261E, true));
        } else if (flags.liveEnabled && flags.cashMaintenance) {
            paymentPanel.addView(text("LIVE bị khóa: máy đang ở chế độ bảo trì tiền mặt (CASH_MAINTENANCE). "
                    + "Tắt bảo trì trong Quản trị để tiếp tục.", 13, 0xFFB3261E, true));
        } else if (flags.liveEnabled && mockReceived == 0 && !disableUnconfirmed) {
            paymentPanel.addView(button("Kiểm tra và bật nhận tiền CBA9", new View.OnClickListener() {
                @Override public void onClick(View view) { startLiveListen(false); }
            }));
        }
    }

    /**
     * Bank QR (VietinBank VietQR) payment: replaces CBA9 cash while it is suspended. The backend
     * (tcn-vending-pay) owns the only trust decision — it verifies the bank's signed notify-bill
     * callback before an order can ever become PAID — this activity only polls and displays.
     */
    private void renderQrPayment(Product product) {
        if (qrDialog == null) {
            qrDialog = new Dialog(this);
            qrDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            qrDialog.setCanceledOnTouchOutside(false);
            qrDialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
                @Override public void onCancel(DialogInterface dialog) { clearSelection(); }
            });
            qrDialogContent = new LinearLayout(this);
            qrDialogContent.setOrientation(LinearLayout.VERTICAL);
            qrDialogContent.setPadding(dp(24), dp(22), dp(24), dp(22));
            qrDialogContent.setBackground(shape(WHITE, OUT_BORDER));
            ScrollView scroll = new ScrollView(this);
            scroll.addView(qrDialogContent, new ScrollView.LayoutParams(-1, -2));
            qrDialog.setContentView(scroll);
            qrDialog.show();
            Window window = qrDialog.getWindow();
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(Gravity.CENTER);
            int width = Math.min(dp(460), getResources().getDisplayMetrics().widthPixels - dp(32));
            window.setLayout(width, LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        qrDialog.setCancelable(!creatingQrOrder && !claimingQrOrder);
        qrDialogContent.removeAllViews();
        addQrText(qrOrderId == null ? "Xác nhận thanh toán" : "Thanh toán VietQR", 24, INK, true, 0);
        long amount = qrOrderId == null ? product.price : qrAmount;
        addQrText(product.name + " · " + vnd(amount), 17, MUTED, true, 8);

        if (creatingQrOrder || claimingQrOrder) {
            addQrText(creatingQrOrder ? "Đang tạo mã QR…" : "Đang xác minh thanh toán…",
                    15, TEAL, false, 20);
            return;
        }
        if (qrOrderId == null) {
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams actionRow = new LinearLayout.LayoutParams(-1, -2);
            actionRow.topMargin = dp(20);
            qrDialogContent.addView(actions, actionRow);
            Button cancel = button("Hủy", new View.OnClickListener() {
                @Override public void onClick(View view) { clearSelection(); }
            });
            cancel.setAllCaps(false);
            actions.addView(cancel, new LinearLayout.LayoutParams(0, dp(52), 1));
            Button confirm = button("Tạo mã QR", new View.OnClickListener() {
                @Override public void onClick(View view) { startQrPayment(); }
            });
            confirm.setAllCaps(false);
            confirm.setTextColor(WHITE);
            confirm.setBackground(shape(TEAL, TEAL));
            LinearLayout.LayoutParams primary = new LinearLayout.LayoutParams(0, dp(52), 2);
            primary.leftMargin = dp(12);
            actions.addView(confirm, primary);
            return;
        }
        qrImageView = new ImageView(this);
        int qrSize = Math.min(Math.min(dp(320), 1024), getResources().getDisplayMetrics().widthPixels - dp(96));
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(qrSize, qrSize);
        qrParams.gravity = Gravity.CENTER_HORIZONTAL;
        qrParams.topMargin = dp(12);
        qrImageView.setContentDescription("Mã QR VietQR");
        qrImageView.setBackgroundColor(WHITE);
        qrImageView.setScaleType(ImageView.ScaleType.CENTER);
        qrDialogContent.addView(qrImageView, qrParams);
        loadQrImage();
        qrCountdown = addQrText("", 15, INK, true, 12);
        updateQrCountdown();
        Button cancel = button("Hủy thanh toán QR", new View.OnClickListener() {
            @Override public void onClick(View view) { clearSelection(); }
        });
        cancel.setAllCaps(false);
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(-1, dp(50));
        cancelParams.topMargin = dp(16);
        qrDialogContent.addView(cancel, cancelParams);
    }

    private TextView addQrText(String value, int size, int color, boolean bold, int topMargin) {
        TextView label = text(value, size, color, bold);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(topMargin);
        qrDialogContent.addView(label, params);
        return label;
    }

    private void dismissQrDialog() {
        if (qrDialog == null) return;
        qrDialog.dismiss();
        qrDialog = null;
        qrDialogContent = null;
        qrImageView = null;
        qrCountdown = null;
        main.removeCallbacks(qrCountdownTick);
    }

    private void updateQrCountdown() {
        main.removeCallbacks(qrCountdownTick);
        if (!foreground || qrOrderId == null || qrCountdown == null) return;
        long seconds = Math.max(0, (qrExpiresAt - System.currentTimeMillis() + 999) / 1000);
        if (seconds == 0) {
            if (qrImageView != null) qrImageView.setVisibility(View.INVISIBLE);
            qrCountdown.setText("Đang xác nhận trạng thái thanh toán…");
            return;
        }
        qrCountdown.setText("Quét mã · " + vnd(qrAmount) + " · Còn " + (seconds / 60) + ":"
                + String.format(java.util.Locale.US, "%02d", seconds % 60));
        main.postDelayed(qrCountdownTick, 1000);
    }

    private void addQrButton() {
        Button qr = button("Thanh toán VietQR", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (liveSession != null) {
                    switchingToQr = true;
                    stopLiveListen();
                } else startQrPayment();
            }
        });
        if (liveSession == null && !paymentBoardReady()) {
            qr.setEnabled(false);
            qr.setText("VietQR · Chờ xác nhận từ bo");
        }
        qr.setTextColor(WHITE);
        qr.setAllCaps(false);
        qr.setBackground(qr.isEnabled() ? shape(KIDO_BLUE, KIDO_BLUE) : shape(MUTED, MUTED));
        paymentPanel.addView(qr, new LinearLayout.LayoutParams(-1, dp(58)));
    }

    private void startQrPayment() {
        flags = ProductCatalogClient.readConfig(this);
        if (!paymentBoardReady() || !qrEnabled || disableUnconfirmed || mockReceived != 0 || !canVendQr(selectedSlot)
                || getSharedPreferences("p98",0).getBoolean("pending",false)) return;
        RealCashPaymentAdapter.Snapshot credit = realCash.snapshot();
        if (credit.balanceConflict || (credit.balance != null && credit.balance.signum() != 0)) {
            Toast.makeText(this, "Cần kiểm tra số dư tiền mặt trước khi dùng QR.", Toast.LENGTH_LONG).show();
            return;
        }
        if (qrOrderId != null || creatingQrOrder || !ready(selectedSlot)) return;
        if (qrRequestId == null) qrRequestId = java.util.UUID.randomUUID().toString();
        final int slot = selectedSlot;
        creatingQrOrder = true;
        renderPaymentPanel();
        BankQrClient.createOrder(Integer.toString(slot), qrRequestId, new BankQrClient.OrderCallback() {
            @Override public void onResult(BankQrClient.Order order) {
                creatingQrOrder = false;
                if (destroyed || !foreground || slot != selectedSlot || !matchesProduct(order, slot)
                        || !"PENDING".equals(order.status) || order.qrContent == null || order.expiresAt == null
                        || order.expiresAt <= System.currentTimeMillis()) {
                    if (order.orderId > 0 && "PENDING".equals(order.status)) {
                        BankQrClient.cancelOrder(order.orderId, null);
                    }
                    qrRequestId = null;
                    if (!destroyed) {
                        Toast.makeText(VendingActivity.this, "Đơn QR không khớp giá hoặc đã hết hạn.", Toast.LENGTH_LONG).show();
                        renderPaymentPanel();
                    }
                    return;
                }
                qrOrderId = order.orderId;
                qrSlot = slot;
                qrAmount = order.amount;
                qrExpiresAt = order.expiresAt;
                renderPaymentPanel();
                scheduleQrPoll();
            }
            @Override public void onError(String message) {
                creatingQrOrder = false;
                if (destroyed) return;
                Toast.makeText(VendingActivity.this, "Không tạo được đơn QR: " + message, Toast.LENGTH_SHORT).show();
                renderPaymentPanel();
            }
        });
    }

    private boolean matchesProduct(BankQrClient.Order order, int slot) {
        Product current = catalog.get(slot);
        return current != null && current.price == order.amount && order.orderId > 0 && order.slot == slot && order.quantity == 1 && order.amount > 0
                && Integer.toString(slot).equals(order.productCode);
    }

    private void loadQrImage() {
        if (qrOrderId == null || qrExpiresAt <= System.currentTimeMillis()) return;
        final long id = qrOrderId;
        BankQrClient.loadQrImage(id, qrImageView.getLayoutParams().width, new BankQrClient.BitmapCallback() {
            @Override public void onResult(Bitmap bitmap) {
                if (destroyed || qrOrderId == null || qrOrderId != id || qrImageView == null) return;
                qrImageView.setImageBitmap(bitmap);
            }
            @Override public void onError() { }
        });
    }

    private void scheduleQrPoll() {
        main.removeCallbacks(qrPollTick);
        if (!destroyed && foreground && qrOrderId != null && !claimingQrOrder && activeTransactionId == null) {
            main.postDelayed(qrPollTick, 2500);
        }
    }

    private void pollQrStatus() {
        if (destroyed || !foreground || qrOrderId == null || claimingQrOrder || pollingQrOrder) return;
        final long id = qrOrderId;
        pollingQrOrder = true;
        BankQrClient.pollStatus(id, new BankQrClient.OrderCallback() {
            @Override public void onResult(BankQrClient.Order order) {
                pollingQrOrder = false;
                if (destroyed || !foreground || qrOrderId == null || qrOrderId != id) {
                    scheduleQrPoll();
                    return;
                }
                if (order.orderId == id && "PAID".equals(order.status)
                        && matchesProduct(order, qrSlot) && order.amount == qrAmount) {
                    claimQrOrder(id);
                } else if ("PENDING".equals(order.status)) {
                    scheduleQrPoll();
                } else {
                    clearQrState();
                    renderPaymentPanel();
                }
            }
            @Override public void onError(String message) {
                pollingQrOrder = false;
                if (destroyed || qrOrderId == null) return;
                if (qrOrderId == id && System.currentTimeMillis() > qrExpiresAt + 60000) {
                    clearQrState();
                    renderPaymentPanel();
                    Toast.makeText(VendingActivity.this, "Chưa xác nhận được thanh toán", Toast.LENGTH_SHORT).show();
                    return;
                }
                scheduleQrPoll();
            }
        });
    }

    private void claimQrOrder(final long id) {
        final int slot = qrSlot;
        if (!canVendQr(slot)) {
            BankQrClient.markReview(id, null);
            endQrForReview();
            return;
        }
        claimingQrOrder = true;
        renderPaymentPanel();
        BankQrClient.claim(id, new BankQrClient.OrderCallback() {
            @Override public void onResult(BankQrClient.Order order) {
                claimingQrOrder = false;
                Product product = catalog.get(slot);
                if (destroyed || qrOrderId == null || qrOrderId != id || !canVendQr(slot) || product == null
                        || order.orderId != id || !matchesProduct(order, slot) || order.amount != qrAmount
                        || !"DISPENSING".equals(order.status)) {
                    BankQrClient.markReview(id, null);
                    if (!destroyed) endQrForReview();
                    return;
                }
                activeTransactionId = ProductCatalogClient.recordPaid(VendingActivity.this, slot, product.name,
                        order.amount, order.amount, 0, CashTransaction.BANK_QR);
                if (activeTransactionId == null) {
                    BankQrClient.markReview(id, null);
                    endQrForReview();
                    return;
                }
                activeTransactionSource = CashTransaction.BANK_QR;
                renderPaymentPanel();
                vendSlot(slot);
            }
            @Override public void onError(String message) {
                claimingQrOrder = false;
                if (!destroyed) endQrForReview();
            }
        });
    }

    private boolean canVendQr(int slot) {
        Product product = catalog.get(slot);
        return foreground && selectedSlot == slot && !isBusy() && ready(slot)
                && activeTransactionId == null && product != null && product.sellable()
                && !flags.unresolvedReview && !disableUnconfirmed
                && !getSharedPreferences("p98",0).getBoolean("pending",false);
    }

    private void endQrForReview() {
        clearQrState();
        clearSelection();
        Toast.makeText(this, "Cần đối soát thanh toán. Vui lòng gọi nhân viên.", Toast.LENGTH_SHORT).show();
    }

    /** Clears local QR UI/poll state only — never deletes the backend order, so late bank money
     *  against it still has a row to attach to instead of vanishing. */
    private void clearQrState() {
        dismissQrDialog();
        qrOrderId = null;
        qrRequestId = null;
        qrSlot = 0;
        qrAmount = 0;
        qrCountdown = null;
        qrExpiresAt = 0;
        qrImageView = null;
        main.removeCallbacks(qrCountdownTick);
        main.removeCallbacks(qrPollTick);
    }

    private void addMock(long note) {
        if (CASH_PAYMENTS_SUSPENDED || liveSession != null) return;
        Product product = catalog.get(selectedSlot);
        if (product == null) return;
        mockReceived += note;
        if (mockReceived > product.price) {
            overpaidBlocked = true;
            activeTransactionId = ProductCatalogClient.recordReviewRequired(this, selectedSlot, product.name,
                    product.price, mockReceived, mockReceived - product.price, CashTransaction.MOCK);
        } else if (mockReceived == product.price) {
            activeTransactionId = ProductCatalogClient.recordPaid(this, selectedSlot, product.name, product.price,
                    mockReceived, 0, CashTransaction.MOCK);
            if (activeTransactionId == null) {
                Toast.makeText(this, "Không ghi được giao dịch, vui lòng thử lại", Toast.LENGTH_SHORT).show();
            } else {
                activeTransactionSource = CashTransaction.MOCK;
                triggerAutoVend(selectedSlot);
            }
        }
        renderPaymentPanel();
        refreshCheckout();
    }

    /** realVnd = rawBoardUnits × scaleFactor / 10^decimalPoint (standard bill/coin acceptor convention). Returns
     *  null when the board has not yet declared a usable scale, so callers stay inert rather than guessing. */
    private java.math.BigDecimal toVnd(java.math.BigDecimal rawBoardUnits) {
        if (liveScaleFactor == null || liveDecimalPoint == null) return null;
        try {
            java.math.BigDecimal scale = new java.math.BigDecimal(liveScaleFactor);
            int decimals = Integer.parseInt(liveDecimalPoint);
            return rawBoardUnits.multiply(scale).movePointLeft(decimals);
        } catch (NumberFormatException | ArithmeticException malformed) {
            return null;
        }
    }

    /** Auto-dispense immediately once a transaction is paid: no extra "dispense" tap. vendSlot() guards (isBusy,
     *  ready, paymentSatisfied, the vending flag) remain the sole duplicate-command/one-shot protection. */
    private void triggerAutoVend(final int slot) {
        main.post(new Runnable() {
            @Override public void run() {
                if (!destroyed && activeTransactionId != null) vendSlot(slot);
            }
        });
    }

    private void startLiveListen(boolean checkOnly) {
        if(getSharedPreferences("p98",0).getBoolean("pending",false)) return;
        if (CASH_PAYMENTS_SUSPENDED || controller == null || !foreground || isBusy() || mockReceived != 0
                || activeTransactionId != null || qrOrderId != null || !ready(selectedSlot)) return;
        flags = ProductCatalogClient.readConfig(this);
        final Product product = catalog.get(selectedSlot);
        final int slot = selectedSlot;
        final java.math.BigDecimal unit = toVnd(java.math.BigDecimal.ONE);
        if ((!checkOnly && !paymentBoardReady()) || !flags.liveEnabled || flags.cashMaintenance || (!checkOnly && (flags.unresolvedReview || disableUnconfirmed)) || product == null
                || !product.sellable() || product.price <= 0 || unit == null || unit.signum() <= 0) {
            renderPaymentPanel();
            return;
        }
        liveReady = false;
        checkingCash = checkOnly;
        liveNotice = null;
        inputsVerified = false;
        liveSession = controller.startCash(product.price, unit, checkOnly, new VendController.CashCallback() {
            @Override public void ready(long limitVnd) {
                if (destroyed || liveSession == null || liveSession.cancelled()) return;
                liveLimit = limitVnd;
                liveReady = true;
                renderPaymentPanel();
            }
            @Override public void finished(CashAcceptanceSession session) {
                if (session != liveSession) return;
                liveSession = null;
                liveReady = false;
                disableUnconfirmed = !session.disarmed();
                inputsVerified = session.disarmed() && session.amountVnd() == 0
                        && (session.end() == CashAcceptanceSession.End.STOPPED || session.end() == CashAcceptanceSession.End.CHECKED
                        || session.end() == CashAcceptanceSession.End.TIMEOUT);
                boolean requested = switchingToQr;
                switchingToQr = false;
                finishCash(session, slot, product);
                if (requested && !destroyed && foreground && slot == selectedSlot && session.disarmed()
                        && session.amountVnd() == 0 && session.end() == CashAcceptanceSession.End.STOPPED) {
                    RealCashPaymentAdapter.Snapshot balance = realCash.snapshot();
                    if (balance.balanceFresh && balance.balance != null && balance.balance.signum() == 0)
                        startQrPayment();
                }
                if (!destroyed) maybeAutoArm();
            }
        });
        refreshCheckout();
        renderPaymentPanel();
    }

    private void finishCash(CashAcceptanceSession session, int slot, Product product) {
        flags = ProductCatalogClient.readConfig(this);
        long received = session.amountVnd();
        RealCashPaymentAdapter.Snapshot snapshot = realCash.snapshot();
        java.math.BigDecimal credit = snapshot.balance == null ? null : toVnd(snapshot.balance);
        boolean valid = snapshot.balanceFresh && !snapshot.balanceConflict && credit != null
                && credit.compareTo(java.math.BigDecimal.valueOf(received)) == 0;
        if (session.canVend() && valid && received >= product.price && foreground && !destroyed
                && flags.liveEnabled && !flags.cashMaintenance && !flags.unresolvedReview
                && selectedSlot == slot && ready(slot) && !isBusy() && activeTransactionId == null) {
            activeTransactionId = ProductCatalogClient.recordPaid(this, slot, product.name,
                    product.price, received, received - product.price, CashTransaction.LIVE);
            if (activeTransactionId != null) {
                activeTransactionSource = CashTransaction.LIVE;
                liveChangeDue = received - product.price;
                renderPaymentPanel();
                vendSlot(slot);
                return;
            }
        }
        if (received > 0) {
            ProductCatalogClient.recordReviewRequired(this, slot, product.name, product.price, received,
                    Math.max(0, received - product.price), CashTransaction.LIVE);
            flags = ProductCatalogClient.readConfig(this);
            liveNotice = "Bo báo " + vnd(received) + ". Cần đối soát, không đưa thêm tiền.";
        } else {
            switch (session.end()) {
                case CHECKED: liveNotice = "Đã tắt nhận tiền. Số dư 0 đ. Giới hạn " + vnd(session.limitVnd()) + "."; break;
                case LIMIT: liveNotice = "Giới hạn của bo " + vnd(session.limitVnd()) + ". Chưa thể thanh toán."; break;
                case BALANCE_PENDING: liveNotice = "Bo còn số dư cũ. Cần đối soát trước khi nhận tiền."; break;
                case TIMEOUT: liveNotice = "Hết 120 giây. Chưa có xác nhận nhận tiền."; break;
                case STOPPED: liveNotice = "Đã dừng. Bo chưa báo tăng số dư."; break;
                case BOARD_SELECTION:
                    liveNotice = "Đã dừng vì bo báo chọn hoặc hủy đơn riêng. Không đưa thêm tiền. Chỉ chọn hàng trên màn hình.";
                    break;
                case REVIEW: liveNotice = "Dữ liệu tiền không khớp. Vui lòng báo nhân viên."; break;
                default: liveNotice = "Không xác nhận được cấu hình nhận tiền. Vui lòng báo nhân viên.";
            }
        }
        if (destroyed) return;
        if (session.end() != CashAcceptanceSession.End.PAID) liveNotice += "\n" + session.diagnostics();
        if (disableUnconfirmed) statusBadge.setText("Cảnh báo · Chưa xác nhận tắt nhận tiền CBA9");
        else if (inventory != null) statusBadge.setText("Dữ liệu khay thật · firmware " + inventory.firmware);
        renderPaymentPanel();
        refreshCheckout();
    }

    private void stopLiveListen() {
        if (liveSession != null) {
            liveSession.cancel();
            renderPaymentPanel();
        }
    }

    /** Called whenever the selected slot changes or a payment is abandoned mid-flight. */
    private void resetPaymentState() {
        qrRequestId = null;
        if (liveSession != null) liveSession.cancel();
        liveNotice = null;
        liveChangeDue = 0;
        mockReceived = 0;
        overpaidBlocked = false;
        if (activeTransactionId != null) {
            // Cash was already collected but never resolved into a vend: needs operator reconciliation.
            ProductCatalogClient.markReviewRequired(this, activeTransactionId);
            if (CashTransaction.BANK_QR.equals(activeTransactionSource) && qrOrderId != null) {
                BankQrClient.markReview(qrOrderId, null);
            }
            activeTransactionId = null;
            activeTransactionSource = null;
            clearQrState();
        } else if (qrOrderId != null) {
            // A QR was generated but never paid: cancel it rather than leaving it dangling PENDING.
            BankQrClient.cancelOrder(qrOrderId, null);
            clearQrState();
        }
    }

    private Bitmap productImage(int slot) {
        if (imageCache.containsKey(slot)) return imageCache.get(slot);
        Bitmap bitmap = ProductCatalogClient.readImage(this, slot);
        imageCache.put(slot, bitmap);
        return bitmap;
    }

    private static String vnd(long amount) {
        return String.format(new Locale("vi", "VN"), "%,d ₫", amount);
    }

    private GradientDrawable shape(int color, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setStroke(dp(1), stroke);
        shape.setCornerRadius(dp(12));
        return shape;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private Button button(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(TEAL);
        button.setBackground(shape(PALE, 0xFFC5DFDA));
        button.setOnClickListener(listener);
        return button;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }

    private static java.lang.ref.WeakReference<VendingActivity> boardHost;
    private volatile boolean probingBoard;
    static void inspectFromAdmin(final VendController.BoardProbe probe, final VendController.BoardResult result) {
        final VendingActivity host = boardHost == null ? null : boardHost.get();
        if (!AdminSession.isUnlocked() || host == null || host.destroyed || host.isFinishing()
                || host.foreground || host.controller == null) {
            result.show("Chưa sẵn sàng. Mở lại màn hình bán hàng, chờ tải khay rồi vào Quản lý.");
            return;
        }
        if (host.isBusy() || host.activeTransactionId != null || host.qrOrderId != null
                || host.mockReceived != 0 || host.autoArmSlot != 0 || host.selectedSlot != 0) {
            result.show("Đang chọn khay hoặc có phiên chưa kết thúc. Trở về màn hình bán hàng và hoàn tất phiên trước.");
            return;
        }
        if (probe.errorProgress != null) {
            if(probe.limitTarget<0 && host.probingBoard){ result.show("Đang kiểm tra bo."); return; }
            if(probe.limitTarget<0) {
                ProductCatalogClient.Flags f=ProductCatalogClient.readConfig(host);
                if(probe.limitTarget==-1 && (f==null || !f.cashMaintenance || f.unresolvedReview)){
                    result.show("Cần CASH_MAINTENANCE và không có giao dịch chờ đối soát."); return;
                }
            }
            ProductCatalogClient.Flags current = ProductCatalogClient.readConfig(host);
            if (probe.limitTarget!=-2 && (current == null || current.unresolvedReview || (!current.localOnly && !current.cashMaintenance))) {
                result.show("Cần LOCAL_ONLY hoặc bảo trì tiền mặt và không có giao dịch chờ đối soát.");
                return;
            }
        }
        host.probingBoard = true;
        if (!host.controller.probeBoard(probe, new VendController.BoardResult() {
            @Override public void show(String report) {
                host.probingBoard = false;
                result.show(report);
                if (host.foreground && !host.destroyed) host.refreshCheckout();
            }
        })) {
            host.probingBoard = false;
            result.show("Luồng UART đã dừng.");
        }
    }
}
