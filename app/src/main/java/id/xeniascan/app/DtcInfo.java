package id.xeniascan.app;

import java.util.HashMap;
import java.util.Map;

/** Arti kode OBD2 umum dan pemeriksaan awal, dalam Bahasa Indonesia. */
final class DtcInfo {
    private static final Map<String, String> M = new HashMap<>();
    private static void a(String c, String s) { M.put(c, s); }

    static {
        String vvt = "Cek level dan kondisi oli, lalu katup kontrol oli (OCV) VVT-i.";
        a("P0010", "Rangkaian aktuator VVT-i bank 1|Cek soket dan kabel OCV.");
        a("P0011", "Timing camshaft terlalu maju (VVT-i)|" + vvt);
        a("P0012", "Timing camshaft terlalu mundur (VVT-i)|" + vvt);
        a("P0013", "Rangkaian aktuator VVT-i sisi buang|Cek soket dan kabel OCV sisi buang.");
        a("P0014", "Timing camshaft buang terlalu maju|" + vvt);
        a("P0015", "Timing camshaft buang terlalu mundur|" + vvt);
        a("P0017", "Posisi crankshaft dan camshaft buang tidak sinkron|Cek tanda dan kekendoran rantai timing, lalu sensor CKP/CMP.");
        a("P0016", "Posisi crankshaft dan camshaft tidak sinkron|Cek tanda dan kekendoran rantai timing, lalu sensor CKP/CMP.");
        String o2h = "Cek sekring, soket, dan pemanas sensor O2.";
        a("P0030", "Rangkaian pemanas sensor O2 depan|" + o2h);
        a("P0031", "Pemanas sensor O2 depan, arus rendah|" + o2h);
        a("P0032", "Pemanas sensor O2 depan, arus tinggi|" + o2h);
        a("P0036", "Rangkaian pemanas sensor O2 belakang|" + o2h);
        a("P0037", "Pemanas sensor O2 belakang, arus rendah|" + o2h);
        a("P0038", "Pemanas sensor O2 belakang, arus tinggi|" + o2h);
        String maf = "Cek soket dan kabel MAF, filter udara, dan kebocoran intake.";
        a("P0100", "Rangkaian sensor aliran udara (MAF)|" + maf);
        a("P0101", "Sinyal MAF di luar jangkauan|" + maf);
        a("P0102", "Sinyal MAF rendah|" + maf);
        a("P0103", "Sinyal MAF tinggi|" + maf);
        String map = "Cek soket sensor MAP, selang vakum, dan kebocoran intake.";
        a("P0105", "Rangkaian sensor tekanan intake (MAP)|" + map);
        a("P0106", "Sinyal MAP di luar jangkauan|" + map);
        a("P0107", "Sinyal MAP rendah|" + map);
        a("P0108", "Sinyal MAP tinggi|" + map);
        String iat = "Cek soket dan hambatan sensor suhu udara.";
        a("P0110", "Rangkaian sensor suhu udara masuk (IAT)|" + iat);
        a("P0112", "Sinyal IAT rendah|" + iat);
        a("P0113", "Sinyal IAT tinggi|" + iat);
        String ect = "Cek soket dan hambatan sensor suhu air, serta level air radiator saat mesin dingin.";
        a("P0115", "Rangkaian sensor suhu air (ECT)|" + ect);
        a("P0116", "Sinyal ECT di luar jangkauan|" + ect);
        a("P0117", "Sinyal ECT rendah|" + ect);
        a("P0118", "Sinyal ECT tinggi|" + ect);
        a("P0125", "Suhu air belum cukup untuk kontrol bensin|Cek termostat dan sensor suhu air.");
        a("P0128", "Mesin terlalu lama mencapai suhu kerja|Cek termostat yang macet terbuka dan level air radiator.");
        String tps = "Cek soket sensor gas, lalu bersihkan throttle body.";
        a("P0120", "Rangkaian sensor posisi gas (TPS)|" + tps);
        a("P0121", "Sinyal TPS di luar jangkauan|" + tps);
        a("P0122", "Sinyal TPS rendah|" + tps);
        a("P0123", "Sinyal TPS tinggi|" + tps);
        String o2 = "Cek kabel sensor O2 dan kebocoran knalpot sebelum mengganti sensor.";
        a("P0130", "Rangkaian sensor O2 depan|" + o2);
        a("P0131", "Tegangan sensor O2 depan rendah|" + o2);
        a("P0132", "Tegangan sensor O2 depan tinggi|" + o2);
        a("P0133", "Respons sensor O2 depan lambat|" + o2);
        a("P0134", "Sensor O2 depan tidak aktif|" + o2);
        a("P0135", "Pemanas sensor O2 depan bermasalah|" + o2h);
        a("P0136", "Rangkaian sensor O2 belakang|" + o2);
        a("P0137", "Tegangan sensor O2 belakang rendah|" + o2);
        a("P0138", "Tegangan sensor O2 belakang tinggi|" + o2);
        a("P0141", "Pemanas sensor O2 belakang bermasalah|" + o2h);
        a("P0171", "Campuran terlalu irit (lean)|Cek kebocoran vakum, filter dan tekanan bensin, injektor, serta sensor MAP/MAF.");
        a("P0172", "Campuran terlalu boros (rich)|Cek injektor bocor, filter udara, tekanan bensin, dan sensor MAP/MAF.");
        for (int i = 1; i <= 4; i++) {
            a("P020" + i, "Rangkaian injektor silinder " + i + "|Cek soket, kabel, dan hambatan injektor.");
            a("P030" + i, "Misfire silinder " + i + "|Tukar busi atau koil dengan silinder lain. Bila kode ikut pindah, komponen itu penyebabnya.");
            a("P035" + i, "Rangkaian koil pengapian silinder " + i + "|Cek soket, kabel, dan koil.");
        }
        a("P0300", "Misfire acak di beberapa silinder|Cek busi, koil, tekanan bensin, dan kebocoran vakum. Bila lampu MIL berkedip, kurangi beban mesin dan segera berhenti di tempat aman.");
        String knock = "Cek soket dan kekencangan sensor ketukan.";
        a("P0325", "Rangkaian sensor ketukan (knock)|" + knock);
        a("P0327", "Sinyal sensor ketukan rendah|" + knock);
        a("P0328", "Sinyal sensor ketukan tinggi|" + knock);
        String ckp = "Cek soket, celah, dan kabel sensor. Mesin bisa mati mendadak atau sulit hidup.";
        a("P0335", "Rangkaian sensor putaran crankshaft (CKP)|" + ckp);
        a("P0336", "Sinyal CKP tidak wajar|" + ckp);
        a("P0340", "Rangkaian sensor camshaft (CMP)|" + ckp);
        a("P0341", "Sinyal CMP tidak wajar|" + ckp);
        a("P0401", "Aliran EGR kurang|Cek kerak di katup dan saluran EGR, bila terpasang.");
        a("P0420", "Efisiensi katalis di bawah batas|Cek kebocoran knalpot, sensor O2, dan misfire sebelum mengganti katalis.");
        String evap = "Cek tutup tangki, selang EVAP, dan katup purge.";
        a("P0440", "Sistem uap bensin (EVAP) bermasalah|" + evap);
        a("P0441", "Aliran purge EVAP tidak wajar|" + evap);
        a("P0443", "Rangkaian katup purge EVAP|" + evap);
        String vss = "Cek sensor kecepatan, soket, dan sambungan ke speedometer.";
        a("P0500", "Sensor kecepatan kendaraan (VSS)|" + vss);
        a("P0501", "Sinyal VSS di luar jangkauan|" + vss);
        String isc = "Bersihkan throttle body dan katup idle, lalu cek kebocoran vakum.";
        a("P0505", "Sistem kontrol putaran idle|" + isc);
        a("P0506", "Putaran idle terlalu rendah|" + isc);
        a("P0507", "Putaran idle terlalu tinggi|" + isc);
        String bat = "Ukur aki: umumnya sekitar 12,4–12,7 V saat mesin mati dan 13,5–14,7 V saat hidup.";
        a("P0560", "Tegangan sistem tidak wajar|" + bat);
        a("P0562", "Tegangan sistem rendah|" + bat);
        a("P0563", "Tegangan sistem tinggi|" + bat);
        a("P0601", "Kesalahan memori ECU|Cek aki dan massa ECU, lalu periksakan ECU.");
        a("P0606", "Kesalahan prosesor ECU|Cek aki dan massa ECU, lalu periksakan ECU.");
        a("P0700", "Kontrol transmisi melaporkan gangguan|Perlu scanner yang bisa membaca modul transmisi.");
        String wss = "Cek soket, kabel, kotoran, dan celah sensor di roda tersebut.";
        a("C0200", "Sensor kecepatan roda depan kanan|" + wss);
        a("C0205", "Sensor kecepatan roda depan kiri|" + wss);
        a("C0210", "Sensor kecepatan roda belakang kanan|" + wss);
        a("C0215", "Sensor kecepatan roda belakang kiri|" + wss);
        String immo = "Coba kunci cadangan dan jauhkan kunci lain. Pendaftaran kunci perlu alat dan teknisi resmi.";
        a("B2795", "Kode kunci tidak cocok|" + immo);
        a("B2796", "Kunci tidak terbaca immobilizer|" + immo);
        a("B2797", "Komunikasi immobilizer terganggu (1)|" + immo);
        a("B2798", "Komunikasi immobilizer terganggu (2)|" + immo);
        a("B2799", "Gangguan sistem immobilizer mesin|" + immo);
        a("U0100", "Komunikasi dengan ECU mesin terputus|Cek aki, massa, dan kabel CAN.");
    }

    /** {arti, pemeriksaan} */
    static String[] get(String code) {
        String s = M.get(code);
        if (s != null) return s.split("\\|", 2);
        char k = code.charAt(0), d = code.charAt(1);
        if (d == '1' || (k == 'P' && d == '3') || (k != 'P' && d == '2'))
            return new String[]{"Kode khusus pabrikan", "Artinya bergantung pada model. Cocokkan dengan buku servis Daihatsu/Toyota."};
        return new String[]{"Belum ada penjelasan di aplikasi", "Cari kode ini di buku servis untuk tipe mesin yang tepat."};
    }

    private DtcInfo() { }
}
