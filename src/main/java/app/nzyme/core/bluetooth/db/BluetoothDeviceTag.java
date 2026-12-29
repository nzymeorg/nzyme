package app.nzyme.core.bluetooth.db;

import org.joda.time.DateTime;

public record BluetoothDeviceTag(String tag, DateTime firstSeen, DateTime lastSeen) { }
