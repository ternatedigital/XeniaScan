package id.xeniascan.app;

import java.util.Locale;

/** Sensor mode 01 yang ditampilkan; rumus sesuai SAE J1979. */
enum Pid {
    RPM(0x0C, "Putaran mesin", "rpm", 2, 0),
    SPEED(0x0D, "Kecepatan", "km/j", 1, 0),
    ECT(0x05, "Suhu air radiator", "°C", 1, 0),
    LOAD(0x04, "Beban mesin", "%", 1, 0),
    TPS(0x11, "Bukaan gas", "%", 1, 0),
    MAP(0x0B, "Tekanan intake (MAP)", "kPa", 1, 0),
    MAF(0x10, "Aliran udara (MAF)", "g/s", 2, 1),
    IAT(0x0F, "Suhu udara masuk", "°C", 1, 0),
    TIMING(0x0E, "Timing pengapian", "°", 1, 1),
    STFT(0x06, "Fuel trim pendek", "%", 1, 1),
    LTFT(0x07, "Fuel trim panjang", "%", 1, 1),
    O2S1(0x14, "Sensor O2 depan", "V", 1, 2),
    O2S2(0x15, "Sensor O2 belakang", "V", 1, 2),
    VOLT(0x42, "Tegangan ECU", "V", 2, 1),
    FUEL(0x2F, "Isi bensin", "%", 1, 0),
    RUNTIME(0x1F, "Lama mesin hidup", "mnt", 2, 0),
    MILDIST(0x21, "Jarak sejak MIL nyala", "km", 2, 0),
    PEDAL(0x49, "Pedal gas", "%", 1, 0);

    final int id, bytes, decimals; final String label, unit;

    Pid(int id, String label, String unit, int bytes, int decimals) {
        this.id = id; this.label = label; this.unit = unit; this.bytes = bytes; this.decimals = decimals;
    }

    /** NaN bila data kurang panjang. */
    double value(int[] d) {
        if (d == null || d.length < bytes) return Double.NaN;
        int a = d[0], w = bytes > 1 ? a * 256 + d[1] : a;
        switch (this) {
            case RPM: return w / 4.0;
            case ECT: case IAT: return a - 40;
            case LOAD: case TPS: case FUEL: case PEDAL: return a * 100 / 255.0;
            case MAF: return w / 100.0;
            case TIMING: return a / 2.0 - 64;
            case STFT: case LTFT: return a / 1.28 - 100;
            case O2S1: case O2S2: return a / 200.0;
            case VOLT: return w / 1000.0;
            case RUNTIME: return w / 60;
            default: return w;
        }
    }

    boolean warn(double v) {
        switch (this) {
            case ECT: return v >= 105;
            case STFT: case LTFT: return Math.abs(v) >= 20;
            case VOLT: return v < 11.5 || v > 15.2;
            default: return false;
        }
    }

    String format(double v) { return Double.isNaN(v) ? "–" : String.format(Locale.ROOT, "%." + decimals + "f", v); }
}
