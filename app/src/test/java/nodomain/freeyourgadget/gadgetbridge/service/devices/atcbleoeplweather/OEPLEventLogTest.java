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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

/**
 * The flight recorder of one display: that it keeps the order, that it keeps each display
 * apart, and above all that it cannot grow without end on a phone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class OEPLEventLogTest {

    private static final String ONE = "FF:FC:4F:05:E4:31";
    private static final String OTHER = "FF:FC:4F:05:E4:32";

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        OEPLEventLog.clear(context, ONE);
        OEPLEventLog.clear(context, OTHER);
    }

    @Test
    public void nothingLoggedIsAnEmptyListRatherThanATrap() {
        assertTrue(OEPLEventLog.read(context, ONE, 100).isEmpty());
        assertEquals(0L, OEPLEventLog.bytes(context, ONE));
        // and reading a display that has never existed is the same thing
        assertTrue(OEPLEventLog.read(context, "11:22:33:44:55:66", 100).isEmpty());
    }

    @Test
    public void theNewestLineIsTheFirstOneRead() {
        OEPLEventLog.note(ONE, OEPLEventLog.HEARD, "3060 mV, 21 C, -78 dBm");
        OEPLEventLog.note(ONE, OEPLEventLog.RUN, "asked for by the timer");
        OEPLEventLog.note(ONE, OEPLEventLog.SENT, "22 kB of 157 kB raw, in 7.4 s");

        final List<String> lines = OEPLEventLog.read(context, ONE, 100);
        assertEquals(3, lines.size());
        assertTrue("the newest first, which is the end anybody reads",
                lines.get(0).contains("22 kB"));
        assertTrue(lines.get(1).contains("asked for by the timer"));
        assertTrue(lines.get(2).contains("3060 mV"));
    }

    @Test
    public void everyLineCarriesItsMomentAndItsTag() {
        OEPLEventLog.note(ONE, OEPLEventLog.HELD, "quiet hours, 6 h to go");
        final String line = OEPLEventLog.read(context, ONE, 100).get(0);
        // MM-dd HH:mm:ss, then the tag, then the clause - the columns are the point
        assertTrue("no stamp in: " + line, line.matches("^\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d .*"));
        assertTrue("no tag in: " + line, line.contains(OEPLEventLog.HELD));
        assertTrue(line.endsWith("quiet hours, 6 h to go"));
    }

    @Test
    public void theLinePutTogetherFromPartsReadsTheSame() {
        OEPLEventLog.note(ONE, OEPLEventLog.PLAN, "next attempt in ", 15, " min (", "idle", ")");
        assertTrue(OEPLEventLog.read(context, ONE, 100).get(0)
                .endsWith("next attempt in 15 min (idle)"));
    }

    @Test
    public void oneDisplayNeverEndsUpInAnothersLog() {
        OEPLEventLog.note(ONE, OEPLEventLog.HEARD, "the kitchen one");
        OEPLEventLog.note(OTHER, OEPLEventLog.HEARD, "the hall one");

        assertEquals(1, OEPLEventLog.read(context, ONE, 100).size());
        assertTrue(OEPLEventLog.read(context, ONE, 100).get(0).contains("kitchen"));
        assertTrue(OEPLEventLog.read(context, OTHER, 100).get(0).contains("hall"));
    }

    @Test
    public void clearingOneLeavesTheOther() {
        OEPLEventLog.note(ONE, OEPLEventLog.HEARD, "the kitchen one");
        OEPLEventLog.note(OTHER, OEPLEventLog.HEARD, "the hall one");
        OEPLEventLog.clear(context, ONE);

        assertTrue(OEPLEventLog.read(context, ONE, 100).isEmpty());
        assertEquals(1, OEPLEventLog.read(context, OTHER, 100).size());
    }

    @Test
    public void aDisplayThatIsWatchedForWeeksDoesNotFillThePhone() {
        // a line every couple of minutes for a month is in this order of magnitude, and the
        // whole point of a cap is that it is reached without anybody noticing
        for (int i = 0; i < 4000; i++) {
            OEPLEventLog.note(ONE, OEPLEventLog.HEARD,
                    "3060 mV, 21 C, -78 dBm, counter " + (i % 256) + ", shows our card");
        }
        final long bytes = OEPLEventLog.bytes(context, ONE);
        assertTrue("the log grew to " + bytes / 1024 + " kB", bytes <= 128 * 1024);

        final List<String> lines = OEPLEventLog.read(context, ONE, 100000);
        assertFalse(lines.isEmpty());
        assertTrue("the newest is kept", lines.get(0).contains("counter " + (3999 % 256)));
        assertFalse("and the oldest has fallen off the bottom",
                lines.get(lines.size() - 1).contains("counter 0,"));
        // what is left is whole lines, never the second half of one
        for (final String line : lines) {
            assertTrue("cut line: " + line,
                    line.matches("^\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d .*"));
        }
    }

    @Test
    public void onlyAsManyLinesAsTheScreenAsksFor() {
        for (int i = 0; i < 50; i++) {
            OEPLEventLog.note(ONE, OEPLEventLog.RUN, "run " + i);
        }
        final List<String> lines = OEPLEventLog.read(context, ONE, 10);
        assertEquals(10, lines.size());
        assertTrue("and they are the newest ten", lines.get(0).contains("run 49"));
        assertTrue(lines.get(9).contains("run 40"));
    }
}
