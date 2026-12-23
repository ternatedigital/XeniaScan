package id.xeniascan.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** Bahasa ELM327 + OBD2. Tidak bergantung pada Android. Pakai dari satu thread saja. */
class ElmClient {
    static final int[] BAUDS = {38400, 115200, 9600, 57600, 230400, 500000};
    static final String[] PROTOCOLS = {"Otomatis", "J1850 PWM", "J1850 VPW", "ISO 9141-2 (K-Line)",
            "KWP2000 5-baud (K-Line)", "KWP2000 fast (K-Line)", "CAN 11-bit 500k", "CAN 29-bit 500k",
            "CAN 11-bit 250k", "CAN 29-bit 250k"};

    interface Progress { void step(String text); }

    /** Satu pesan OBD utuh dari satu ECU; data[0] adalah mode + 0x40. */
    static class Msg {
        final String ecu; final int[] data;
        Msg(String ecu, int[] data) { this.ecu = ecu; this.data = data; }
    }

    private final ElmIo io;
    private final StringBuilder log = new StringBuilder();
    String version = "?";
    int protocol;
    final TreeSet<Integer> supported = new TreeSet<>();

    ElmClient(ElmIo io) { this.io = io; }

    String log() { synchronized (log) { return log.toString(); } }

    private void addLog(String s) {
        synchronized (log) {
            log.append(s).append('\n');
            if (log.length() > 40000) log.delete(0, 10000);
        }
    }

    boolean isCan() { return protocol >= 6; }
    String protocolName() { return protocol >= 0 && protocol < PROTOCOLS.length ? PROTOCOLS[protocol] : "Protokol " + protocol; }

    // ---------------------------------------------------------------- koneksi

    void connect(Progress p) throws IOException {
        p.step("Membuka koneksi ke adapter…");
        io.open();
        boolean found = false;
        for (int baud : BAUDS) {
            p.step(io.hasBaud() ? "Mencari adapter di " + baud + " baud…" : "Menghubungi adapter…");
            io.setBaud(baud);
            drain();
            io.write(new byte[]{'\r'});
            drain();
            String r = send("ATI", 1200);
            if (!r.toUpperCase(Locale.ROOT).contains("ELM")) r = send("ATZ", 2500);
            if (r.toUpperCase(Locale.ROOT).contains("ELM")) { found = true; break; }
            if (!io.hasBaud() && baud != BAUDS[0]) break; // Bluetooth: cukup dua percobaan
        }
        if (!found) throw new IOException("Adapter terbuka, tetapi tidak menjawab sebagai ELM327. "
                + "Kabel K-Line/KKL biasa (tanpa chip ELM327) tidak didukung.");
        version = clean(send("ATZ", 3000)).replace("\n", " ").trim();
        setup();

        // 0 = deteksi otomatis; sisanya untuk adapter kloning yang deteksinya kurang andal.
        for (int proto : new int[]{0, 5, 4, 3, 6, 7}) {
            p.step(proto == 0 ? "Mencari ECU (bisa 20 detik)…" : "Mencoba " + PROTOCOLS[proto] + "…");
            send("ATSP" + proto, 1000);
            String r = send("0100", proto == 0 ? 25000 : 12000);
            if (!clean(r).replace("\n", "").contains("4100")) continue;
            protocol = parseProtocol(send("ATDPN", 1000), proto);
            readSupported();
            if (!supported.isEmpty()) return;
        }
        throw new IOException("Adapter OK, tetapi ECU tidak menjawab. Pastikan kunci kontak ON dan "
                + "colokan OBD terpasang rapat. Mobil ini mungkin juga tidak mendukung OBD2 standar.");
    }

    private void setup() throws IOException {
        for (String c : new String[]{"ATE0", "ATL0", "ATS0", "ATH1", "ATAT1"}) send(c, 1000);
    }

    static int parseProtocol(String raw, int fallback) {
        String s = clean(raw).replace("\n", "").trim();
        if (s.length() == 2 && s.charAt(0) == 'A') s = s.substring(1);
        try { return Integer.parseInt(s, 16); } catch (NumberFormatException e) { return fallback; }
    }

    private void readSupported() throws IOException {
        supported.clear();
        for (int base = 0; base <= 0x40; base += 0x20) {
            if (base > 0 && !supported.contains(base)) break;
            for (Msg m : request(String.format(Locale.ROOT, "01%02X", base))) {
                if (m.data.length < 6 || m.data[0] != 0x41 || m.data[1] != base) continue;
                for (int i = 0; i < 32; i++)
                    if ((m.data[2 + i / 8] & (0x80 >> (i % 8))) != 0) supported.add(base + i + 1);
            }
        }
    }

    // ---------------------------------------------------------------- transport

    private void drain() throws IOException {
        byte[] b = new byte[4096];
        for (int i = 0; i < 20 && io.read(b, 80) > 0; i++) { /* buang sisa data */ }
    }

