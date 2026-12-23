package id.xeniascan.app;

import java.io.IOException;

/** Jalur byte ke adapter: port USB, Bluetooth, atau simulator. */
interface ElmIo {
    /** Dipanggil sekali dari thread adapter sebelum komunikasi. */
    void open() throws IOException;
    /** false bila kecepatan serial tidak berlaku (Bluetooth). */
    boolean hasBaud();
    void write(byte[] data) throws IOException;
    /** Mengembalikan 0 bila tidak ada data sampai timeout. */
    int read(byte[] buf, int timeoutMs) throws IOException;
    void setBaud(int baud) throws IOException;
    void close();
}
