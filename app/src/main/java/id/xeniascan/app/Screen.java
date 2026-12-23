package id.xeniascan.app;

/** Keputusan tata letak dari ukuran jendela (dp), termasuk layar terbagi dan huruf besar. */
final class Screen {
    static final int RAIL = 88;
    final boolean rail, split, stackKeys;
    final int available, gaugeMaxHeight;

    Screen(int widthDp, int heightDp, float fontScale) {
        rail = widthDp >= 560 && heightDp < 480;       // HP miring: menu pindah ke samping
        available = widthDp - (rail ? RAIL : 0);
        split = available >= 560;                      // takometer dan daftar sensor berdampingan
        stackKeys = (split ? available * 0.45f : available) / Math.max(1f, fontScale) < 270;
        gaugeMaxHeight = Math.max(150, heightDp - 110);
    }

    /** Jarak kiri-kanan agar isi tidak melebar berlebihan di layar besar. */
    int side(int maxWidth) { return Math.max(0, (available - maxWidth) / 2); }
}
