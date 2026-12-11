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
package nodomain.freeyourgadget.gadgetbridge.devices.atcbleoeplweather;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.service.devices.atcbleoeplweather.OEPLEventLog;
import nodomain.freeyourgadget.gadgetbridge.util.GB;

/**
 * What has happened to one display, newest first.
 * <p>
 * The overview above it answers "how is it", which is a state; this answers "why did it do
 * that", which is a sequence - when it was heard and with how much voltage, what asked for a
 * refresh, what was held back and by what, how long the transfer took. See
 * {@link OEPLEventLog}.
 */
public class OEPLLogActivity extends AbstractGBActivity {

    /** As many as anybody scrolls through, and few enough to put in a text view at once. */
    private static final int MOST_LINES = 2000;

    private GBDevice device;
    private TextView summary;
    private TextView text;

    @Override
    protected void onCreate(@Nullable final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_oepl_log);

        device = getIntent().getParcelableExtra(GBDevice.EXTRA_DEVICE);
        if (device == null) {
            finish();
            return;
        }
        setTitle(device.getAliasOrName());

        summary = findViewById(R.id.oepl_log_summary);
        text = findViewById(R.id.oepl_log_text);

        findViewById(R.id.oepl_log_share).setOnClickListener(v -> share());
        findViewById(R.id.oepl_log_clear).setOnClickListener(v -> {
            OEPLEventLog.clear(this, device.getAddress());
            fill();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        fill();
    }

    private void fill() {
        final List<String> lines = OEPLEventLog.read(this, device.getAddress(), MOST_LINES);
        if (lines.isEmpty()) {
            summary.setText(R.string.oepl_log_empty);
            text.setText("");
            return;
        }
        summary.setText(getString(R.string.oepl_log_summary, lines.size(),
                OEPLEventLog.bytes(this, device.getAddress()) / 1024));
        text.setText(android.text.TextUtils.join("\n", lines));
    }

    /**
     * Hands the log to whatever the phone shares text with. As text rather than as the file
     * itself: it is a few kilobytes, it is meant to be read in a message or a bug report, and
     * sharing the file would need a provider and a permission for no gain.
     */
    private void share() {
        final List<String> lines = OEPLEventLog.read(this, device.getAddress(), MOST_LINES);
        if (lines.isEmpty()) {
            GB.toast(getString(R.string.oepl_log_empty), 2000, GB.INFO);
            return;
        }
        final StringBuilder all = new StringBuilder(device.getName())
                .append(" ").append(device.getAddress()).append("\n");
        for (final String line : lines) {
            all.append(line).append("\n");
        }
        final Intent intent = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, device.getAliasOrName())
                .putExtra(Intent.EXTRA_TEXT, all.toString());
        startActivity(Intent.createChooser(intent, getString(R.string.oepl_log_share)));
    }
}
