package id.xeniascan.app;

import java.util.List;

/** Lampu indikator panel: arti, tindakan, dan status yang bisa disimpulkan dari OBD. */
enum Lamp {
    MIL("Mesin", true, "Ada gangguan pada mesin atau emisi.",
            "Menyala tetap: scan mobil dan periksa secepatnya. Berkedip: kurangi gas dan berhenti di tempat aman."),
    TEMP("Suhu", true, "Mesin terlalu panas.",
            "Menepi dan matikan mesin. Jangan membuka tutup radiator saat panas. Tunggu dingin sebelum memeriksa air."),
    BATT("Aki", true, "Pengisian aki lemah atau aki kurang daya.",
            "Matikan AC, audio, dan lampu yang tidak perlu, lalu ke bengkel. Mobil bisa mogok saat daya aki habis."),
    FUEL("Bensin", true, "Bensin hampir habis.", "Segera isi bensin."),
    ABS("ABS", true, "Sistem ABS terganggu. Rem biasa umumnya tetap bekerja, tetapi roda bisa mengunci saat rem mendadak.",
            "Jaga jarak dan periksakan ke bengkel. Kalau lampu rem ikut menyala, jangan lanjutkan perjalanan."),
    SRS("Airbag", true, "Sistem airbag terganggu. Airbag mungkin tidak mengembang saat tabrakan.",
            "Periksakan ke bengkel. Jangan membongkar airbag atau soketnya sendiri."),
    IMMO("Kunci", true, "Kunci tidak dikenali atau sistem immobilizer terganggu.",
            "Jauhkan kunci lain dan coba kunci cadangan."),
    PEDAL("Pedal", true, "Menyala saat pedal gas diinjak. Angkanya besar injakan dari posisi lepas.",
            "Rem dan kopling tidak ikut terbaca, karena datanya tidak tersedia lewat OBD standar."),
    SERVICE("Servis", true, "Sudah waktunya servis berkala, dihitung dari tanggal servis yang Anda isi. Lampu kunci pas di mobil dihitung sendiri oleh mobil, jadi bisa menyala di waktu berbeda.",
            "Servis dan ganti oli tiap 6 bulan atau 10.000 km, mana yang lebih dulu. Kilometer tidak terbaca oleh aplikasi. Setelah servis, perbarui tanggalnya dan minta bengkel mereset lampu di mobil."),
    OIL("Tekanan oli", false, "Teko oli merah: tekanan oli mesin turun.",
            "Menepi dan matikan mesin segera. Jangan dihidupkan lagi sebelum oli dan penyebabnya diperiksa."),
    BRAKE("Minyak / sistem rem", false, "Minyak rem kurang atau sistem rem terganggu. Di sebagian mobil, lampu ini juga menyala saat rem tangan aktif.",
            "Pastikan rem tangan lepas. Kalau tetap menyala, jangan jalankan mobil dan periksa sistem rem."),
    PARK("Rem parkir", false, "Rem parkir (rem tangan) masih aktif.", "Lepaskan rem tangan sebelum mobil berjalan."),
    PRESS("Injak pedal rem", false, "Pedal rem perlu diinjak, misalnya sebelum memindahkan tuas matic. Tidak ada di semua tipe.",
            "Injak pedal rem, lalu pindahkan tuas atau hidupkan mesin."),
    BELT("Sabuk pengaman", false, "Sabuk pengaman belum terpasang.", "Pasang sabuk pengaman sebelum jalan."),
    EPS("Power steering", false, "Bantuan setir listrik terganggu. Setir bisa terasa berat.",
            "Kurangi kecepatan, menepi di tempat aman, dan periksakan ke bengkel.");

    static final int SERVICE_DAYS = 182; // sekitar 6 bulan

    /** ON = perlu perhatian, OFF = normal, UNKNOWN = tidak ada data (bukan berarti normal). */
    enum State { ON, OFF, UNKNOWN }

    final String label, meaning, action;
    final boolean readable;

