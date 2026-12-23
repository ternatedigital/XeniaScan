package id.xeniascan.app;

import java.nio.charset.Charset;
import java.util.Locale;

/** Simulator ELM327 untuk mencoba aplikasi tanpa mobil. */
class DemoIo implements ElmIo {
    private final boolean can;
    private byte[] out = new byte[0];
    private int baud, tick;
    private boolean cleared, searched;
    private String target = "7DF";

    DemoIo(boolean can) { this.can = can; }

    @Override public void open() { }
    @Override public boolean hasBaud() { return true; }
    @Override public void setBaud(int b) { baud = b; }
    @Override public void close() { }

    @Override public void write(byte[] data) {
        String c = new String(data, Charset.forName("US-ASCII")).trim().toUpperCase(Locale.ROOT);
        String r = baud != 38400 ? "\u0001\u0002" : c.isEmpty() ? "?\r\r>" : answer(c) + "\r\r>";
        out = r.getBytes(Charset.forName("US-ASCII"));
    }

    @Override public int read(byte[] buf, int timeoutMs) {
        int n = Math.min(out.length, 7); // dipotong-potong seperti USB sungguhan
        System.arraycopy(out, 0, buf, 0, n);
        out = java.util.Arrays.copyOfRange(out, n, out.length);
        return n;
    }

    private String answer(String c) {
        if (c.equals("ATZ")) target = "7DF";
        if (c.startsWith("ATSH")) target = c.substring(4);
        if (can && !c.startsWith("AT") && !target.equals("7DF")) return module(c);
        if (c.equals("ATZ") || c.equals("ATI")) return "ELM327 v1.5 (DEMO)";
        if (c.equals("ATRV")) return "13.9V";
        if (c.equals("ATDPN")) return can ? "A6" : "A3";
        if (c.startsWith("AT")) return "OK";
        if (c.equals("03")) return can ? (cleared ? f("4300") : f("430201710301"))
                : (cleared ? f("43000000000000") : f("43017103010000"));
        if (c.equals("07")) return can ? f(cleared ? "4700" : "47010420") : f(cleared ? "47000000000000" : "47042000000000");
        if (c.equals("04")) { cleared = true; return f("44"); }
        if (c.equals("0902")) return can
                ? "7E8101449020144454D\r7E8214F303030303030\r7E82230303030303031"
                : f("49020100000044") + "\r" + f("490202454D4F30") + "\r" + f("49020330303030")
                    + "\r" + f("49020430303030") + "\r" + f("49020530303031");
        if (c.equals("0100")) {
            String p = searched ? "" : can ? "SEARCHING...\r" : "BUS INIT: ...OK\r";
            searched = true;
            return p + f("4100BE3FB813");
        }
        if (c.equals("0120")) return f("412080020001");
        if (c.equals("0140")) return f("414040800000");
        if (c.equals("0101")) return f(cleared ? "410100076500" : "410182076500");
        if (!c.startsWith("01")) return "NO DATA";
        double w = Math.sin(tick++ / 25.0);
        switch (Integer.parseInt(c.substring(2), 16)) {
            case 0x04: return v(c, 70 + (int) (15 * w));
            case 0x05: return v(c, 128);
            case 0x06: return v(c, 134 + (int) (6 * w));
            case 0x07: return v(c, 156);
            case 0x0B: return v(c, 36 + (int) (6 * w));
            case 0x0C: { int r = (int) (4 * (1100 + 350 * w)); return f("410C" + h(r >> 8) + h(r & 255)); }
            case 0x0D: return v(c, 0);
            case 0x0E: return v(c, 148 + (int) (8 * w));
            case 0x0F: return v(c, 74);
            case 0x10: return f("41100140");
            case 0x11: return v(c, 38 + (int) (10 * w));
            case 0x14: return f("4114" + h(90 + (int) (70 * w)) + "80");
            case 0x15: return f("4115" + h(130) + "FF");
            case 0x1F: return f("411F0" + "1A4");
            case 0x21: return f("4121002A");
            case 0x2F: return v(c, 140);
            case 0x49: return v(c, 40 + (int) Math.max(0, 90 * Math.sin(tick / 9.0)));
            case 0x42: return f("41423600");
            default: return "NO DATA";
        }
    }

    private String module(String c) {
        boolean abs = target.equals("7B0"), srs = target.equals("780"), immo = target.equals("740");
        if (!abs && !srs && !immo) return "NO DATA";
        String rx = String.format(Locale.ROOT, "%03X", Integer.parseInt(target, 16) + 8);
        if (c.equals("3E00")) return rx + "027E000000000000";
        if (srs) return rx + (c.equals("19020D") ? "035902FF00000000" : "037F181100000000");
        if (immo) return rx + (c.equals("19020D") ? "037F191100000000" : "055801A799600000");
        // ABS: C0200 terkonfirmasi, C0210 belum pernah diuji (harus diabaikan)
        return c.equals("19020D") ? rx + "100B5902FF420000\r" + rx + "2108421000500000" : "NO DATA";
    }

    private static String h(int b) { return String.format(Locale.ROOT, "%02X", b & 255); }
    private String v(String cmd, int val) { return f("41" + cmd.substring(2) + h(val)); }

    /** Bungkus payload dengan header bus (dan checksum pada K-Line). */
    private String f(String payload) {
        if (can) {
            StringBuilder s = new StringBuilder("7E8" + h(payload.length() / 2) + payload);
            while (s.length() < 19) s.append("00");
            return s.toString();
        }
        int sum = 0x48 + 0x6B + 0x10;
        for (int b : ElmClient.hex(payload)) sum += b;
        return "486B10" + payload + h(sum);
    }
}
