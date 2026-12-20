package app.drivedeck.obd;

import java.io.IOException;

/** A byte pipe to an ELM327-compatible adapter (Bluetooth in the car, simulated in demo mode). */
public interface ObdTransport {

    void write(byte[] data) throws IOException;

    /**
     * Reads whatever bytes are available, waiting up to {@code timeoutMs} for the first one.
     *
     * @return the number of bytes read, 0 on timeout, or -1 if the link is closed.
     */
    int read(byte[] buffer, int timeoutMs) throws IOException;

    void close();
}