    Lamp(String label, boolean readable, String meaning, String action) {
        this.label = label; this.readable = readable; this.meaning = meaning; this.action = action;
    }

    /** Data terakhir; NaN atau null berarti tidak tersedia. */
    static class Data {
        int[] mil;
        double ect = Double.NaN, rpm = Double.NaN, volt = Double.NaN, fuel = Double.NaN;
        double pedal = Double.NaN, pedalRest = Double.NaN; // posisi lepas = nilai terendah yang pernah terbaca
        boolean scanned;
        int serviceDaysAgo = -1; // -1 = tanggal servis belum diisi
        List<ElmClient.Module> modules;

        void setPedal(double v) {
            pedal = v;
            if (!Double.isNaN(v) && !(v >= pedalRest)) pedalRest = v;
        }

        /** Injakan 0-100 dari posisi lepas; NaN bila tidak tersedia. */
        double pressed() { return Double.isNaN(pedal) ? Double.NaN : (pedal - pedalRest) * 100 / Math.max(1, 100 - pedalRest); }
    }

    State state(Data d) {
        switch (this) {
            case MIL: return d.mil == null || d.mil.length == 0 ? State.UNKNOWN : on((d.mil[0] & 0x80) != 0);
            case TEMP: return Double.isNaN(d.ect) ? State.UNKNOWN : on(d.ect >= 105);
            case BATT: return Double.isNaN(d.volt) ? State.UNKNOWN : on(d.volt > 15.2 || d.volt < (d.rpm > 400 ? 12.8 : 11.8));
            case FUEL: return Double.isNaN(d.fuel) ? State.UNKNOWN : on(d.fuel <= 12);
            case SERVICE: return d.serviceDaysAgo < 0 ? State.UNKNOWN : on(d.serviceDaysAgo >= SERVICE_DAYS);
            case PEDAL: return Double.isNaN(d.pressed()) ? State.UNKNOWN : on(d.pressed() >= 4);
            case ABS: return module(d, "ABS");
            case SRS: return module(d, "Airbag");
            case IMMO: return module(d, "Immobilizer");
            default: return State.UNKNOWN;
        }
    }

    /** Teks status; membedakan pembacaan langsung, perkiraan sensor, dan hasil scan. */
    String status(Data d) {
        State s = state(d);
        switch (this) {
            case MIL: return s == State.UNKNOWN ? "Tidak terbaca" : s == State.ON ? "Menyala" : "Mati";
            case TEMP: return s == State.UNKNOWN ? "Tidak tersedia" : Math.round(d.ect) + " °C";
            case BATT: return s == State.UNKNOWN ? "Tidak tersedia" : Pid.VOLT.format(d.volt) + " V";
            case FUEL: return s == State.UNKNOWN ? "Tidak tersedia" : Math.round(d.fuel) + " %";
            case SERVICE: return s == State.UNKNOWN ? "Atur tanggal" : s == State.ON ? "Waktunya servis" : (SERVICE_DAYS - d.serviceDaysAgo) + " hari lagi";
            case PEDAL: return s == State.UNKNOWN ? "Tidak tersedia" : "Gas " + Math.round(d.pressed()) + " %";
            default:
                if (s == State.ON) return "Ada kode";
                if (s == State.OFF) return "Tidak ada kode";
                return d.scanned ? "Tidak terbaca" : "Belum discan";
        }
    }

    boolean red() { return this == TEMP || this == BATT || this == SRS || this == OIL || this == BRAKE || this == PARK || this == BELT; }

    /** Pedal hanya informasi, bukan peringatan. */
    boolean warning() { return readable && this != PEDAL; }

    private static State on(boolean b) { return b ? State.ON : State.OFF; }

    private static State module(Data d, String prefix) {
        if (d.modules != null) for (ElmClient.Module m : d.modules)
            if (m.name.startsWith(prefix)) return m.codes == null ? State.UNKNOWN : on(!m.codes.isEmpty());
        return State.UNKNOWN;
    }
}
