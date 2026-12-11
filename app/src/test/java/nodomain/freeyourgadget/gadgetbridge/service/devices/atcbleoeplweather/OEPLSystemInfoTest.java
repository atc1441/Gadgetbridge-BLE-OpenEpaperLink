/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.atcbleoeplweather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;

/**
 * What the display says about itself when it is asked over the link.
 * <p>
 * The firmware version is the reason this is asked at all. It travels in every advertisement
 * as well, but an advertisement is only read while the phone is listening for one - so a
 * display that had been given a new firmware went on being listed under the old version, which
 * on a phone with the background listening off never changed again.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class OEPLSystemInfoTest {

    private static final String ADDRESS = "FF:FC:4F:05:E4:41";

    @Before
    public void setUp() {
        GBApplication.getDeviceSpecificSharedPrefs(ADDRESS).edit().clear().apply();
    }

    @Test
    public void theRecordIsReadAsTheDisplayWroteIt() {
        final OEPLProtocol.SystemInfo info = OEPLProtocol.systemInfo(
                sysinfo(107, 42, 3060, 19, 7_200_000L, "Dec  3 2026 18:41:07"));
        assertEquals(1, info.record);
        assertEquals(42, info.firmwareVersion);
        assertEquals(3060, info.batteryMillivolts);
        assertEquals(19, info.panelTemperature);
        assertEquals(7_200_000L, info.uptimeMillis);
        assertEquals("Dec  3 2026 18:41:07", info.built);
    }

    @Test
    public void theBuildStampIsFoundWhereTheRecordSaysItIs() {
        // A later firmware appends to the fixed part, which moves the stamp. The record says
        // how long that part is, so this follows it instead of counting on one offset - a
        // hardcoded 107 would read the middle of some future field as the stamp's length.
        final OEPLProtocol.SystemInfo grown = OEPLProtocol.systemInfo(
                sysinfo(140, 43, 3010, 18, 500L, "Jan 14 2027 09:02:11"));
        assertEquals(43, grown.firmwareVersion);
        assertEquals("Jan 14 2027 09:02:11", grown.built);
    }

    @Test
    public void aFirmwareWithNothingToSayAboutItsBuildIsStillRead() {
        final OEPLProtocol.SystemInfo info = OEPLProtocol.systemInfo(
                sysinfo(107, 7, 2890, 21, 60_000L, ""));
        assertEquals(7, info.firmwareVersion);
        assertTrue(info.built.isEmpty());
    }

    @Test
    public void aFrameTooShortToHoldTheFixedPartIsNotGuessedAt() {
        assertNull(OEPLProtocol.systemInfo(null));
        assertNull(OEPLProtocol.systemInfo(new byte[]{0x00, (byte) 213}));
        assertNull(OEPLProtocol.systemInfo(new byte[10]));
    }

    @Test
    public void theFirmwareVersionLandsWhereEverythingAlreadyReadsIt() {
        // what the advertisement would have written, from a source that is current
        OEPLStatusStore.recordSystemInfo(ADDRESS, OEPLProtocol.systemInfo(
                sysinfo(107, 42, 3060, 19, 90_000L, "Dec  3 2026 18:41:07")));

        assertEquals(42, GBApplication.getDeviceSpecificSharedPrefs(ADDRESS)
                .getInt(OEPLPrefs.DETECTED_FIRMWARE, -1));
        assertEquals("v42", OEPLFirmware.version(
                GBApplication.getDeviceSpecificSharedPrefs(ADDRESS)));
        assertEquals("Dec  3 2026 18:41:07", GBApplication.getDeviceSpecificSharedPrefs(ADDRESS)
                .getString(OEPLStatusStore.FIRMWARE_BUILT, ""));
        assertEquals(3060, GBApplication.getDeviceSpecificSharedPrefs(ADDRESS)
                .getInt(OEPLPrefs.LAST_BATTERY_MV, -1));
    }

    @Test
    public void theUptimeIsKeptAsTheMomentItStarted() {
        // an age would be wrong again a minute later; the moment it started stays true
        final long before = System.currentTimeMillis();
        OEPLStatusStore.recordSystemInfo(ADDRESS, OEPLProtocol.systemInfo(
                sysinfo(107, 42, 3060, 19, 600_000L, "")));
        final long started = GBApplication.getDeviceSpecificSharedPrefs(ADDRESS)
                .getLong(OEPLStatusStore.STARTED_MILLIS, 0L);
        assertTrue("ten minutes before now, give or take the test's own runtime",
                started <= before - 600_000L + 2000L && started >= before - 600_000L - 2000L);
    }

    @Test
    public void nonsenseInTheMeasurementsIsNotKept() {
        OEPLStatusStore.recordSystemInfo(ADDRESS, OEPLProtocol.systemInfo(
                sysinfo(107, 42, 0, -120, 0L, "")));
        assertEquals("a battery of zero is a field nobody filled in", -1,
                GBApplication.getDeviceSpecificSharedPrefs(ADDRESS)
                        .getInt(OEPLPrefs.LAST_BATTERY_MV, -1));
        assertEquals(-100, GBApplication.getDeviceSpecificSharedPrefs(ADDRESS)
                .getInt(OEPLPrefs.LAST_PANEL_TEMPERATURE, -100));
    }

    /**
     * The answer as the display sends it: the two bytes that describe the record, the fixed
     * part, and the build stamp behind it with its own length byte.
     */
    private static byte[] sysinfo(final int fixedLength, final int firmware, final int battery,
                                  final int panelTemperature, final long uptime,
                                  final String built) {
        final byte[] stamp = built.getBytes(StandardCharsets.US_ASCII);
        final byte[] frame = new byte[2 + fixedLength + 1 + stamp.length];
        final ByteBuffer buf = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 0x00).put((byte) OEPLProtocol.ACK_SYSINFO);
        buf.put((byte) 1);                          // record version
        buf.put((byte) fixedLength);                // where the build stamp starts
        buf.putShort((short) firmware);
        buf.putShort((short) 0x0302);               // capabilities
        buf.putShort((short) battery);
        buf.putShort((short) 1234);                 // ADC temperature, raw
        buf.put((byte) 20);                         // ADC temperature, degrees
        buf.put((byte) panelTemperature);
        buf.putInt((int) uptime);
        // everything else of the fixed part is left at zero, which is what a field nobody
        // filled in looks like anyway
        frame[2 + fixedLength] = (byte) stamp.length;
        System.arraycopy(stamp, 0, frame, 2 + fixedLength + 1, stamp.length);
        return frame;
    }
}
