package id.xeniascan.app;

import java.util.Map;

/** Pemeriksaan yang dilakukan pengguna sendiri; tidak ada datanya di OBD. */
final class Checks {
    enum Bulb {
        SMALL("Lampu kecil", "Putar saklar lampu satu tingkat. Lihat depan dan belakang."),
        LOW("Lampu depan dekat", "Nyalakan lampu utama. Lihat kiri dan kanan."),
        HIGH("Lampu jauh", "Dorong tuas lampu ke posisi jauh."),
        LEFT("Sein kiri", "Lihat depan, samping, dan belakang. Kedipan lebih cepat dari biasa sering berarti ada bohlam mati."),
        RIGHT("Sein kanan", "Lihat depan, samping, dan belakang."),
        HAZARD("Lampu hazard", "Tekan tombol segitiga. Semua sein harus berkedip."),
        BRAKE("Lampu rem", "Injak pedal rem. Minta bantuan orang lain, atau lihat pantulannya di tembok."),
        REVERSE("Lampu mundur", "Mesin mati, kontak ON, rem diinjak dan rem tangan aktif, lalu masukkan gigi R."),
        PLATE("Lampu plat nomor", "Nyalakan lampu kecil, lalu lihat plat belakang."),
        FOG("Lampu kabut", "Kalau ada di tipe mobil Anda."),
        CABIN("Lampu kabin", "Nyalakan saklarnya, lalu coba buka pintu.");
        final String label, how;
        Bulb(String label, String how) { this.label = label; this.how = how; }
    }

    enum Fuse {
        LIGHTS("Lampu depan, rem, atau sein mati", "HEAD, TAIL, STOP, TURN, HAZ"),
        HORN("Klakson mati", "HORN"),
        POWER("Audio atau soket charger mati", "ACC, RADIO, CIG"),
        WIPER("Wiper atau penyemprot kaca mati", "WIPER, WASHER"),
        WINDOW("Kaca pintu atau kunci sentral mati", "POWER, D/L"),
        FAN("Kipas radiator mati, suhu naik", "FAN. Matikan mesin, jangan lanjutkan perjalanan."),
        AC("AC tidak dingin atau blower mati", "A/C, HTR"),
        OBD("Soket OBD tidak ada daya", "OBD"),
        METER("Panel meter mati", "METER, GAUGE"),
        ENGINE("Mesin tidak mau hidup", "EFI, IGN, ST");
        final String symptom, names;
        Fuse(String symptom, String names) { this.symptom = symptom; this.names = names; }
    }

    /** Saran dari hasil cek; nilai true = menyala, false = mati. */
    static String advice(Map<Bulb, Boolean> r) {
        int dead = 0;
        for (Boolean b : r.values()) if (!b) dead++;
        if (dead == 0) return r.size() == Bulb.values().length ? "Semua lampu menyala." : r.isEmpty() ? "Belum ada yang dicek." : "Belum ada lampu mati. Lanjutkan yang belum dicek.";
        if (dead == 1) return "Satu jenis lampu bermasalah. Kalau hanya satu sisi yang mati, biasanya bohlam atau soketnya. Kalau kedua sisi mati, cek sekringnya dulu.";
        return dead + " jenis lampu bermasalah. Cek sekring terkait dulu, lalu bohlamnya.";
    }

    private Checks() { }
}
