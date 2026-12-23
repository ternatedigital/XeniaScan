package id.xeniascan.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String ACTION_USB = "id.xeniascan.app.USB_PERMISSION";
    static final int BG = 0xFF0D1012, CARD = 0xFF161A1D, LINE = 0xFF2A3136, TEXT = 0xFFECEFF1, DIM = 0xFF98A2A9,
            NEEDLE = 0xFFFF5A36, ICE = 0xFFA9BECB, AMBER = 0xFFF2B84B, RED = 0xFFFF6F61, GREEN = 0xFF5CCB8F;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private interface Job { void run(ElmClient c) throws IOException; }

    private final ExecutorService worker = Executors.newSingleThreadExecutor(); // satu-satunya thread yang menyentuh adapter
    private volatile ElmClient client;
    private volatile boolean live, destroyed;
    private boolean connecting, demo, swept, relayout, usbLink;
    private Screen screen;
    private int scans; // scan yang sedang berjalan atau mengantre
    private String statusText = "Belum terhubung";
    private int statusColor = DIM;
    private FullScan lastScan; // hasil scan yang sedang tampil

    /** Hasil satu kali scan lengkap. */
    private static class FullScan {
        List<String> stored, pending;
        final Map<Pid, Double> sensors = new EnumMap<>(Pid.class);
        List<ElmClient.Module> modules; // null = tidak diperiksa
        String moduleError;
    }
    private static final int LIVE = 0, CODES = 1, INFO = 2, LAMPS = 3;
    private int tab;
    private Lamp.Data lampData = new Lamp.Data(); // diisi ulang tiap koneksi
    private final Map<Lamp, View[]> lampTiles = new EnumMap<>(Lamp.class);
    private static final int BULBS = 1, FUSES = 2;
    private int page; // 0 = tab biasa; halaman periksa bisa dibuka tanpa adapter
    private final Map<Checks.Bulb, Boolean> bulbs = new EnumMap<>(Checks.Bulb.class);
    private LinearLayout lampList;
    private String lampShown;
    private volatile int scanId; // naik setiap pindah layar, sehingga scan lama dibatalkan
    private volatile int liveGen; // menghentikan putaran lama saat pindah tab

    private TextView status, cutBtn;
    private View dot;
    private Button connectBtn, btBtn, demoBtn;
    private final TextView[] tabs = new TextView[4];
    private LinearLayout nav, content;
    private ScrollView scroll;
    private GaugeView gauge;
    private final Map<Pid, TextView> cells = new EnumMap<>(Pid.class);
    private final List<Pid> polls = new ArrayList<>();
    private String report = "";

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ctx, Intent i) {
            if (ACTION_USB.equals(i.getAction())) {
                // Izin dicek lewat UsbManager, bukan dari isi intent.
                UsbSerialDriver d = findDriver();
                if (d != null && usb().hasPermission(d.getDevice())) openUsb(d);
                else setStatus("Izin USB ditolak. Ketuk Hubungkan lalu pilih OK.", RED);
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction()) && usbLink
                    && (client != null || connecting) && findDriver() == null) {
                disconnect("Adapter USB dilepas.", RED);
            }
        }
    };

    // ---------------------------------------------------------------- siklus hidup

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        IntentFilter f = new IntentFilter(ACTION_USB);
        f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbReceiver, f);
        showTab(0);
    }

    /** Rotasi, layar terbagi, atau ukuran huruf berubah: susun ulang tanpa memutus adapter. */
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (scans > 0) { relayout = true; return; } // tunggu pemeriksaan modul selesai
        rebuild();
    }

    private void rebuild() {
        relayout = false;
        FullScan last = lastScan;
        int open = page;
        buildUi();
        if (last != null && client != null && tab == 1) {
            styleTabs(1);
            showScan(client, last);
        } else if (open != 0) showPage(open);
        else showTab(tab);
    }

    @Override protected void onResume() { super.onResume(); if (client != null && tab == LIVE) startLive(); else if (client != null && tab == LAMPS) startLamps(); }
    @Override protected void onPause() { live = false; super.onPause(); }

    @Override protected void onDestroy() {
        destroyed = true;
        live = false;
        unregisterReceiver(usbReceiver);
        final ElmClient c = client;
        client = null;
        if (c != null) worker.execute(new Runnable() { public void run() { c.close(); } });
        worker.shutdown();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- koneksi

    private UsbManager usb() { return (UsbManager) getSystemService(Context.USB_SERVICE); }

    private UsbSerialDriver findDriver() {
        List<UsbSerialDriver> l = UsbSerialProber.getDefaultProber().findAllDrivers(usb());
        return l.isEmpty() ? null : l.get(0);
    }

    private void onConnectClick() {
        if (client != null || connecting) return;
        UsbSerialDriver d = findDriver();
        if (d == null) {
            int n = usb().getDeviceList().size();
            setStatus(n == 0 ? "Tidak ada perangkat USB. Cek adapter OTG dan aktifkan OTG di pengaturan HP."
                    : "Perangkat USB terlihat, tetapi chip serialnya tidak dikenali.", RED);
            return;
        }
        UsbDevice dev = d.getDevice();
        if (usb().hasPermission(dev)) { openUsb(d); return; }
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        usb().requestPermission(dev, PendingIntent.getBroadcast(this, 0,
                new Intent(ACTION_USB).setPackage(getPackageName()), flags));
    }

    private void openUsb(UsbSerialDriver d) {
        if (connecting || client != null) return;
        UsbDeviceConnection conn = usb().openDevice(d.getDevice());
        if (conn == null) { setStatus("USB gagal dibuka. Cabut lalu pasang lagi adapternya.", RED); return; }
        try {
            demo = false;
            usbLink = true;
            start(new UsbIo(d.getPorts().get(0), conn));
        } catch (IOException e) {
            conn.close();
            setStatus("USB gagal dibuka: " + e.getMessage(), RED);
        }
    }

    private void onBluetoothClick() {
        if (client != null || connecting) return;
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
            return;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null) { setStatus("HP ini tidak punya Bluetooth.", RED); return; }
        try {
            if (!a.isEnabled()) { bluetoothSettings("Bluetooth masih mati. Nyalakan dulu, lalu kembali ke sini."); return; }
            final List<BluetoothDevice> devices = new ArrayList<>(a.getBondedDevices());
            if (devices.isEmpty()) {
                bluetoothSettings("Belum ada adapter yang dipasangkan. Pasangkan adapter OBD (PIN umumnya 1234 atau 0000), lalu kembali ke sini.");
                return;
            }
            String[] names = new String[devices.size()];
            for (int i = 0; i < names.length; i++) {
                String n = devices.get(i).getName();
                names[i] = n == null ? devices.get(i).getAddress() : n;
            }
            new AlertDialog.Builder(this).setTitle("Pilih adapter OBD")
                    .setItems(names, (d, i) -> {
                        if (client != null || connecting) return;
                        demo = false;
                        usbLink = false;
                        start(new BtIo(devices.get(i)));
                    })
                    .setNeutralButton("Pasangkan baru", (d, w) -> openBluetoothSettings())
                    .setNegativeButton("Batal", null).show();
        } catch (SecurityException e) { setStatus("Izin Bluetooth belum diberikan.", RED); }
    }

    private void bluetoothSettings(String why) {
        new AlertDialog.Builder(this).setMessage(why)
                .setPositiveButton("Buka pengaturan", (d, w) -> openBluetoothSettings())
                .setNegativeButton("Batal", null).show();
    }

    private void openBluetoothSettings() { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) onBluetoothClick();
        else setStatus("Izin Bluetooth ditolak. Aktifkan izin Perangkat sekitar di pengaturan aplikasi.", RED);
    }

    private void start(final ElmIo io) {
        connecting = true;
        connectBtn.setEnabled(false);
        demoBtn.setEnabled(false);
        btBtn.setEnabled(false);
        final ElmClient c = new ElmClient(io);
        worker.execute(new Runnable() { public void run() {
            String err = null;
            try {
                c.connect(new ElmClient.Progress() { public void step(final String t) {
                    ui(new Runnable() { public void run() { setStatus(t, AMBER); } });
                } });
            } catch (Exception e) { err = message(e); c.close(); }
            if (destroyed) c.close();
            final String error = err;
            ui(new Runnable() { public void run() {
                connecting = false;
                connectBtn.setEnabled(true);
                demoBtn.setEnabled(true);
                btBtn.setEnabled(true);
                report = header(c) + "\nLog adapter:\n" + c.log();
                if (error != null) { setStatus(error, RED); return; }
                client = c;
                swept = false;
                lampData = new Lamp.Data();
                setStatus((demo ? "Mode demo, bukan data mobil · " : "Terhubung · ") + c.protocolName(), demo ? AMBER : GREEN);
                showTab(tab);
            } });
        } });
    }

    private void disconnect(String why, int color) {
        live = false;
        final ElmClient c = client;
        client = null;
        scans = 0;
        if (c != null) {
            c.cancel = true;
            report = header(c) + "\nLog adapter:\n" + c.log();
            worker.execute(new Runnable() { public void run() { c.close(); } });
        }
        setStatus(why, color);
        showTab(tab);
    }

    /** Jalankan pekerjaan di thread adapter; kegagalan I/O memutus koneksi. */
    private void run(final Job job) {
        final ElmClient c = client;
        if (c == null || destroyed) return;
        worker.execute(new Runnable() { public void run() {
            if (client != c) return;
            try { job.run(c); }
            catch (final Exception e) {
                ui(new Runnable() { public void run() {
                    if (client == c) disconnect("Koneksi terputus: " + message(e), RED);
                } });
            }
        } });
    }

    private void ui(final Runnable r) {
        runOnUiThread(new Runnable() { public void run() { if (!destroyed) r.run(); } });
    }

    private static String message(Exception e) { return e.getMessage() == null ? e.toString() : e.getMessage(); }
    private String header(ElmClient c) {
        return "Xenia Scan 1.8" + (demo ? " (DATA DEMO)" : "") + "\nAdapter: " + c.version + "\nProtokol: " + c.protocolName() + "\n";
    }

    // ---------------------------------------------------------------- tab

    private void showTab(int t) {
        prepare(t);
        if (client == null) { showGuide(); enter(); return; }
        if (t == 0) { fit(1000); buildLive(); enter(); startLive(); }
        else if (t == 1) { note("Membaca kode dari ECU…"); readCodes(); }
        else if (t == INFO) { note("Membaca info kendaraan…"); readInfo(); }
        else { buildLamps(); enter(); startLamps(); }
    }

    /** Kosongkan layar dan batalkan pekerjaan milik layar sebelumnya. */
    private void prepare(int t) {
        tab = t;
        live = false;
        if (client != null) client.cancel = true;
        scanId++;
        lastScan = null;
        page = 0;
        styleTabs(t);
        fit(640);
        content.removeAllViews();
        scroll.scrollTo(0, 0);
        cells.clear();
        polls.clear();
        lampTiles.clear();
        gauge = null;
    }

    @Override public void onBackPressed() {
        if (page != 0 || (client != null && tab != LIVE)) showTab(page != 0 ? tab : LIVE);
        else super.onBackPressed();
    }

    private void showPage(int p) {
        prepare(tab);
        page = p;
        space(12);
        if (p == BULBS) buildBulbs(); else buildFuses();
        button(R.drawable.ic_codes, "Kembali", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) { showTab(tab); } });
    }

    private void pageButtons() {
        button(R.drawable.ic_lamp, "Cek bohlam", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) { showPage(BULBS); enter(); } });
        button(R.drawable.ic_fuse, "Panduan sekring", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) { showPage(FUSES); enter(); } });
    }

    private void buildBulbs() {
        content.addView(pad(text("Cek bohlam", 28, TEXT, true)));
        note("Nyalakan tiap lampu, lalu ketuk barisnya: sekali untuk Menyala, dua kali untuk Mati. Mobil diam dan rem tangan aktif.");
        LinearLayout g = group("Lampu");
        final StringBuilder sb = new StringBuilder("Xenia Scan: hasil cek bohlam (diisi manual)\n");
        for (final Checks.Bulb b : Checks.Bulb.values()) {
            final Boolean v = bulbs.get(b);
            String st = v == null ? "Belum dicek" : v ? "Menyala" : "Mati";
            if (g.getChildCount() > 0) line(g);
            LinearLayout row = new LinearLayout(this), t = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(12), 0, dp(12));
            t.setOrientation(LinearLayout.VERTICAL);
            t.addView(text(b.label, 15, TEXT, true));
            t.addView(text(b.how, 13, DIM, false));
            t.setPadding(0, 0, dp(12), 0);
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(text(st, 14, v == null ? DIM : v ? GREEN : RED, true));
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View w) {
                if (v == null) bulbs.put(b, true); else if (v) bulbs.put(b, false); else bulbs.remove(b);
                int y = scroll.getScrollY();
                showPage(BULBS);
                restoreScroll(y);
            } });
            g.addView(row);
            sb.append(b.label).append(": ").append(st).append('\n');
        }
        String advice = Checks.advice(bulbs);
        row(group("Hasil"), R.drawable.ic_lamp, "Saran", advice);
        space(12);
        if (bulbs.containsValue(false)) button(R.drawable.ic_fuse, "Panduan sekring", TEXT, BG, new View.OnClickListener() { public void onClick(View v) { showPage(FUSES); enter(); } });
        report = sb + "\n" + advice;
        shareButton();
    }

    private void restoreScroll(final int y) {
        scroll.post(new Runnable() { public void run() { scroll.scrollTo(0, y); } });
    }

    private void buildFuses() {
        content.addView(pad(text("Panduan sekring", 28, TEXT, true)));
        note("Aplikasi tidak bisa mendeteksi sekring putus. Pilih gejalanya untuk tahu sekring yang perlu dicek.");
        LinearLayout g = group("Gejala");
        for (final Checks.Fuse f : Checks.Fuse.values()) {
            if (g.getChildCount() > 0) line(g);
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(0, dp(12), 0, dp(12));
            t.addView(text(f.symptom, 15, TEXT, true));
            t.addView(text("Cek: " + f.names, 14, AMBER, false));
            g.addView(t);
        }
        note("Nama di atas yang umum dipakai dan bisa berbeda di mobil Anda. Ikuti gambar di tutup kotak sekring atau buku manual.");
        g = group("Cara mengecek");
        row(g, "1", "Matikan mesin, kontak OFF");
        row(g, "2", "Buka kotak sekring, biasanya di bawah dasbor dan di ruang mesin");
        row(g, "3", "Cabut dengan penjepit. Ganti kalau kawatnya putus atau gosong");
        row(g, "4", "Pakai ampere yang sama. Ampere lebih besar atau sambungan kawat bisa menyebabkan kebakaran");
        row(g, "5", "Kalau putus lagi, ada korsleting. Bawa ke bengkel");
        note("Jangan mengutak-atik sekring airbag sendiri.");
        space(12);
    }

    /** Pusatkan isi dengan lebar maksimum tertentu. */
    private void fit(int maxWidth) {
        int side = dp(screen.side(maxWidth));
        content.setPadding(side, 0, side, dp(24));
    }

    private void styleTabs(int t) {
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setTextColor(i == t ? TEXT : DIM);
            tabs[i].setSelected(i == t);
            tabs[i].getCompoundDrawables()[1].setTint(i == t ? TEXT : DIM);
        }
        nav.setVisibility(client == null ? View.GONE : View.VISIBLE);
        cutBtn.setVisibility(client == null ? View.GONE : View.VISIBLE);
    }

    private void showGuide() {
        space(16);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(64), dp(64));
        hp.setMargins(dp(20), 0, 0, dp(12));
        content.addView(chip(R.drawable.ic_info, NEEDLE, 64), hp);
        content.addView(pad(text("Periksa mesin Xenia Anda", 28, TEXT, true)));
        note("Sensor langsung dan kode error dari ECU, lewat adapter ELM327 USB atau Bluetooth.");
        space(20);
        connectBtn = button(R.drawable.ic_usb, "Hubungkan USB", TEXT, BG, new View.OnClickListener() { public void onClick(View v) { onConnectClick(); } });
        btBtn = button(R.drawable.ic_bt, "Hubungkan Bluetooth", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) { onBluetoothClick(); } });
        demoBtn = button(R.drawable.ic_play, "Coba demo", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) {
            if (!connecting && client == null) { demo = true; usbLink = false; start(new DemoIo(true)); }
        } });
        connectBtn.setEnabled(!connecting);
        demoBtn.setEnabled(!connecting);
        btBtn.setEnabled(!connecting);
        pageButtons();
        LinearLayout g = group("Persiapan");
        row(g, "1", "Pasang adapter ke soket OBD di bawah dasbor");
        row(g, "2", "Sambungkan lewat kabel OTG, atau pasangkan di pengaturan Bluetooth HP");
        row(g, "3", "Putar kunci kontak ke ON");
        note("Pakai saat mobil berhenti. ABS, airbag, dan immobilizer hanya bisa diperiksa bila mobil memakai CAN.");
    }

    private void buildLive() {
        boolean rpm = has(Pid.RPM);
        final LinearLayout page = content;
        LinearLayout right = page;
        if (screen.split) {
            LinearLayout cols = new LinearLayout(this), left = new LinearLayout(this);
            right = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            right.setOrientation(LinearLayout.VERTICAL);
            cols.addView(left, new LinearLayout.LayoutParams(0, -2, 45));
            cols.addView(right, new LinearLayout.LayoutParams(0, -2, 55));
            page.addView(cols);
            content = left; // pembantu di bawah selalu mengisi "content"
        }
        if (rpm) {
            gauge = new GaugeView(this, has(Pid.SPEED), dp(screen.gaugeMaxHeight));
            if (!swept) gauge.sweep(); // sekali per koneksi, seperti saat kontak ON
            swept = true;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(dp(16), dp(8), dp(16), 0);
            content.addView(gauge, p);
        }
        if (screen.stackKeys) sensors("Utama", Pid.ECT, Pid.VOLT, Pid.LOAD);
        else keyCards();
        button(R.drawable.ic_scan, "Scan mobil", TEXT, BG, new View.OnClickListener() { public void onClick(View v) { startScan(); } });
        content = right;
        sensors("Bahan bakar", Pid.STFT, Pid.LTFT, Pid.O2S1, Pid.O2S2, Pid.FUEL);
        sensors("Udara dan pengapian", Pid.TPS, Pid.MAP, Pid.MAF, Pid.IAT, Pid.TIMING);
        if (rpm) sensors("Riwayat", Pid.RUNTIME, Pid.MILDIST);
        else sensors("Riwayat", Pid.SPEED, Pid.RUNTIME, Pid.MILDIST);
        content = page;
        // RPM dibaca berselang-seling agar jarum tetap responsif di K-Line yang lambat.
        if (rpm && has(Pid.SPEED)) { polls.add(Pid.RPM); polls.add(Pid.SPEED); }
        for (Pid p : cells.keySet()) { if (rpm) polls.add(Pid.RPM); polls.add(p); }
        if (rpm && polls.isEmpty()) polls.add(Pid.RPM);
        if (polls.isEmpty()) note("ECU tidak menyediakan sensor yang dikenali.");
    }

    private void keyCards() {
        LinearLayout key = new LinearLayout(this);
        for (Pid p : new Pid[]{Pid.ECT, Pid.VOLT, Pid.LOAD}) {
            if (!has(p)) continue;
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            TextView v = text("–", 22, TEXT, true), l = text(p == Pid.ECT ? "Suhu air" : p == Pid.VOLT ? "Tegangan" : "Beban", 13, DIM, false);
            v.setGravity(Gravity.CENTER);
            l.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(36), dp(36));
            ip.setMargins(0, 0, 0, dp(8));
            b.setGravity(Gravity.CENTER);
            b.setBackground(panel());
            b.setPadding(0, dp(12), 0, dp(12));
            b.addView(chip(iconOf(p), ICE, 36), ip);
            b.addView(v, new LinearLayout.LayoutParams(-1, -2));
            b.addView(l, new LinearLayout.LayoutParams(-1, -2));
            cells.put(p, v);
            LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(0, -2, 1);
            kp.setMargins(dp(4), 0, dp(4), 0);
            key.addView(b, kp);
        }
        key.setPadding(dp(8), dp(12), dp(8), dp(4));
        content.addView(key);
    }

    private boolean has(Pid p) { return client.supported.contains(p.id); }

    private void sensors(String title, Pid... pids) {
        LinearLayout g = null;
        for (Pid p : pids) {
            if (!has(p)) continue;
            if (g == null) g = group(title);
            cells.put(p, row(g, iconOf(p), p.label, "–"));
        }
    }

    private void startLive() {
        if (live || polls.isEmpty()) return;
        live = true;
        pollOnce(new ArrayList<>(polls), 0, ++liveGen);
    }

    /** Satu sensor per giliran, supaya tugas lain bisa menyela. */
    private void pollOnce(final List<Pid> pids, final int i, final int gen) {
        run(new Job() { public void run(ElmClient c) throws IOException {
            if (!live || gen != liveGen) return;
            final Pid p = pids.get(i);
            final double v = p.value(c.pid(p.id));
            ui(new Runnable() { public void run() {
                TextView tv = cells.get(p);
                if (!live || gen != liveGen) return;
                if (gauge != null && p == Pid.RPM) gauge.setRpm(v);
                else if (gauge != null && p == Pid.SPEED) gauge.setSpeed(v);
                else if (tv != null) {
                    tv.setText((p.warn(v) ? "▲ " : "") + p.format(v) + " " + p.unit);
                    tv.setTextColor(p.warn(v) ? AMBER : TEXT);
                }
                pollOnce(pids, (i + 1) % pids.size(), gen);
            } });
        } });
    }

    // ---------------------------------------------------------------- lampu indikator

    private void buildLamps() {
        space(12);
        content.addView(pad(text("Indikator", 28, TEXT, true)));
        LinearLayout cluster = new LinearLayout(this);
        cluster.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable black = shape(0xFF050607, 18);
        black.setStroke(Math.max(1, dp(1) / 2), 0xFF2A3136);
        cluster.setBackground(black);
        cluster.setPadding(dp(4), dp(10), dp(4), dp(8));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.setMargins(dp(12), dp(8), dp(12), 0);
        content.addView(cluster, cp);

        int cols = screen.stackKeys ? 2 : 3;
        LinearLayout line = null;
        int n = 0;
        for (final Lamp l : Lamp.values()) {
            if (!l.readable) continue;
            if (n++ % cols == 0) {
                line = new LinearLayout(this);
                cluster.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            b.setPadding(0, dp(4), 0, dp(8));
            ImageView img = new ImageView(this);
            img.setPadding(dp(12), dp(12), dp(12), dp(12));
            TextView name = text(l.label, 13, TEXT, true), st = text("", 11, DIM, false);
            name.setGravity(Gravity.CENTER);
            st.setGravity(Gravity.CENTER);
            b.addView(img, new LinearLayout.LayoutParams(dp(68), dp(68)));
            b.addView(name);
            b.addView(st);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { explain(l); } });
            line.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
            lampTiles.put(l, new View[]{img, st});
        }
        loadService();
        lampList = new LinearLayout(this);
        lampList.setOrientation(LinearLayout.VERTICAL);
        lampShown = null;
        content.addView(lampList, new LinearLayout.LayoutParams(-1, -2));
        paintLamps();
        space(12);
        button(R.drawable.ic_scan, "Scan mobil", TEXT, BG, new View.OnClickListener() { public void onClick(View v) { startScan(); } });
        pageButtons();
        LinearLayout g = group("Hanya terlihat di panel mobil");
        for (final Lamp l : Lamp.values()) {
            if (l.readable) continue;
            lampRow(g, l, 0xFF7E8990, l.label, "Ketuk untuk artinya");
        }
        note("HP tidak bisa membaca status lampu di atas. Panel mobil selalu jadi acuan utama.");
    }

    private void lampRow(LinearLayout g, final Lamp l, int color, String title, String body) {
        if (g.getChildCount() > 0) line(g);
        LinearLayout r = new LinearLayout(this), t = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(11), 0, dp(11));
        ImageView img = new ImageView(this);
        img.setImageDrawable(icon(iconOf(l), color));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(34), dp(34));
        ip.setMargins(0, 0, dp(14), 0);
        r.addView(img, ip);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(text(title, 15, TEXT, true));
        t.addView(text(body, 13, DIM, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { explain(l); } });
        g.addView(r);
    }

    private void paintLamps() {
        List<Lamp> active = new ArrayList<>(), unknown = new ArrayList<>();
        for (Map.Entry<Lamp, View[]> e : lampTiles.entrySet()) {
            Lamp l = e.getKey();
            Lamp.State s = l.state(lampData);
            boolean on = s == Lamp.State.ON;
            if (on && l.warning()) active.add(l.red() ? 0 : active.size(), l);
            if (s == Lamp.State.UNKNOWN && l.warning()) unknown.add(l);
            int color = l.red() ? 0xFFFF4638 : 0xFFFFB21A;
            ImageView img = (ImageView) e.getValue()[0];
            img.setImageDrawable(icon(iconOf(l), on ? color : 0xFF30373B));
            img.setBackground(on ? glow(color) : null);
            img.setContentDescription(l.label + ": " + l.status(lampData));
            TextView st = (TextView) e.getValue()[1];
            st.setText(l.status(lampData));
            st.setTextColor(on ? color : DIM);
        }
        String key = active.toString() + unknown;
        if (key.equals(lampShown)) return; // susun ulang daftar hanya bila berubah
        lampShown = key;
        LinearLayout page = content;
        content = lampList;
        content.removeAllViews();
        LinearLayout g = group(active.isEmpty() ? "Status" : active.size() + " perlu perhatian");
        for (Lamp l : active) lampRow(g, l, l.red() ? 0xFFFF4638 : 0xFFFFB21A, l.meaning, l.action);
        if (active.isEmpty()) row(g, "Peringatan", unknown.isEmpty() ? "Tidak ada" : "Tidak ada yang terbaca");
        if (!unknown.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (Lamp l : unknown) names.append(names.length() == 0 ? "" : ", ").append(l.label);
            row(g, "Belum diketahui", names.toString());
        }
        content = page;
    }

    /** Cahaya lembut di belakang lampu yang menyala. */
    private GradientDrawable glow(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(dp(34));
        g.setColors(new int[]{(color & 0xFFFFFF) | 0x59000000, color & 0xFFFFFF});
        return g;
    }

    private void explain(Lamp l) {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(l.label)
                .setMessage((l.readable ? "Sekarang: " + l.status(lampData) + "\n\n" : "") + l.meaning + "\n\n" + l.action)
                .setPositiveButton("OK", null);
        if (l == Lamp.SERVICE) b.setNeutralButton("Atur tanggal servis", (d, w) -> pickServiceDate());
        b.show();
    }

    private void loadService() {
        long saved = getPreferences(MODE_PRIVATE).getLong("service", -1);
        lampData.serviceDaysAgo = saved < 0 ? -1 : (int) Math.max(0, Math.round((midnight(Calendar.getInstance()) - saved) / 86400000.0));
    }

    private static long midnight(Calendar c) {
        c.set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private void pickServiceDate() {
        Calendar now = Calendar.getInstance();
        DatePickerDialog d = new DatePickerDialog(this, (view, y, m, day) -> {
            Calendar c = Calendar.getInstance();
            c.set(y, m, day);
            getPreferences(MODE_PRIVATE).edit().putLong("service", midnight(c)).apply();
            loadService();
            if (tab == LAMPS && client != null) paintLamps();
        }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH));
        d.setTitle("Tanggal servis terakhir");
        d.getDatePicker().setMaxDate(now.getTimeInMillis());
        d.show();
    }

    private void startLamps() {
        if (live) return;
        live = true;
        pollLamps(++liveGen, 0);
    }

    /** Pedal dibaca tiap putaran; lampu lain cukup sekali tiap beberapa putaran. */
    private void pollLamps(final int gen, final int turn) {
        run(new Job() { public void run(ElmClient c) throws IOException {
            if (!live || gen != liveGen) return;
            final double pedal = read(c, c.supported.contains(Pid.PEDAL.id) ? Pid.PEDAL : Pid.TPS);
            final boolean full = turn % 8 == 0;
            final int[] mil = full ? c.pid(1) : null;
            final double ect = full ? read(c, Pid.ECT) : 0, rpm = full ? read(c, Pid.RPM) : 0, fuel = full ? read(c, Pid.FUEL) : 0;
            double v = full ? read(c, Pid.VOLT) : 0;
            if (Double.isNaN(v)) { // ECU tidak punya sensor tegangan: pakai ukuran adapter
                String s = c.voltage();
                try { if (s != null) v = Double.parseDouble(s); } catch (NumberFormatException ignored) { }
            }
            final double volt = v;
            ui(new Runnable() { public void run() {
                if (!live || gen != liveGen) return;
                lampData.setPedal(pedal);
                if (full) {
                    lampData.mil = mil;
                    lampData.ect = ect;
                    lampData.rpm = rpm;
                    lampData.fuel = fuel;
                    lampData.volt = volt;
                }
                paintLamps();
                content.postDelayed(new Runnable() { public void run() { if (live && gen == liveGen) pollLamps(gen, turn + 1); } }, 150);
            } });
        } });
    }

    private static double read(ElmClient c, Pid p) throws IOException {
        return c.supported.contains(p.id) ? p.value(c.pid(p.id)) : Double.NaN;
    }

    private static int iconOf(Lamp l) {
        switch (l) {
            case MIL: return R.drawable.lamp_mil;
            case TEMP: return R.drawable.lamp_temp;
            case BATT: return R.drawable.lamp_batt;
            case FUEL: return R.drawable.lamp_fuel;
            case ABS: return R.drawable.lamp_abs;
            case SRS: return R.drawable.lamp_srs;
            case IMMO: return R.drawable.lamp_immo;
            case PEDAL: return R.drawable.lamp_pedal;
            case OIL: return R.drawable.lamp_oil;
            case BRAKE: return R.drawable.lamp_brake;
            case PARK: return R.drawable.lamp_park;
            case PRESS: return R.drawable.lamp_press;
            case BELT: return R.drawable.lamp_belt;
            case SERVICE: return R.drawable.lamp_serv;
            default: return R.drawable.lamp_eps;
        }
    }

    private void readCodes() {
        final int id = scanId;
        run(new Job() { public void run(final ElmClient c) throws IOException {
            final int[] mil = c.pid(1);
            final List<String> stored = c.dtcs(3), pending = c.dtcs(7), perm = c.isCan() ? c.dtcs(10) : null;
            ui(new Runnable() { public void run() {
                if (tab != 1 || client != c || id != scanId) return; // layar sudah berganti, misalnya ke scan
                content.removeAllViews();
                StringBuilder sb = new StringBuilder(header(c));
                if (mil != null) {
                    boolean on = (mil[0] & 0x80) != 0;
                    int n = mil[0] & 0x7F;
                    space(12);
                    content.addView(pad(text(n == 0 ? "Tidak ada kode aktif" : n + " kode aktif", 28, TEXT, true)));
                    content.addView(pad(text("Lampu check engine " + (on ? "menyala" : "mati"), 15, on ? RED : GREEN, false)));
                    sb.append("Lampu check engine: ").append(on ? "NYALA" : "mati").append("\nKode menurut ECU: ").append(n).append('\n');
                }
                codes("Kode tersimpan", stored, sb, R.drawable.ic_codes, RED);
                codes("Kode tertunda", pending, sb, R.drawable.ic_codes, AMBER);
                if (perm != null) codes("Kode permanen", perm, sb, R.drawable.ic_codes, RED);
                space(12);
                button(R.drawable.ic_scan, "Scan mobil", TEXT, BG, new View.OnClickListener() { public void onClick(View v) { startScan(); } });
                button(R.drawable.ic_refresh, "Baca ulang kode mesin", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) { showTab(1); } });
                report = sb + "\nLog adapter:\n" + c.log();
                shareButton();
                button(R.drawable.ic_trash, "Hapus kode", BG, RED, new View.OnClickListener() { public void onClick(View v) { confirmClear(); } });
                enter();
            } });
        } });
    }

    /** Scan lengkap: kode mesin, sensor penting, lalu modul lain bila mobil memakai CAN 11-bit 500k. */
    private void startScan() {
        if (client == null) return;
        prepare(1);
        space(12);
        content.addView(pad(text("Sedang scan", 28, TEXT, true)));
        final TextView step = text("Membaca kode mesin…", 15, DIM, false);
        content.addView(pad(step));
        note(client.canScanModules() ? "Kunci ON, mobil diam. Bisa sampai satu menit." : "Kunci ON, mobil diam.");
        ProgressBar bar = new ProgressBar(this);
        bar.setIndeterminateTintList(ColorStateList.valueOf(NEEDLE));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(56));
        bp.setMargins(0, dp(40), 0, dp(24));
        content.addView(bar, bp);
        button(R.drawable.ic_codes, "Batalkan", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) { showTab(1); } });
        scans++;
        final int id = ++scanId;
        run(new Job() { public void run(final ElmClient c) throws IOException {
            final ElmClient.Progress progress = new ElmClient.Progress() { public void step(final String t) {
                ui(new Runnable() { public void run() { step.setText(t); } });
            } };
            final FullScan r = new FullScan();
            c.cancel = id != scanId; // batal bisa terjadi sebelum giliran pekerjaan ini
            if (!c.cancel) {
                r.stored = c.dtcs(3);
                r.pending = c.dtcs(7);
                progress.step("Memeriksa sensor penting…");
                for (Pid p : new Pid[]{Pid.ECT, Pid.VOLT, Pid.STFT, Pid.LTFT})
                    if (!c.cancel && c.supported.contains(p.id)) r.sensors.put(p, p.value(c.pid(p.id)));
                if (!c.cancel && c.canScanModules()) {
                    try { r.modules = c.scanModules(progress); }
                    catch (IOException e) { r.moduleError = message(e); }
                }
            }
            ui(new Runnable() { public void run() {
                if (client == c) scans--;
                if (client == c && id == scanId && tab == 1) {
                    if (relayout) { relayout = false; buildUi(); styleTabs(1); }
                    showScan(c, r);
                } else if (relayout && scans == 0) rebuild();
            } });
        } });
    }

    private void showScan(ElmClient c, FullScan r) {
        lastScan = r;
        lampData.scanned = true;
        lampData.modules = r.modules;
        fit(640);
        content.removeAllViews();
        StringBuilder sb = new StringBuilder(header(c));
        int n = (r.stored == null ? 0 : r.stored.size()) + (r.pending == null ? 0 : r.pending.size()), warn = 0;
        boolean complete = r.stored != null && r.modules != null, immo = false;
        if (r.modules != null) for (ElmClient.Module m : r.modules) {
            if (m.codes != null) n += m.codes.size();
            if (m.answered && m.codes == null) complete = false;
            if (m.name.startsWith("Immobilizer")) immo = true;
        }
        for (Map.Entry<Pid, Double> e : r.sensors.entrySet()) if (e.getKey().warn(e.getValue())) warn++;
        space(12);
        content.addView(pad(text(n == 0 ? "Tidak ada kode terbaca" : n + " kode ditemukan", 28, TEXT, true)));
        String sum = (warn == 0 ? "Sensor penting dalam batas" : warn + " sensor perlu dicek") + (complete ? "" : " · sebagian tidak bisa diperiksa");
        content.addView(pad(text(sum, 15, n > 0 || warn > 0 ? AMBER : complete ? GREEN : DIM, false)));
        sb.append("Hasil scan: ").append(n).append(" kode. ").append(sum).append('\n');

        codes("Mesin: kode tersimpan", r.stored, sb, R.drawable.ic_codes, RED);
        codes("Mesin: kode tertunda", r.pending, sb, R.drawable.ic_codes, AMBER);
        if (!r.sensors.isEmpty()) {
            LinearLayout g = group("Sensor penting");
            sb.append("\nSensor penting:\n");
            for (Map.Entry<Pid, Double> e : r.sensors.entrySet()) {
                Pid p = e.getKey();
                boolean w = p.warn(e.getValue());
                String val = (w ? "▲ " : "") + p.format(e.getValue()) + " " + p.unit;
                row(g, iconOf(p), p.label, val).setTextColor(w ? AMBER : TEXT);
                sb.append(p.label).append(": ").append(val).append('\n');
            }
        }
        if (r.modules == null) {
            LinearLayout g = group("ABS, airbag, immobilizer");
            row(g, R.drawable.ic_chip, "Status", "Tidak diperiksa");
            String why = r.moduleError != null ? "Pemeriksaan gagal: " + r.moduleError
                    : "Mobil ini memakai " + c.protocolName() + ". Modul lain hanya bisa diperiksa lewat CAN 11-bit 500k, "
                    + "jadi perlu scanner khusus Toyota/Daihatsu.";
            note(why);
            sb.append("\nModul lain tidak diperiksa. ").append(why).append('\n');
        } else {
            for (ElmClient.Module m : r.modules) {
                if (m.answered && m.codes != null) { codes(m.name, m.codes, sb, iconOf(m.name), m.codes.isEmpty() ? GREEN : AMBER); continue; }
                if (!m.answered) continue;
                row(group(m.name), iconOf(m.name), "Status", "Terhubung, kode tidak terbaca");
                sb.append('\n').append(m.name).append(": terhubung, kode tidak terbaca\n");
            }
            LinearLayout g = null;
            for (ElmClient.Module m : r.modules) {
                if (m.answered) continue;
                if (g == null) g = group("Tidak menjawab");
                row(g, iconOf(m.name), m.name, "–");
                sb.append('\n').append(m.name).append(": tidak menjawab\n");
            }
            if (!immo) {
                if (g == null) g = group("Tidak menjawab");
                row(g, R.drawable.ic_key, "Immobilizer", "Tidak teridentifikasi");
                sb.append("\nImmobilizer: tidak teridentifikasi\n");
            }
            note("Tidak menjawab bukan berarti normal: modul bisa tidak terpasang atau memakai jalur lain. "
                    + "Jangan membongkar airbag atau mengukur kabelnya sendiri.");
        }
        space(12);
        report = sb + "\nLog adapter:\n" + c.log();
        button(R.drawable.ic_scan, "Scan lagi", TEXT, BG, new View.OnClickListener() { public void onClick(View v) { startScan(); } });
        shareButton();
        enter();
    }

    private void codes(String title, List<String> l, StringBuilder sb, int icon, int color) {
        LinearLayout g = group(title);
        sb.append('\n').append(title).append(":\n");
        if (l == null || l.isEmpty()) {
            String s = l == null ? "ECU tidak menjawab permintaan ini." : "Tidak ada.";
            row(g, icon, s, "");
            sb.append(s).append('\n');
            return;
        }
        for (String code : l) {
            String[] d = DtcInfo.get(code);
            if (g.getChildCount() > 0) line(g);
            TextView id = text(code, 20, TEXT, true), name = text(d[0], 16, TEXT, false), fix = text(d[1], 14, DIM, false);
            LinearLayout h = new LinearLayout(this);
            h.setGravity(Gravity.CENTER_VERTICAL);
            h.setPadding(0, dp(14), 0, dp(6));
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(36), dp(36));
            ip.setMargins(0, 0, dp(12), 0);
            h.addView(chip(icon, color, 36), ip);
            h.addView(id);
            name.setPadding(0, dp(2), 0, dp(4));
            fix.setPadding(0, 0, 0, dp(14));
            g.addView(h); g.addView(name); g.addView(fix);
            sb.append(code).append(": ").append(d[0]).append(". ").append(d[1]).append('\n');
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle("Hapus semua kode?")
                .setMessage("Mesin harus mati dan kunci tetap ON. Kode, data freeze frame, dan status uji emisi akan hilang "
                        + "dan tidak bisa dikembalikan. Catat atau bagikan laporannya dulu. Kerusakannya sendiri tidak ikut diperbaiki.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (d, w) -> clearCodes())
                .show();
    }

    private void clearCodes() {
        run(new Job() { public void run(final ElmClient c) throws IOException {
            int[] rpm = c.pid(Pid.RPM.id);
            // Simulator selalu "hidup", jadi pemeriksaan ini hanya untuk mobil sungguhan.
            final boolean running = !demo && Pid.RPM.value(rpm) > 0;
            final boolean ok = !running && c.clearDtcs();
            ui(new Runnable() { public void run() {
                if (client != c) return;
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(running ? "Mesin masih hidup. Matikan mesin, putar kunci ke ON, lalu coba lagi."
                                : ok ? "ECU menerima perintah hapus. Kode akan muncul lagi bila kerusakannya masih ada."
                                : "ECU menolak atau tidak menjawab. Kode belum dihapus.")
                        .setPositiveButton("OK", null).show();
                if (ok) showTab(1);
            } });
        } });
    }

    private void readInfo() {
        run(new Job() { public void run(final ElmClient c) throws IOException {
            final String volt = c.voltage(), vin = c.vin();
            ui(new Runnable() { public void run() {
                if (tab != 2 || client != c) return;
                content.removeAllViews();
                String s = "Nomor rangka (VIN): " + (vin == null ? "tidak disediakan ECU" : vin)
                        + "\nTegangan di soket OBD: " + (volt == null ? "–" : volt + " V")
                        + "\nProtokol: " + c.protocolName() + "\nAdapter: " + c.version
                        + "\nJumlah PID didukung: " + c.supported.size();
                LinearLayout g = group("Kendaraan");
                row(g, R.drawable.ic_info, "Nomor rangka", vin == null ? "Tidak disediakan ECU" : vin);
                row(g, R.drawable.ic_batt, "Tegangan soket OBD", volt == null ? "–" : volt + " V");
                g = group("Koneksi");
                row(g, R.drawable.ic_wave, "Protokol", c.protocolName());
                row(g, R.drawable.ic_usb, "Adapter", c.version);
                row(g, R.drawable.ic_chip, "PID didukung", String.valueOf(c.supported.size()));
                space(12);
                report = header(c) + s + "\n\nLog adapter:\n" + c.log();
                shareButton();
                enter();
            } });
        } });
    }

    private void shareButton() {
        button(R.drawable.ic_share, "Bagikan laporan", CARD, TEXT, new View.OnClickListener() { public void onClick(View v) {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Laporan Xenia Scan").putExtra(Intent.EXTRA_TEXT, report), "Bagikan laporan"));
        } });
    }

    // ---------------------------------------------------------------- tampilan

    private void buildUi() {
        Configuration cfg = getResources().getConfiguration();
        screen = new Screen(cfg.screenWidthDp, cfg.screenHeightDp, cfg.fontScale);
        LinearLayout frame = new LinearLayout(this), root = new LinearLayout(this);
        frame.setBackgroundColor(BG);
        frame.setFitsSystemWindows(true);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        int hv = dp(screen.rail ? 2 : 10);
        head.setPadding(dp(20), hv, dp(8), hv);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(text("Xenia Scan", 18, TEXT, true));
        LinearLayout st = new LinearLayout(this);
        st.setGravity(Gravity.CENTER_VERTICAL);
        dot = new View(this);
        LinearLayout.LayoutParams dp8 = new LinearLayout.LayoutParams(dp(8), dp(8));
        dp8.setMargins(0, 0, dp(8), 0);
        st.addView(dot, dp8);
        status = text("", 13, DIM, false);
        st.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        names.addView(st, new LinearLayout.LayoutParams(-1, -2));
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        cutBtn = text("Putuskan", 14, TEXT, true);
        cutBtn.setGravity(Gravity.CENTER);
        cutBtn.setMinHeight(dp(48));
        cutBtn.setPadding(dp(12), 0, dp(12), 0);
        cutBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { disconnect("Terputus.", DIM); } });
        head.addView(cutBtn);
        root.addView(head);
        setStatus(statusText, statusColor);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(this);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        nav = new LinearLayout(this);
        nav.setBackgroundColor(CARD);
        nav.setOrientation(screen.rail ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        String[] labels = {"Data live", "Kode error", "Info", "Indikator"};
        int[] icons = {R.drawable.ic_live, R.drawable.ic_codes, R.drawable.ic_info, R.drawable.ic_lamp};
        int[] order = {LIVE, LAMPS, CODES, INFO};
        for (int i = 0; i < tabs.length; i++) {
            final int t = order[i];
            TextView b = text(labels[t], 12, DIM, true);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, dp(10), 0, dp(10));
            b.setCompoundDrawablesWithIntrinsicBounds(null, getDrawable(icons[t]).mutate(), null, null);
            b.setCompoundDrawablePadding(dp(4));
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showTab(t); } });
            tabs[t] = b;
            nav.addView(b, screen.rail ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (screen.rail) frame.addView(nav, new LinearLayout.LayoutParams(dp(Screen.RAIL), -1));
        else root.addView(nav);
        frame.addView(root, new LinearLayout.LayoutParams(0, -1, 1));
        setContentView(frame);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (medium) t.setTypeface(MEDIUM);
        return t;
    }

    private View pad(View v) { v.setPadding(dp(20), dp(4), dp(20), dp(4)); return v; }
    private void note(String s) { content.addView(pad(text(s, 15, DIM, false))); }
    private void space(int h) { content.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(h))); }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    /** Gradasi halus dan garis tepi tipis, supaya panel terlihat berlapis tanpa bayangan tebal. */
    private GradientDrawable panel() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF1D2327, 0xFF13171A});
        g.setCornerRadius(dp(16));
        g.setStroke(Math.max(1, dp(1) / 2), 0xFF313A40);
        return g;
    }

    private Drawable icon(int id, int color) {
        Drawable d = getDrawable(id).mutate();
        d.setTint(color);
        return d;
    }

    /** Ikon di dalam kotak membulat dengan rona warna yang sama. */
    private ImageView chip(int id, int color, int size) {
        ImageView v = new ImageView(this);
        v.setImageDrawable(icon(id, color));
        v.setBackground(shape((color & 0xFFFFFF) | 0x24000000, size / 3));
        int p = dp(size) / 5;
        v.setPadding(p, p, p, p);
        return v;
    }

    /** Isi layar muncul berurutan. Android mematikannya sendiri bila animasi sistem dinonaktifkan. */
    private void enter() {
        for (int i = 0; i < content.getChildCount(); i++) {
            View v = content.getChildAt(i);
            v.setAlpha(0);
            v.setTranslationY(dp(14));
            v.animate().alpha(1).translationY(0).setStartDelay(Math.min(i, 8) * 35L).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private static int iconOf(Pid p) {
        switch (p) {
            case ECT: case IAT: return R.drawable.ic_temp;
            case VOLT: return R.drawable.ic_batt;
            case STFT: case LTFT: return R.drawable.ic_trim;
            case O2S1: case O2S2: return R.drawable.ic_wave;
            case FUEL: return R.drawable.ic_fuel;
            case MAP: case MAF: return R.drawable.ic_air;
            case TIMING: return R.drawable.ic_bolt;
            case RUNTIME: return R.drawable.ic_clock;
            case MILDIST: case SPEED: return R.drawable.ic_road;
            default: return R.drawable.ic_live;
        }
    }

    private static int iconOf(String module) {
        if (module.startsWith("ABS")) return R.drawable.ic_abs;
        if (module.startsWith("Airbag")) return R.drawable.ic_airbag;
        if (module.startsWith("Immobilizer")) return R.drawable.ic_key;
        if (module.startsWith("Power")) return R.drawable.ic_steer;
        if (module.startsWith("Panel")) return R.drawable.ic_live;
        return R.drawable.ic_chip;
    }

    /** Judul kecil dengan panel di bawahnya; mengembalikan panel untuk diisi baris. */
    private LinearLayout group(String title) {
        TextView t = text(title, 14, DIM, true);
        t.setPadding(dp(20), dp(24), dp(20), dp(8));
        content.addView(t);
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(panel());
        b.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(12), 0, dp(12), dp(4));
        content.addView(b, p);
        return b;
    }

    private void line(LinearLayout g) {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        g.addView(v, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2)));
    }

    private TextView row(LinearLayout g, String label, String value) { return row(g, 0, label, value); }

    private TextView row(LinearLayout g, int icon, String label, String value) {
        if (g.getChildCount() > 0) line(g);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(icon == 0 ? 13 : 9), 0, dp(icon == 0 ? 13 : 9));
        TextView l = text(label, 15, DIM, false), v = text(value, 16, TEXT, true);
        boolean step = label.length() == 1; // baris bernomor: teks utama di kanan, rata kiri
        l.setPadding(0, 0, dp(16), 0);
        v.setGravity(step ? Gravity.START : Gravity.END);
        if (icon != 0) {
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(32), dp(32));
            ip.setMargins(0, 0, dp(12), 0);
            r.addView(chip(icon, ICE, 32), ip);
        }
        boolean wideLabel = label.length() > value.length(); // sisi yang panjang mendapat sisa ruang dan boleh turun baris
        r.addView(l, new LinearLayout.LayoutParams(wideLabel ? 0 : -2, -2, wideLabel ? 1 : 0));
        r.addView(v, new LinearLayout.LayoutParams(wideLabel ? -2 : 0, -2, wideLabel ? 0 : 1));
        g.addView(r);
        return v;
    }

    private Button button(int icon, String s, int fill, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(16);
        b.setTextColor(color);
        b.setTypeface(MEDIUM);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setCompoundDrawablesWithIntrinsicBounds(icon(icon, color), null, null, null);
        b.setPadding(dp(18), 0, dp(42), 0); // seimbangkan ikon agar teks tetap di tengah
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40808080), fill == CARD ? panel() : shape(fill, 16), null));
        b.setMinHeight(dp(52)); // tumbuh sendiri bila huruf besar
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(12), dp(5), dp(12), dp(5));
        content.addView(b, p);
        return b;
    }

    private void setStatus(String s, int color) {
        statusText = s;
        statusColor = color;
        status.setText(s);
        status.setTextColor(color == RED ? RED : DIM);
        dot.setBackground(shape(color, 4));
    }
}
