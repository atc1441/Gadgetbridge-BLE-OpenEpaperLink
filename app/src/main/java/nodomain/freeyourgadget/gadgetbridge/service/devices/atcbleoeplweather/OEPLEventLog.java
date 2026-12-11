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

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;

/**
 * A flight recorder per display: what happened to it, in order, with what was measured at the
 * time.
 * <p>
 * These displays are awake for a few seconds at a time and are talked to by a background alarm,
 * so almost everything about them happens while nobody is watching. The overview screen shows
 * the state that came out of it - last result, next due, how loud it was heard - but a state
 * cannot answer the question that actually comes up: why did it refresh then, and why not since.
 * That answer is a sequence. An advertisement arrived at 7:14 with 3060 mV, the alarm was due at
 * 7:20, the display said it had restarted at 7:31, the card went out again, and the attempt at
 * 8:00 found nothing in range - read one after the other, that is the whole story, and no
 * amount of single values adds up to it.
 * <p>
 * It is written on the phone, for the person holding the phone, so it goes to a file of its own
 * rather than into the Android log: logcat is gone by morning and needs a cable to read. The
 * newest {@link #KEEP_BYTES} are kept and the rest falls off the bottom, which is a few days of
 * an ordinary display and a long evening of one that is being worked on.
 * <p>
 * The lines are English and terse on purpose. They are read in a list, side by side, where a
 * stamp, a tag and a short clause scan far better than sentences; and they are the first thing
 * to be shared when something is wrong with a display, which is a conversation that does not
 * happen in the reader's language.
 */
public final class OEPLEventLog {
    private static final Logger LOG = LoggerFactory.getLogger(OEPLEventLog.class);

    /** Written when the file has grown past this ... */
    private static final long MOST_BYTES = 128 * 1024;
    /** ... and then trimmed back to this, so the trimming is rare rather than per line. */
    private static final long KEEP_BYTES = 96 * 1024;

    // The tags, which are what makes a long log readable: one glance down the left hand side
    // says whether a display was heard from at all, and where the picture stopped.
    /** An advertisement, with everything it carried. */
    public static final String HEARD = "heard";
    /** A scan that was asked for and heard nothing. */
    public static final String UNHEARD = "unheard";
    /** An update run starting, with what asked for it. */
    public static final String RUN = "run";
    /** A run that was not carried out, and why. */
    public static final String HELD = "held";
    /** When the next attempt is due. */
    public static final String PLAN = "plan";
    /** The link coming up or going down. */
    public static final String LINK = "link";
    /** What the display says it is. */
    public static final String PANEL = "panel";
    /** What the display says is on its panel. */
    public static final String SHOWS = "shows";
    /** A card that was drawn. */
    public static final String DRAW = "draw";
    /** A transfer that went through. */
    public static final String SENT = "sent";
    /** Nothing sent, because the panel already has it. */
    public static final String SAME = "same";
    /** A command, a firmware, a picture by hand. */
    public static final String DID = "did";
    /** Something went wrong. */
    public static final String FAIL = "fail";

    private static final Object LOCK = new Object();
    private static final SimpleDateFormat STAMP =
            new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT);

    private OEPLEventLog() {
    }

    public static File file(final Context context, final String address) {
        final String safe = address == null ? "unknown" : address.replace(":", "");
        return new File(context.getFilesDir(), "oepl-log-" + safe + ".txt");
    }

    /**
     * Writes one line. Never throws and never blocks on anything but the file: this is called
     * from the Bluetooth queue and from a broadcast that is being kept alive, and a log that
     * could break either of those would be worse than no log.
     */
    public static void note(final String address, final String tag, final String what) {
        final Context context = GBApplication.getContext();
        if (context == null || address == null) {
            return;
        }
        final String line;
        synchronized (STAMP) {
            line = STAMP.format(new Date()) + "  " + pad(tag) + "  " + what + "\n";
        }
        synchronized (LOCK) {
            final File file = file(context, address);
            try (Writer out = new OutputStreamWriter(
                    new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
                out.write(line);
            } catch (final Exception e) {
                LOG.debug("could not write the display log", e);
                return;
            }
            if (file.length() > MOST_BYTES) {
                trim(file);
            }
        }
    }

    /** The same, for a line put together from parts. */
    public static void note(final String address, final String tag, final Object... parts) {
        final StringBuilder what = new StringBuilder();
        for (final Object part : parts) {
            what.append(part);
        }
        note(address, tag, what.toString());
    }

    /**
     * Everything in the file, newest first, as the screen shows it.
     *
     * @param most the most lines to return, so that a long log does not have to be held in
     *             memory twice over to show the part anybody reads
     */
    @NonNull
    public static List<String> read(final Context context, final String address, final int most) {
        final List<String> lines = new ArrayList<>();
        if (context == null) {
            return lines;
        }
        synchronized (LOCK) {
            final File file = file(context, address);
            if (!file.exists()) {
                return lines;
            }
            try {
                for (final String line : new String(readAll(file), StandardCharsets.UTF_8)
                        .split("\n")) {
                    if (!line.trim().isEmpty()) {
                        lines.add(line);
                    }
                }
            } catch (final Exception e) {
                LOG.warn("could not read the display log", e);
                return lines;
            }
        }
        Collections.reverse(lines);
        return lines.size() > most ? new ArrayList<>(lines.subList(0, most)) : lines;
    }

    /** How much there is, for the line above the list. */
    public static long bytes(final Context context, final String address) {
        final File file = file(context, address);
        return file.exists() ? file.length() : 0L;
    }

    public static void clear(final Context context, final String address) {
        if (context == null) {
            return;
        }
        synchronized (LOCK) {
            //noinspection ResultOfMethodCallIgnored
            file(context, address).delete();
        }
    }

    /** Drops the oldest lines, at a line boundary rather than mid word. */
    private static void trim(final File file) {
        try {
            final byte[] all = readAll(file);
            int from = (int) Math.max(0, all.length - KEEP_BYTES);
            while (from < all.length && all[from] != '\n') {
                from++;
            }
            if (from < all.length) {
                from++;     // past the newline, so the first line kept is a whole one
            }
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(all, from, all.length - from);
            }
        } catch (final Exception e) {
            LOG.debug("could not trim the display log", e);
        }
    }

    private static byte[] readAll(final File file) throws Exception {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            final byte[] all = new byte[(int) Math.min(in.length(), Integer.MAX_VALUE)];
            in.readFully(all);
            return all;
        }
    }

    private static String pad(@Nullable final String tag) {
        final String name = tag == null ? "" : tag;
        final StringBuilder padded = new StringBuilder(name);
        while (padded.length() < 7) {
            padded.append(' ');
        }
        return padded.toString();
    }
}