    String send(String cmd, int timeoutMs) throws IOException {
        io.write((cmd + "\r").getBytes("US-ASCII"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        long end = System.nanoTime() + timeoutMs * 1000000L;
        boolean done = false;
        while (!done && System.nanoTime() < end) {
            int n = io.read(buf, 200);
            for (int i = 0; i < n; i++) {
                if (buf[i] == '>') { done = true; break; }
                if (buf[i] != 0) out.write(buf[i]);
            }
        }
        if (!done) { // hentikan perintah yang menggantung agar jawabannya tidak tercampur
            io.write(new byte[]{'\r'});
            drain();
        }
        String r = out.toString("US-ASCII");
        if (r.startsWith(cmd)) r = r.substring(cmd.length()); // echo
        addLog("> " + cmd + "\n" + r.replace('\r', '\n').trim() + (done ? "" : " [timeout]"));
        return r;
    }

    List<Msg> request(String cmd) throws IOException { return parse(send(cmd, 6000), protocol); }

    // ---------------------------------------------------------------- parsing

    static String clean(String raw) {
        StringBuilder sb = new StringBuilder();
        String s = raw.toUpperCase(Locale.ROOT).replace("SEARCHING...", "\n")
                .replaceAll("BUS INIT: ?(\\.\\.\\.)?(OK)?", "\n");
        for (String line : s.split("[\\r\\n]+")) {
            line = line.replace(" ", "").trim();
            if (!line.isEmpty()) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /** Header selalu aktif (ATH1), jadi jawaban beberapa ECU bisa dipisahkan. */
    static List<Msg> parse(String raw, int protocol) {
        List<Msg> out = new ArrayList<>();
        boolean can = protocol >= 6;
        int hdr = can ? (protocol == 6 || protocol == 8 ? 3 : 8) : 6;
        Map<String, int[][]> partial = new LinkedHashMap<>(); // ecu -> {data, {terisi, urutan berikutnya}}
        for (String line : clean(raw).split("\n")) {
            if (line.length() <= hdr || !line.matches("[0-9A-F]+") || (line.length() - hdr) % 2 != 0) continue;
            String ecu = can ? line.substring(0, hdr) : line.substring(4, 6);
            int[] b = hex(line.substring(hdr));
            if (!can) {
                if (b.length >= 2) out.add(new Msg(ecu, java.util.Arrays.copyOf(b, b.length - 1))); // buang checksum
                continue;
            }
            int type = b[0] >> 4;
            if (type == 0) {
                int len = b[0] & 15;
                if (len > 0 && b.length > len) out.add(new Msg(ecu, java.util.Arrays.copyOfRange(b, 1, 1 + len)));
            } else if (type == 1 && b.length == 8) {
                int[] d = new int[((b[0] & 15) << 8) | b[1]];
                int n = Math.min(6, d.length);
                System.arraycopy(b, 2, d, 0, n);
                partial.put(ecu, new int[][]{d, {n, 1}});
            } else if (type == 2 && partial.containsKey(ecu)) {
                int[][] st = partial.get(ecu);
                if ((b[0] & 15) != st[1][1]) { partial.remove(ecu); continue; } // frame hilang
                int n = Math.min(b.length - 1, st[0].length - st[1][0]);
                System.arraycopy(b, 1, st[0], st[1][0], n);
                st[1][0] += n;
                st[1][1] = (st[1][1] + 1) & 15;
                if (st[1][0] == st[0].length) { out.add(new Msg(ecu, st[0])); partial.remove(ecu); }
            }
        }
        return out;
    }

    static int[] hex(String s) {
        int[] r = new int[s.length() / 2];
        for (int i = 0; i < r.length; i++) r[i] = Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return r;
    }

    // ---------------------------------------------------------------- fungsi OBD

    /** Data mode 01 tanpa dua byte pertama; null bila tidak dijawab. */
    int[] pid(int pid) throws IOException {
        for (Msg m : request(String.format(Locale.ROOT, "01%02X", pid)))
            if (m.data.length > 2 && m.data[0] == 0x41 && m.data[1] == pid)
                return java.util.Arrays.copyOfRange(m.data, 2, m.data.length);
        return null;
    }

    /** mode 3 = tersimpan, 7 = tertunda, 10 = permanen. Null berarti ECU tidak menjawab (bukan "bersih"). */
    List<String> dtcs(int mode) throws IOException {
        return decodeDtcs(request(String.format(Locale.ROOT, "%02X", mode)), mode, isCan());
    }

    static List<String> decodeDtcs(List<Msg> msgs, int mode, boolean can) {
        List<String> codes = null;
        for (Msg m : msgs) {
            if (m.data[0] != 0x40 + mode) continue;
            if (codes == null) codes = new ArrayList<>();
            for (int i = can ? 2 : 1; i + 1 < m.data.length; i += 2) {
                int a = m.data[i], b = m.data[i + 1];
                if (a == 0 && b == 0) continue;
                String c = dtc(a, b);
                if (!codes.contains(c)) codes.add(c);
            }
        }
        return codes;
    }

    static String dtc(int a, int b) {
        return String.format(Locale.ROOT, "%c%X%X%02X", "PCBU".charAt(a >> 6), (a >> 4) & 3, a & 15, b);
    }

    boolean clearDtcs() throws IOException {
        for (Msg m : request("04")) if (m.data[0] == 0x44) return true;
        return false;
    }

    String vin() throws IOException {
        StringBuilder sb = new StringBuilder();
        String ecu = null;
        for (Msg m : request("0902")) {
            if (m.data.length < 4 || m.data[0] != 0x49 || m.data[1] != 2) continue;
            if (ecu == null) ecu = m.ecu;
            if (!ecu.equals(m.ecu)) continue;
            for (int i = 3; i < m.data.length; i++)
                if (m.data[i] >= 0x30 && m.data[i] <= 0x5A) sb.append((char) m.data[i]);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    String voltage() throws IOException {
        String v = clean(send("ATRV", 1500)).replace("\n", "");
        return v.matches("[0-9.]+V?") ? v.replace("V", "") : null;
    }

    // ---------------------------------------------------------------- modul selain mesin (hanya baca)

    static class Module {
        final int address; final String name; final boolean answered; final List<String> codes;
        /** codes null = menjawab, tetapi daftar kodenya tidak bisa dibaca. */
        Module(int address, String name, boolean answered, List<String> codes) {
            this.address = address; this.name = name; this.answered = answered; this.codes = codes;
        }
    }

    /** Alamat yang lazim di Toyota/Daihatsu; belum diverifikasi untuk tiap tahun Xenia. */
    private static final Object[][] KNOWN = {{0x7B0, "ABS / VSC"}, {0x780, "Airbag (SRS)"},
            {0x7A1, "Power steering (EPS)"}, {0x7C0, "Panel instrumen"}, {0x7E1, "Transmisi"}};

    volatile boolean cancel;

    boolean canScanModules() { return protocol == 6; }

    /**
     * Mencari modul di CAN 11-bit (jawaban = alamat + 8) dan membaca kodenya.
     * Hanya memakai layanan baca: 3E (tester present), 19 02 (UDS), 18 00 (KWP). Tidak ada hapus atau tulis.
     */
    List<Module> scanModules(Progress p) throws IOException {
        List<Module> out = new ArrayList<>();
        try {
            send("ATAT0", 1000);
            if (send("ATCRA7B8", 1000).contains("?") || send("ATFCSH7B0", 1000).contains("?"))
                throw new IOException("adapter ini tidak mendukung pengalamatan modul (butuh ELM327 v1.4 ke atas yang lengkap)");
            send("ATFCSD300000", 1000);
            send("ATFCSM1", 1000);
            for (Object[] k : KNOWN) {
                if (cancel) return out;
                p.step("Memeriksa " + k[1] + "…");
                Module m = probe((Integer) k[0], (String) k[1]);
                out.add(m != null ? m : new Module((Integer) k[0], (String) k[1], false, null));
            }
            for (int a = 0x700; a < 0x7E0; a++) {
                if ((a & 8) != 0 || a == 0x750 || a == 0x7B0 || a == 0x780 || a == 0x7A1 || a == 0x7C0) continue;
                if (cancel) return out;
                if ((a & 7) == 0) p.step("Mencari modul lain… " + (a - 0x700) * 100 / 0xE0 + "%");
                Module m = probe(a, null);
                if (m != null) out.add(m);
            }
            return out;
        } finally { // kembalikan adapter ke mode mesin, apa pun pengaturan yang sempat berubah
            send("ATZ", 3000);
            setup();
            send("ATSP" + protocol, 1000);
            send("0100", 6000);
        }
    }

    private Module probe(int address, String name) throws IOException {
        String tx = String.format(Locale.ROOT, "%03X", address);
        send("ATSH" + tx, 1000);
        send("ATCRA" + String.format(Locale.ROOT, "%03X", address + 8), 1000);
        send("ATFCSH" + tx, 1000);
        send("ATST19", 1000);
        if (request("3E00").isEmpty()) return null;
        send("ATSTFF", 1000);
        List<String> codes = moduleCodes(request("19020D"));
        if (codes == null) codes = moduleCodes(request("1800FF00"));
        if (name == null) {
            name = "Modul " + tx;
            // B2790–B2799 adalah kelompok kode immobilizer Toyota.
            if (codes != null) for (String c : codes) if (c.startsWith("B279")) name = "Immobilizer (" + tx + ")";
        }
        return new Module(address, name, true, codes);
    }

    static List<String> moduleCodes(List<Msg> msgs) {
        for (Msg m : msgs) {
            int[] d = m.data;
            boolean uds = d.length >= 3 && d[0] == 0x59 && d[1] == 2, kwp = d.length >= 2 && d[0] == 0x58;
            if (!uds && !kwp) continue;
            List<String> codes = new ArrayList<>();
            int step = uds ? 4 : 3;
            for (int i = uds ? 3 : 2; i + step <= d.length; i += step) {
                int st = d[i + step - 1];
                if ((st & (uds ? 0x0D : 0x60)) == 0 || (d[i] == 0 && d[i + 1] == 0)) continue;
                String c = dtc(d[i], d[i + 1]);
                if (!codes.contains(c)) codes.add(c);
            }
            return codes;
        }
        return null;
    }

    void close() { io.close(); }
}
