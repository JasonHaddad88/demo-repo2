package app.drivedeck.obd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class ObdParserTest {

    private static List<byte[]> parse(String raw, String cmd) {
        return ObdParser.messages(ObdParser.lines(raw, cmd));
    }

    @Test
    public void singleFrameWithEchoAndSpaces() {
        List<byte[]> m = parse("010C\r41 0C 1A F8 \r\r>", "010C");
        assertEquals(1, m.size());
        assertArrayEquals(new byte[]{0x41, 0x0C, 0x1A, (byte) 0xF8}, m.get(0));
        assertEquals(1726f, Pid.RPM.decode(m.get(0)), 0.01f);
    }

    @Test
    public void searchingAndNoSpaces() {
        List<byte[]> m = parse("SEARCHING...\r41057B\r\r>", "0105");
        assertEquals(83f, Pid.COOLANT_TEMP.decode(ObdParser.findResponse(m, 0x41, 0x05)), 0.01f);
    }

    @Test
    public void twoEcusAnswer() {
        // Engine and transmission computers both reply to the PID 00 bitmap request.
        List<byte[]> m = parse("4100BE3FA813\r410098000001\r>", "0100");
        assertEquals(2, m.size());
    }

    @Test
    public void noDataIsAnErrorNotAMessage() {
        List<String> lines = ObdParser.lines("NO DATA\r\r>", "015C");
        assertEquals("NO DATA", ObdParser.error(lines));
        assertTrue(ObdParser.messages(lines).isEmpty());
    }

    @Test
    public void unableToConnect() {
        assertEquals("UNABLE TO CONNECT", ObdParser.error(ObdParser.lines("SEARCHING...\rUNABLE TO CONNECT\r>", "0100")));
    }

    @Test
    public void validReplyHasNoError() {
        assertNull(ObdParser.error(ObdParser.lines("41 0D 32\r>", "010D")));
    }

    @Test
    public void multiFrameVin() {
        String raw = "014\r0: 49 02 01 31 48 47\r1: 46 43 32 46 36 39 4C\r2: 48 30 30 30 30 30 30\r\r>";
        List<byte[]> m = parse(raw, "0902");
        assertEquals(1, m.size());
        assertEquals(20, m.get(0).length);
        assertEquals(0x49, m.get(0)[0]);
    }

    @Test
    public void dtcDecoding() {
        assertEquals("P0456", Dtc.decode(0x04, 0x56));
        assertEquals("C0123", Dtc.decode(0x41, 0x23));
        assertEquals("B1A00", Dtc.decode(0x9A, 0x00));
        assertEquals("U0100", Dtc.decode(0xC1, 0x00));
    }

    @Test
    public void mode03CanFormatWithCount() {
        byte[] msg = {0x43, 0x02, 0x01, 0x33, 0x04, 0x20};
        assertEquals(Arrays.asList("P0133", "P0420"), Dtc.parse(msg));
        assertTrue(Dtc.parse(new byte[]{0x43, 0x00}).isEmpty());
    }

    @Test
    public void mode03LegacyFormatPadded() {
        byte[] msg = {0x43, 0x01, 0x71, 0x00, 0x00, 0x00, 0x00};
        assertEquals(Arrays.asList("P0171"), Dtc.parse(msg));
    }

    @Test
    public void descriptions() {
        assertTrue(Dtc.describe("P0420").contains("Catalytic"));
        assertTrue(Dtc.describe("P1259").contains("Honda-specific"));
    }

    @Test
    public void pidFormulas() {
        assertEquals(50f, Pid.SPEED.decode(new byte[]{0x41, 0x0D, 0x32}), 0f);
        assertEquals(14.2f, Pid.MODULE_VOLTAGE.decode(new byte[]{0x41, 0x42, 0x37, 0x78}), 0.001f);
        assertEquals(-3f, Pid.AMBIENT_TEMP.decode(new byte[]{0x41, 0x46, 0x25}), 0f);
        assertTrue(Float.isNaN(Pid.RPM.decode(new byte[]{0x41, 0x0C, 0x1A})));
    }
}
