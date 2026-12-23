package id.xeniascan.app;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/** Adapter ELM327 Bluetooth Classic (profil serial SPP). Izin sudah diperiksa oleh MainActivity. */
@SuppressLint("MissingPermission")
class BtIo implements ElmIo {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private final BluetoothDevice device;
    private volatile BluetoothSocket socket;
    private InputStream in;
    private OutputStream out;

    BtIo(BluetoothDevice device) { this.device = device; }

    @Override public void open() throws IOException {
        try {
            try {
                socket = device.createRfcommSocketToServiceRecord(SPP);
                socket.connect();
            } catch (IOException first) { // sebagian adapter kloning hanya menerima mode ini
                close();
                socket = device.createInsecureRfcommSocketToServiceRecord(SPP);
                socket.connect();
            }
            in = socket.getInputStream();
            out = socket.getOutputStream();
        } catch (IOException e) {
            close();
            throw new IOException("Bluetooth gagal tersambung. Pastikan adapter terpasang di soket OBD, kontak ON, "
                    + "dan tidak dipakai aplikasi lain. Adapter khusus BLE tidak didukung.", e);
        } catch (SecurityException e) { throw new IOException("Izin Bluetooth belum diberikan.", e); }
    }

    @Override public boolean hasBaud() { return false; }
    @Override public void setBaud(int baud) { }
    @Override public void write(byte[] data) throws IOException { out.write(data); out.flush(); }

    @Override public int read(byte[] buf, int timeoutMs) throws IOException {
        long end = System.nanoTime() + timeoutMs * 1000000L;
        do {
            int n = in.available();
            if (n > 0) return in.read(buf, 0, Math.min(n, buf.length));
            try { Thread.sleep(8); } catch (InterruptedException e) { throw new IOException("Dibatalkan", e); }
        } while (System.nanoTime() < end);
        return 0;
    }

    @Override public void close() {
        BluetoothSocket s = socket;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
    }
}
