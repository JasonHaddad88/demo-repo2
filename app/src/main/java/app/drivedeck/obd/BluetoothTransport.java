package app.drivedeck.obd;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.UUID;

/** Serial-over-Bluetooth link to a classic (non-BLE) ELM327 adapter, the cheap common kind. */
public final class BluetoothTransport implements ObdTransport {

    private static final UUID SERIAL_PORT = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private final BluetoothSocket socket;
    private final InputStream in;
    private final OutputStream out;

    private BluetoothTransport(BluetoothSocket socket) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
    }

    /** Connects to a paired adapter. Blocks for a few seconds; call off the UI thread. */
    public static BluetoothTransport connect(BluetoothDevice device) throws IOException {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null) adapter.cancelDiscovery();
        } catch (SecurityException ignored) {
            // Needs the scan permission on Android 12+; discovery is normally off anyway.
        }
        IOException first;
        try {
            BluetoothSocket s = device.createRfcommSocketToServiceRecord(SERIAL_PORT);
            s.connect();
            return new BluetoothTransport(s);
        } catch (IOException e) {
            first = e;
        }
        try {
            // Many cheap clones only accept this hidden channel-1 socket.
            Method m = device.getClass().getMethod("createRfcommSocket", int.class);
            BluetoothSocket s = (BluetoothSocket) m.invoke(device, 1);
            s.connect();
            return new BluetoothTransport(s);
        } catch (Exception e) {
            throw new IOException("Couldn't connect to the adapter. Check that it's plugged in, "
                    + "the ignition is ON, and it's paired in Android's Bluetooth settings.", first);
        }
    }

    @Override
    public void write(byte[] data) throws IOException {
        out.write(data);
        out.flush();
    }

    @Override
    public int read(byte[] buffer, int timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (in.available() == 0) {
            if (System.currentTimeMillis() >= deadline) return 0;
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted");
            }
        }
        return in.read(buffer, 0, Math.min(buffer.length, in.available()));
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
