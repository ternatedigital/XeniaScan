package id.xeniascan.app;

import android.hardware.usb.UsbDeviceConnection;

import com.hoho.android.usbserial.driver.UsbSerialPort;

import java.io.IOException;

class UsbIo implements ElmIo {
    private final UsbSerialPort port;

    UsbIo(UsbSerialPort port, UsbDeviceConnection connection) throws IOException {
        this.port = port;
        port.open(connection);
        setBaud(38400);
        try { port.setDTR(true); port.setRTS(true); } catch (Exception ignored) { /* tidak semua chip punya */ }
    }

    @Override public void open() { }
    @Override public boolean hasBaud() { return true; }
    @Override public void write(byte[] data) throws IOException { port.write(data, 1000); }
    @Override public int read(byte[] buf, int timeoutMs) throws IOException { return port.read(buf, timeoutMs); }

    @Override public void setBaud(int baud) throws IOException {
        try {
            port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
        } catch (UnsupportedOperationException e) { throw new IOException("Baud " + baud + " tidak didukung", e); }
    }

    @Override public void close() { try { port.close(); } catch (IOException ignored) { } }
}
