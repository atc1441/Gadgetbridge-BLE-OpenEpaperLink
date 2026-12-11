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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.service.devices.atcbleoeplweather.OEPLUpdateScheduler.Advertisement;

/**
 * A display that restarts loses the picture, and nothing used to notice.
 * <p>
 * The phone skips a transfer whose picture is the one it last got through - which is right until
 * the display comes up again drawing its own screen over it. Newer firmware says what is on the
 * panel: a sixteen bit summary of the picture's identifier in every advertisement, and the whole
 * identifier over a connection. These are the two sides of reading it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class OEPLShownImageTest {

    private static final String ADDRESS = "FF:FC:4F:05:E4:22";

    /** The dataVer a picture of ours was announced with, i.e. its CRC32. */
    private static final long OURS = 0x9A3C21F7L;

    @Before
    public void setUp() {
        store().edit().clear().apply();
    }

    private static SharedPreferences store() {
        return GBApplication.getDeviceSpecificSharedPrefs(ADDRESS);
    }

    // ------------------------------------------------------------------ the summary itself

    @Test
    public void theSummaryIsTheOneTheWholeWorldCallsCcittFalse() {
        // the check value every description of CRC-16/CCITT-FALSE is written with, so an
        // implementation that agrees with this agrees with the display
        assertEquals(0x29B1, OEPLProtocol.crc16(
                "123456789".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    }

    @Test
    public void aDisplayShowingItsOwnScreenSummarisesEightZeroes() {
        assertEquals("the identifier of a screen nobody transferred is zero",
                OEPLProtocol.imageCrc(0L), OEPLProtocol.IMAGE_CRC_OWN_SCREEN);
        assertEquals(0x313E, OEPLProtocol.IMAGE_CRC_OWN_SCREEN);
        assertFalse("and it is not what any picture of ours summarises to",
                OEPLProtocol.imageCrc(OURS) == OEPLProtocol.IMAGE_CRC_OWN_SCREEN);
    }

    // ------------------------------------------------------------------ the advertisement

    @Test
    public void anOlderFirmwareSaysNothingAboutIt() {
        final Advertisement old = Advertisement.parse(advertisement(11, 0, 0));
        assertFalse("eleven bytes is the layout that has no room for it",
                old.saysWhatItShows());
        assertFalse(old.shows(OURS));
        assertEquals(-1, old.wakeReason());
        assertEquals(-1, old.wakeEvents());
        assertFalse(old.wokeFromRestart());
    }

    @Test
    public void theTwoFieldsAreReadOneByOneAsTheyWereAdded() {
        // the summary came first and the wake-up reason behind it, and a display may carry
        // either: the length decides, field by field, rather than one flag for both
        final Advertisement half = Advertisement.parse(
                advertisement(13, OEPLProtocol.imageCrc(OURS), 0));
        assertTrue(half.saysWhatItShows());
        assertTrue(half.shows(OURS));
        assertEquals(-1, half.wakeReason());

        final Advertisement whole = Advertisement.parse(
                advertisement(14, OEPLProtocol.imageCrc(OURS), 0x33));
        assertTrue(whole.shows(OURS));
        assertEquals("the reason is the bottom nibble", OEPLProtocol.WOKE_NFC,
                whole.wakeReason());
        assertEquals("the counter beside it the top one", 3, whole.wakeEvents());
    }

    @Test
    public void aRestartIsWhatTheReasonsAboveTheNibbleMeanToo() {
        assertTrue(Advertisement.parse(advertisement(14, 0x313E, 0x11)).wokeFromRestart());
        assertTrue("first start", Advertisement.parse(
                advertisement(14, 0x313E, 0x18)).wokeFromRestart());
        assertTrue("watchdog", Advertisement.parse(
                advertisement(14, 0x313E, 0x1A)).wokeFromRestart());
        assertFalse("a button press keeps the picture", Advertisement.parse(
                advertisement(14, 0x313E, 0x14)).wokeFromRestart());
        assertFalse("and nothing pending is not an event at all", Advertisement.parse(
                advertisement(14, 0x313E, 0x00)).wokeFromRestart());
    }

    @Test
    public void whatItShowsIsReadAgainstWhatWeSent() {
        final Advertisement ours = Advertisement.parse(
                advertisement(14, OEPLProtocol.imageCrc(OURS), 0));
        assertTrue(ours.shows(OURS));
        assertFalse(ours.showsItsOwnScreen());

        final Advertisement restarted = Advertisement.parse(
                advertisement(14, OEPLProtocol.IMAGE_CRC_OWN_SCREEN, 0x11));
        assertFalse(restarted.shows(OURS));
        assertTrue(restarted.showsItsOwnScreen());
    }

    // ------------------------------------------------------------------ the whole identifier

    @Test
    public void theAnswerOverAConnectionCarriesTheIdentifierItself() {
        final OEPLProtocol.ShownImage shown = OEPLProtocol.shownImage(imageVersionFrame(OURS, 2));
        assertEquals(OURS, shown.dataVersion);
        assertEquals(OEPLProtocol.imageCrc(OURS), shown.crc);
        assertEquals(2, shown.slot);
        assertTrue(shown.is(OURS));
        assertFalse(shown.isOwnScreen());
        assertFalse("a picture of somebody else's is not ours", shown.is(OURS + 1));
    }

    @Test
    public void aScreenTheDisplayDrewItselfHasNoIdentifierAndNoSlot() {
        final OEPLProtocol.ShownImage shown = OEPLProtocol.shownImage(imageVersionFrame(0L, 0xff));
        assertTrue(shown.isOwnScreen());
        assertEquals(-1, shown.slot);
        assertEquals(OEPLProtocol.IMAGE_CRC_OWN_SCREEN, shown.crc);
        assertFalse("which is the whole point: it is not what we sent", shown.is(OURS));
        assertFalse("and nothing is, when nothing was sent", shown.is(0L));
    }

    @Test
    public void aFrameTooShortToHoldItIsNotGuessedAt() {
        assertNull(OEPLProtocol.shownImage(null));
        assertNull(OEPLProtocol.shownImage(new byte[]{0x00, (byte) 215}));
        assertNull(OEPLProtocol.shownImage(new byte[12]));
    }

    // ------------------------------------------------------------------ what is done about it

    @Test
    public void aDisplayShowingOurPictureIsLeftAlone() {
        sentOurPicture();
        assertFalse(OEPLUpdateScheduler.lostOurPicture(ADDRESS, Advertisement.parse(
                advertisement(14, OEPLProtocol.imageCrc(OURS), 0))));
        assertEquals("so the picture stays remembered and the next run skips it",
                OURS, store().getLong(OEPLPrefs.LAST_IMAGE_CRC, 0L));
    }

    @Test
    public void aDisplayThatHasRestartedIsSentThePictureAgain() {
        sentOurPicture();
        final Advertisement restarted = Advertisement.parse(
                advertisement(14, OEPLProtocol.IMAGE_CRC_OWN_SCREEN, 0x11));
        assertTrue(OEPLUpdateScheduler.lostOurPicture(ADDRESS, restarted));
        assertEquals("the picture is forgotten, or the next run would find it unchanged",
                0L, store().getLong(OEPLPrefs.LAST_IMAGE_CRC, 0L));
    }

    @Test
    public void theSameRestartIsNotAskedAboutTwice() {
        sentOurPicture();
        final Advertisement restarted = Advertisement.parse(
                advertisement(14, OEPLProtocol.IMAGE_CRC_OWN_SCREEN, 0x11));
        assertTrue(OEPLUpdateScheduler.lostOurPicture(ADDRESS, restarted));
        // the resend did not take - the display is out of range, or it refused the transfer -
        // and every batch of advertisements until it does says exactly the same thing. Reacting
        // to the state rather than to the change would be a run every few minutes, all night.
        assertFalse(OEPLUpdateScheduler.lostOurPicture(ADDRESS, restarted));
        assertFalse(OEPLUpdateScheduler.lostOurPicture(ADDRESS, restarted));
    }

    @Test
    public void aDisplayThatNeverHadAPictureOfOursIsNotAnEmergency() {
        // freshly paired and sitting there quietly: there is nothing to compare and nothing has
        // happened, so the ordinary first push does it
        assertFalse(OEPLUpdateScheduler.lostOurPicture(ADDRESS, Advertisement.parse(
                advertisement(14, OEPLProtocol.IMAGE_CRC_OWN_SCREEN, 0x00))));
    }

    @Test
    public void aFirstStartIsSentAPictureWithNothingToCompareAtAll() {
        // Nothing remembered - a display just set up, or a phone whose app was reinstalled -
        // so the summary says nothing: there is no picture of ours it could be missing. The
        // reason does say something, and after a first start the panel is empty.
        assertTrue(OEPLUpdateScheduler.lostOurPicture(ADDRESS, Advertisement.parse(
                advertisement(14, OEPLProtocol.IMAGE_CRC_OWN_SCREEN, 0x18))));
    }

    @Test
    public void aRestartSaysItEvenWhenTheSummaryCannot() {
        for (final int reason : new int[]{OEPLProtocol.WOKE_BOOT, OEPLProtocol.WOKE_FIRST_BOOT,
                OEPLProtocol.WOKE_WATCHDOG}) {
            store().edit().clear().apply();
            assertTrue("woke for " + reason, OEPLUpdateScheduler.lostOurPicture(ADDRESS,
                    Advertisement.parse(advertisement(14, OEPLProtocol.IMAGE_CRC_OWN_SCREEN,
                            0x10 | reason))));
        }
    }

    @Test
    public void aRestartIsReactedToOnceAndAgainAfterTheNextOne() {
        sentOurPicture();
        final Advertisement restarted = Advertisement.parse(
                advertisement(14, OEPLProtocol.imageCrc(OURS), 0x11));
        assertTrue("it says it restarted, so it is not showing our picture any more",
                OEPLUpdateScheduler.lostOurPicture(ADDRESS, restarted));
        assertFalse("the same byte again is the same restart",
                OEPLUpdateScheduler.lostOurPicture(ADDRESS, restarted));

        // our picture arrives, and the display stops reporting the restart to anyone who asked
        sentOurPicture();
        assertFalse(OEPLUpdateScheduler.lostOurPicture(ADDRESS, Advertisement.parse(
                advertisement(14, OEPLProtocol.imageCrc(OURS), 0x00))));
        // and the next restart is a change again
        assertTrue(OEPLUpdateScheduler.lostOurPicture(ADDRESS, restarted));
    }

    @Test
    public void aButtonPressIsNotALostPicture() {
        sentOurPicture();
        assertFalse("somebody pressed something; the panel keeps what is on it",
                OEPLUpdateScheduler.lostOurPicture(ADDRESS, Advertisement.parse(
                        advertisement(14, OEPLProtocol.imageCrc(OURS), 0x14))));
        assertFalse("an NFC tap is no different", OEPLUpdateScheduler.lostOurPicture(ADDRESS,
                Advertisement.parse(advertisement(14, OEPLProtocol.imageCrc(OURS), 0x23))));
        assertEquals("and the picture stays remembered through both",
                OURS, store().getLong(OEPLPrefs.LAST_IMAGE_CRC, 0L));
    }

    @Test
    public void anOlderFirmwareIsLeftToTheTimerAsBefore() {
        sentOurPicture();
        assertFalse("nothing is known about what it shows, so nothing is concluded",
                OEPLUpdateScheduler.lostOurPicture(ADDRESS, Advertisement.parse(
                        advertisement(11, 0, 0))));
        assertEquals(OURS, store().getLong(OEPLPrefs.LAST_IMAGE_CRC, 0L));
    }

    @Test
    public void theOverviewRecordsWhatTheDisplaySays() {
        sentOurPicture();
        OEPLStatusStore.recordAdvertisedState(ADDRESS, Advertisement.parse(
                advertisement(14, OEPLProtocol.IMAGE_CRC_OWN_SCREEN, 0x1A)));
        assertFalse(store().getBoolean(OEPLStatusStore.SHOWN_IMAGE_IS_OURS, true));
        assertEquals(OEPLProtocol.WOKE_WATCHDOG,
                store().getInt(OEPLStatusStore.LAST_WAKE_REASON, -1));
        assertTrue(store().getLong(OEPLStatusStore.LAST_WAKE_MILLIS, 0L) > 0L);

        // an older firmware must not overwrite any of it with "unknown"
        OEPLStatusStore.recordAdvertisedState(ADDRESS, Advertisement.parse(
                advertisement(11, 0, 0)));
        assertEquals(OEPLProtocol.WOKE_WATCHDOG,
                store().getInt(OEPLStatusStore.LAST_WAKE_REASON, -1));
    }

    // ------------------------------------------------------------------ helpers

    /** The state after a picture of ours went onto the panel; see finishTransfer. */
    private void sentOurPicture() {
        store().edit()
                .putLong(OEPLPrefs.LAST_IMAGE_CRC, OURS)
                .putInt(OEPLStatusStore.SHOWN_IMAGE_REACTED, OEPLProtocol.imageCrc(OURS))
                .apply();
    }

    /**
     * The manufacturer data block as Android hands it over, with the company id already taken
     * off: eleven bytes of the layout every firmware sends, and however much of the rest the
     * given length leaves room for.
     */
    private static byte[] advertisement(final int length, final int imageCrc, final int wakeByte) {
        final byte[] raw = new byte[length];
        raw[0] = 2;             // the version byte, which does not move for either new field
        raw[1] = 0x2E;          // hardware type, a 9.7" panel
        raw[2] = 0x00;
        raw[3] = 0x2A;          // firmware
        raw[4] = 0x00;
        raw[5] = 0x02;          // capabilities: compression ...
        raw[6] = 0x03;          // ... and the two fields below
        raw[7] = (byte) 0xF4;   // 3060 mV
        raw[8] = 0x0B;
        raw[9] = 21;            // degrees
        raw[10] = 7;            // counter
        if (length >= 13) {
            raw[11] = (byte) (imageCrc & 0xff);
            raw[12] = (byte) ((imageCrc >> 8) & 0xff);
        }
        if (length >= 14) {
            raw[13] = (byte) wakeByte;
        }
        return raw;
    }

    /** The answer to the image read, as the display sends it. */
    private static byte[] imageVersionFrame(final long dataVersion, final int slot) {
        final byte[] frame = new byte[2 + 11];
        frame[0] = 0x00;
        frame[1] = (byte) OEPLProtocol.ACK_IMG_VER;
        long value = dataVersion;
        for (int i = 0; i < 8; i++) {
            frame[2 + i] = (byte) (value & 0xff);
            value >>>= 8;
        }
        final int crc = OEPLProtocol.imageCrc(dataVersion);
        frame[10] = (byte) (crc & 0xff);
        frame[11] = (byte) ((crc >> 8) & 0xff);
        frame[12] = (byte) slot;
        return frame;
    }
}
